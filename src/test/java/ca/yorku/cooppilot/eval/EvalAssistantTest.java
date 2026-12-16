package ca.yorku.cooppilot.eval;

import ca.yorku.cooppilot.agent.AgentSession;
import ca.yorku.cooppilot.agent.Message;
import ca.yorku.cooppilot.agent.tools.Schemas;
import ca.yorku.cooppilot.agent.tools.Tool;
import ca.yorku.cooppilot.agent.tools.ToolCall;
import ca.yorku.cooppilot.agent.tools.ToolRegistry;
import ca.yorku.cooppilot.agent.tools.ToolResult;
import ca.yorku.cooppilot.llm.LLMClient;
import ca.yorku.cooppilot.llm.LlmException;
import ca.yorku.cooppilot.llm.LlmRequest;
import ca.yorku.cooppilot.llm.LlmResponse;
import ca.yorku.cooppilot.llm.MockLlmClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** Stage 3: the evaluation assistant's loop and the --eval-session JSON-line protocol, with a scripted model. */
class EvalAssistantTest {

    static final ObjectMapper JSON = new ObjectMapper();
    static final Clock FIXED = Clock.fixed(Instant.parse("2026-12-15T12:00:00Z"), ZoneOffset.UTC);

    /** A deterministic tool: remembers a number or returns it. */
    static class CounterTool implements Tool {
        int value;
        public String name() { return "counter"; }
        public String description() { return "set or read a number"; }
        public JsonNode inputSchema() { return Schemas.object().prop("set", "integer", "new value", false).build(); }
        public ToolResult execute(JsonNode args, AgentSession s) {
            if (args.has("set")) value = args.get("set").asInt();
            return ToolResult.ok("value=" + value);
        }
    }

    static ToolCall call(String id, String name, String args) throws Exception {
        return new ToolCall(id, name, JSON.readTree(args));
    }

    static LlmResponse tools(ToolCall... calls) {
        return new LlmResponse("", List.of(calls), "tool_use", 1, 1);
    }

    static EvalAssistant assistant(LLMClient llm, Tool... tools) {
        return new EvalAssistant(llm, new ToolRegistry(List.of(tools)), 4, 100_000, 512, FIXED);
    }

    @Test
    void toolCallThenTextAnswer() throws Exception {
        MockLlmClient llm = new MockLlmClient()
                .enqueue(tools(call("c1", "counter", "{\"set\":7}")))
                .enqueueText("The counter is 7.");
        CounterTool counter = new CounterTool();
        assertEquals("The counter is 7.", assistant(llm, counter).answer("set it to 7"));
        assertEquals(7, counter.value);
        // The second model request saw the tool result.
        List<Message> second = llm.received().get(1).messages();
        assertEquals(Message.Role.TOOL, second.get(second.size() - 1).role());
        assertEquals("value=7", second.get(second.size() - 1).content());
    }

    @Test
    void conversationIsKeptAcrossInputs() {
        MockLlmClient llm = new MockLlmClient().enqueueText("first").enqueueText("second");
        EvalAssistant a = assistant(llm);
        a.answer("My name is Sam.");
        a.answer("What did I just tell you?");
        List<Message> seen = llm.received().get(1).messages();
        assertEquals("My name is Sam.", seen.get(0).content(), "the first Input is still in the conversation");
        assertEquals("first", seen.get(1).content());
        assertEquals("What did I just tell you?", seen.get(2).content());
    }

    @Test
    void invalidArgumentsGoBackToTheModelAsAnError() throws Exception {
        MockLlmClient llm = new MockLlmClient()
                .enqueue(tools(call("c1", "counter", "{\"set\":\"seven\"}")))
                .enqueueText("Sorry, that was not a number.");
        CounterTool counter = new CounterTool();
        assertEquals("Sorry, that was not a number.", assistant(llm, counter).answer("set it to seven"));
        assertEquals(0, counter.value, "the tool never ran");
        Message toolMsg = llm.received().get(1).messages().get(2);
        assertTrue(toolMsg.error());
        assertTrue(toolMsg.content().contains("'set' must be integer"), toolMsg.content());
    }

    @Test
    void unknownToolIsReportedNotThrown() throws Exception {
        MockLlmClient llm = new MockLlmClient()
                .enqueue(tools(call("c1", "send_email", "{}")))
                .enqueueText("I can't send emails.");
        assertEquals("I can't send emails.", assistant(llm, new CounterTool()).answer("email the recruiter"));
        assertTrue(llm.received().get(1).messages().get(2).content().contains("unknown tool 'send_email'"));
    }

    @Test
    void stopsAtTheStepLimitAndSaysSo() throws Exception {
        MockLlmClient llm = new MockLlmClient();
        for (int i = 0; i < 4; i++) llm.enqueue(tools(call("c" + i, "counter", "{}")));
        String answer = assistant(llm, new CounterTool()).answer("loop forever");
        assertTrue(answer.startsWith("I stopped after 4 steps"), answer);
        assertEquals(4, llm.received().size());
    }

    @Test
    void stopsWhenTheTimeBudgetIsUsedUp() throws Exception {
        // Each clock read moves 60 s forward, so the 100 s budget is gone before the second step.
        AtomicInteger ticks = new AtomicInteger();
        Clock moving = new Clock() {
            public ZoneOffset getZone() { return ZoneOffset.UTC; }
            public Clock withZone(java.time.ZoneId z) { return this; }
            public Instant instant() { return Instant.ofEpochSecond(60L * ticks.getAndIncrement()); }
        };
        MockLlmClient llm = new MockLlmClient().enqueue(tools(call("c1", "counter", "{}"))).enqueueText("never");
        EvalAssistant a = new EvalAssistant(llm, new ToolRegistry(List.of(new CounterTool())), 8, 100_000, 512, moving);
        assertTrue(a.answer("slow").startsWith("I ran out of time"));
        assertEquals(1, llm.received().size());
    }

    @Test
    void transientModelErrorsAreRetriedThenFailTheSession() {
        AtomicInteger calls = new AtomicInteger();
        LLMClient flaky = new LLMClient() {
            public LlmResponse complete(LlmRequest r) {
                if (calls.incrementAndGet() < 3) throw new LlmException("overloaded", 529);
                return new LlmResponse("ok after retries", List.of(), "end_turn", 1, 1);
            }
            public String modelName() { return "flaky"; }
        };
        assertEquals("ok after retries", assistant(flaky).answer("hi"));
        assertEquals(3, calls.get());

        LLMClient down = new LLMClient() {
            public LlmResponse complete(LlmRequest r) { throw new LlmException("bad key", 401); }
            public String modelName() { return "down"; }
        };
        assertThrows(LlmException.class, () -> assistant(down).answer("hi"),
                "a non-retryable error is an agent failure, not a made-up answer");
    }

    @Test
    void protocolOneJsonReplyPerInputWithTheSameId() throws Exception {
        MockLlmClient llm = new MockLlmClient().enqueueText("answer one").enqueueText("answer \"two\"\nwith a newline");
        String input = "{\"id\":\"1\",\"input\":\"q1\",\"otlp\":{}}\n\n{\"id\":\"2\",\"input\":\"q2\",\"otlp\":{}}\n";
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8);

        int code = EvalMain.loop(new BufferedReader(new StringReader(input)), out, assistant(llm));

        assertEquals(0, code, "EOF ends the session normally");
        String[] lines = bytes.toString(StandardCharsets.UTF_8).split("\n");
        assertEquals(2, lines.length, "one line per Input; the blank line is skipped");
        JsonNode first = JSON.readTree(lines[0]);
        JsonNode second = JSON.readTree(lines[1]);
        assertEquals("1", first.get("id").asText());
        assertEquals("answer one", first.get("output").asText());
        assertFalse(first.get("telemetry_export_ok").asBoolean(), "no OTLP settings: export is not claimed");
        assertEquals("2", second.get("id").asText());
        assertEquals("answer \"two\"\nwith a newline", second.get("output").asText(), "quotes/newlines stay inside one JSON line");
    }

    @Test
    void protocolRejectsMalformedJson() {
        PrintStream out = new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8);
        assertThrows(Exception.class, () -> EvalMain.loop(new BufferedReader(new StringReader("not json\n")), out,
                assistant(new MockLlmClient())));
    }

    @Test
    void evalModeFlag() {
        assertTrue(EvalMain.isEvalMode(new String[]{"--eval-session"}));
        assertFalse(EvalMain.isEvalMode(new String[]{"--cli"}));
    }

    @Test
    void otlpSettingsAreValidated() throws Exception {
        assertThrows(IllegalStateException.class, () -> EvalTrace.fromSettings(JSON.readTree("{}")));
        assertThrows(IllegalStateException.class, () -> EvalTrace.fromSettings(JSON.readTree(
                "{\"OTEL_EXPORTER_OTLP_TRACES_ENDPOINT\":\"http://127.0.0.1:1/v1/traces\","
                        + "\"OTEL_EXPORTER_OTLP_TRACES_PROTOCOL\":\"grpc\","
                        + "\"OTEL_EXPORTER_OTLP_TRACES_HEADERS\":\"Authorization=Bearer x\"}")));
        try (EvalTrace t = EvalTrace.fromSettings(JSON.readTree(
                "{\"OTEL_EXPORTER_OTLP_TRACES_ENDPOINT\":\"http://127.0.0.1:1/v1/traces\","
                        + "\"OTEL_EXPORTER_OTLP_TRACES_PROTOCOL\":\"http/protobuf\","
                        + "\"OTEL_EXPORTER_OTLP_TRACES_HEADERS\":\"Authorization=Bearer x\"}"))) {
            t.tracer().spanBuilder("x").startSpan().end();
            assertThrows(IllegalStateException.class, t::requireDelivered,
                    "nothing listens on port 1, so export must not be reported as delivered");
        }
    }

    @Test
    void modelSpanMessagesKeepRolesAndToolCalls() throws Exception {
        LlmRequest req = new LlmRequest("sys", List.of(Message.user("hi"),
                Message.assistant("", List.of(call("t1", "counter", "{}"))),
                Message.toolResult("t1", "value=0", false)), List.of(), 10);
        JsonNode m = Tracing.inputMessages(req);
        assertEquals(4, m.size());
        assertEquals("system", m.get(0).get("role").asText());
        assertEquals("counter", m.get(2).get("tool_calls").get(0).get("function").get("name").asText());
        assertEquals("tool", m.get(3).get("role").asText());
        assertEquals("t1", m.get(3).get("tool_call_id").asText());
    }
}
