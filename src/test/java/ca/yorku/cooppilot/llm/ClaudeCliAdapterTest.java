package ca.yorku.cooppilot.llm;

import ca.yorku.cooppilot.agent.Message;
import ca.yorku.cooppilot.agent.tools.ToolCall;
import ca.yorku.cooppilot.agent.tools.ToolSchema;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Checks the CLI adapter's prompt and reply translation with a fake CLI (no process is started). */
class ClaudeCliAdapterTest {

    private final ObjectMapper json = new ObjectMapper();

    @Test
    void toolLoopGoesThroughTheTranscriptAndComesBackAsToolCalls() throws Exception {
        List<List<String>> commands = new ArrayList<>();
        List<String> inputs = new ArrayList<>();
        ClaudeCliAdapter adapter = new ClaudeCliAdapter("claude", "claude-test", "", "", (cmd, env, stdin) -> {
            commands.add(cmd);
            inputs.add(stdin);
            String reply = "{\"text\":\"Searching.\",\"tool_calls\":[{\"name\":\"search_vault\",\"args\":{\"query\":\"java\"}}]}";
            return json.createObjectNode().put("is_error", false).put("result", reply)
                    .set("usage", json.createObjectNode().put("input_tokens", 10).put("output_tokens", 5)).toString();
        });
        LlmRequest req = new LlmRequest("You are CoopPilot.",
                List.of(Message.user("Tailor my resume"),
                        Message.assistant("", List.of(new ToolCall("call_1", "keyword_scan", json.createObjectNode()))),
                        Message.toolResult("call_1", "coverage 40%", false)),
                List.of(new ToolSchema("search_vault", "Search the vault", json.createObjectNode().put("type", "object"))), 512);

        LlmResponse r = adapter.complete(req);

        assertTrue(commands.get(0).contains("--system-prompt-file"));
        assertTrue(inputs.get(0).contains("[tool result #call_1]"));
        assertTrue(inputs.get(0).contains("coverage 40%"));
        assertEquals("Searching.", r.text());
        assertEquals(1, r.toolCalls().size());
        assertEquals("search_vault", r.toolCalls().get(0).name());
        assertEquals("java", r.toolCalls().get(0).args().get("query").asText());
        assertEquals("tool_use", r.stopReason());
        assertEquals(15, r.inputTokens() + r.outputTokens());
    }

    @Test
    void plainPromptReturnsTheResultText() {
        ClaudeCliAdapter adapter = new ClaudeCliAdapter("claude", "m", "", "", (cmd, env, stdin) -> {
            assertEquals("Analyze this posting", stdin);
            return "{\"is_error\":false,\"result\":\"{\\\"company\\\":\\\"Acme\\\"}\",\"usage\":{}}";
        });
        LlmResponse r = adapter.complete(LlmRequest.simple("sys", "Analyze this posting", 100));
        assertEquals("{\"company\":\"Acme\"}", r.text());
        assertFalse(r.hasToolCalls());
    }

    @Test
    void onlyTheFirstReplyCountsWhenTheModelRunsOn() {
        String out = "Let me check the page first.\n{\"text\":\"Checking.\",\"tool_calls\":[{\"name\":\"estimate_page\",\"args\":{}}]}\n"
                + "{\"text\":\"Saving.\",\"tool_calls\":[{\"name\":\"save_resume\",\"args\":{}}]}";
        var reply = ClaudeCliAdapter.firstReply(out);
        assertEquals("estimate_page", reply.path("tool_calls").get(0).path("name").asText());
        assertNull(ClaudeCliAdapter.firstReply("All done, saved."));
    }

    @Test
    void cliErrorBecomesLlmException() {
        ClaudeCliAdapter adapter = new ClaudeCliAdapter("claude", "m", "", "",
                (cmd, env, stdin) -> "{\"is_error\":true,\"result\":\"Not logged in · Please run /login\"}");
        LlmException e = assertThrows(LlmException.class, () -> adapter.complete(LlmRequest.simple("s", "p", 10)));
        assertTrue(e.getMessage().contains("Not logged in"));
    }

    @org.junit.jupiter.api.Test
    void speakerTagIsStrippedFromProseAnswers() {
        // Stage 3: found in the KUMA preflight evidence: the answer began with the transcript's "[you]" label.
        org.junit.jupiter.api.Assertions.assertEquals("You have one saved resume.",
                ClaudeCliAdapter.withoutSpeakerTag("[you]\nYou have one saved resume."));
        org.junit.jupiter.api.Assertions.assertEquals("No tag here", ClaudeCliAdapter.withoutSpeakerTag("No tag here"));
        org.junit.jupiter.api.Assertions.assertEquals("Mentions [you] later",
                ClaudeCliAdapter.withoutSpeakerTag("Mentions [you] later"));
    }
}
