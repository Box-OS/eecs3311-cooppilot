package ca.yorku.cooppilot.agent;

import ca.yorku.cooppilot.agent.tools.ToolCall;
import ca.yorku.cooppilot.agent.tools.ToolRegistry;
import ca.yorku.cooppilot.agent.tools.ToolResult;
import ca.yorku.cooppilot.llm.LLMClient;
import ca.yorku.cooppilot.llm.LlmException;
import ca.yorku.cooppilot.llm.LlmResponse;

/**
 * F05: the reason–act–observe loop. Each step asks the LLM what to do next; every tool call it makes
 * is validated and run by the {@link ToolRegistry}; results go back into the conversation. The loop
 * ends when the model stops calling tools, or at {@code maxSteps}.
 */
public class AgentController {

    private final LLMClient llm;
    private final ToolRegistry tools;
    private final PromptBuilder prompts;
    private final int maxSteps;
    private final int maxTokens;
    private final int maxRetries;
    /** How many times the loop pushes back when the model stops talking without having saved. */
    public static final int MAX_NUDGES = 2;
    private final long backoffMillis;

    public AgentController(LLMClient llm, ToolRegistry tools, PromptBuilder prompts, int maxSteps, int maxTokens) {
        this(llm, tools, prompts, maxSteps, maxTokens, 2, 1000);
    }

    /** maxRetries/backoffMillis: transient LLM errors (429, 5xx, network) are retried with doubling waits. */
    public AgentController(LLMClient llm, ToolRegistry tools, PromptBuilder prompts, int maxSteps, int maxTokens,
                           int maxRetries, long backoffMillis) {
        this.maxRetries = maxRetries;
        this.backoffMillis = backoffMillis;
        this.llm = llm;
        this.tools = tools;
        this.prompts = prompts;
        this.maxSteps = maxSteps;
        this.maxTokens = maxTokens;
    }

    public AgentResult run(AgentGoal goal, QuestionHandler questions, AgentEventListener listener) {
        AgentSession s = new AgentSession(goal, questions);
        s.addListener(listener);
        s.addMessage(Message.user(prompts.firstUserMessage(goal)));
        return loop(s);
    }

    AgentResult loop(AgentSession s) {
        int in = 0, out = 0, nudges = 0;
        String lastText = "";
        long start = clock.millis();
        while (s.stepCount() < maxSteps) {
            if (timeBudget != null && clock.millis() - start >= timeBudget.toMillis()) {
                return finish(s, AgentResult.Status.STEP_LIMIT, "Stopped after the " + timeBudget.toSeconds()
                        + " s time budget." + (lastText.isBlank() ? "" : " Last note: " + lastText), in, out);
            }
            s.nextStep();
            LlmResponse r;
            try {
                r = completeWithRetry(prompts.buildRequest(s, tools.schemas(), maxTokens));
            } catch (LlmException e) {
                return finish(s, AgentResult.Status.FAILED, "LLM error: " + e.getMessage(), in, out);
            }
            in += r.inputTokens();
            out += r.outputTokens();
            lastText = r.text();
            s.addMessage(ca.yorku.cooppilot.agent.Message.assistant(r.text(), r.toolCalls()));
            s.notifyThinking(r.text());

            if (!r.hasToolCalls() && s.saved().isEmpty() && nudges < MAX_NUDGES && s.stepCount() < maxSteps) {
                nudges++;
                s.addMessage(Message.user(prompts.nudge()));
                continue;
            }
            if (!r.hasToolCalls()) {
                AgentResult.Status st = s.saved().isPresent() ? AgentResult.Status.COMPLETED : AgentResult.Status.FAILED;
                String summary = st == AgentResult.Status.COMPLETED ? r.text()
                        : (r.text().isBlank() ? "The agent stopped without saving a resume." : r.text());
                return finish(s, st, summary, in, out);
            }
            for (ToolCall call : r.toolCalls()) {
                s.notifyToolCalled(call);
                ToolResult result = tools.execute(call, s);
                s.notifyToolResult(result);
                s.addMessage(Message.toolResult(call.id(), result.forModel(), !result.ok()));
            }
        }
        return finish(s, AgentResult.Status.STEP_LIMIT,
                "Stopped after " + maxSteps + " steps." + (lastText.isBlank() ? "" : " Last note: " + lastText), in, out);
    }

    /** Retries transient failures with exponential backoff; non-retryable errors (e.g. 400, 401) fail at once. */
    private LlmResponse completeWithRetry(ca.yorku.cooppilot.llm.LlmRequest request) {
        long wait = backoffMillis;
        for (int attempt = 0; ; attempt++) {
            try {
                return llm.complete(request);
            } catch (LlmException e) {
                if (!e.retryable() || attempt >= maxRetries) throw e;
                try {
                    Thread.sleep(wait);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
                wait *= 2;
            }
        }
    }

    private DraftSaver draftSaver;
    private java.time.Duration timeBudget;
    private java.time.Clock clock = java.time.Clock.systemUTC();

    /**
     * Optional wall-clock limit for one run (Stage 3: the KUMA runner waits at most 120 s per Input). When it is used
     * up the run stops like at the step limit, and the partial draft is kept.
     */
    public void setTimeBudget(java.time.Duration budget) {
        this.timeBudget = budget;
    }

    void setClock(java.time.Clock clock) {
        this.clock = clock;
    }

    /** Optional: keeps a partial draft when a run stops early (UC04 5a). */
    public void setDraftSaver(DraftSaver draftSaver) {
        this.draftSaver = draftSaver;
    }

    private AgentResult finish(AgentSession s, AgentResult.Status st, String summary, int in, int out) {
        boolean stored = s.saved().isPresent();
        if (!stored && st != AgentResult.Status.COMPLETED && s.draft().isPresent() && draftSaver != null) {
            try {
                s.markSaved(draftSaver.saveDraft(s.draft().get(), s.goal().posting()));
                stored = true;
                summary = summary + " A partial draft was saved as " + s.saved().get().getName()
                        + "; review it before using it.";
            } catch (RuntimeException e) {
                summary = summary + " (The partial draft could not be saved: " + e.getMessage() + ")";
            }
        }
        AgentResult result = new AgentResult(st, s.saved().or(s::draft).orElse(null), stored, summary, s.stepCount(), in, out);
        s.notifyFinished(result);
        return result;
    }
}
