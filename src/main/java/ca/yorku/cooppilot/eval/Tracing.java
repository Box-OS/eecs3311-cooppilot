package ca.yorku.cooppilot.eval;

import ca.yorku.cooppilot.agent.Message;
import ca.yorku.cooppilot.agent.tools.ToolCall;
import ca.yorku.cooppilot.llm.LlmRequest;
import ca.yorku.cooppilot.llm.LlmResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;

/**
 * The tracer of the Input being evaluated, and the span shapes KUMA's trace receiver reads (OpenTelemetry GenAI
 * conventions, as in the course template): one {@code chat} span per model call with its input and output messages,
 * one {@code execute_tool} span per tool run with its arguments and result. Outside an evaluation the tracer is a
 * no-op, so the web GUI and the CLI pay nothing for this.
 *
 * <p>CoopPilot calls the model through its own HTTP adapters, which no automatic instrumentation covers, so these
 * spans are the "targeted supplement" the KUMA guide describes, recorded around the real calls.
 */
public final class Tracing {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Tracer NOOP = OpenTelemetry.noop().getTracer(EvalTrace.SCOPE);
    private static volatile Tracer current = NOOP;

    private Tracing() {}

    public static Tracer tracer() {
        return current;
    }

    static void use(Tracer tracer) {
        current = tracer == null ? NOOP : tracer;
    }

    /** Starts the span for one model call; finish it with {@link #modelDone} or {@link #failed}. */
    public static Span modelCall(String model, LlmRequest request) {
        Span span = tracer().spanBuilder("chat " + model).startSpan();
        span.setAttribute("gen_ai.operation.name", "chat");
        span.setAttribute("gen_ai.system", "anthropic");
        span.setAttribute("gen_ai.request.model", model);
        span.setAttribute("gen_ai.input.messages", inputMessages(request).toString());
        return span;
    }

    public static void modelDone(Span span, LlmResponse response) {
        ObjectNode out = JSON.createObjectNode().put("role", "assistant").put("content", response.text());
        if (response.hasToolCalls()) out.set("tool_calls", toolCalls(response.toolCalls()));
        span.setAttribute("gen_ai.output.messages", JSON.createArrayNode().add(out).toString());
        span.setAttribute("gen_ai.usage.input_tokens", response.inputTokens());
        span.setAttribute("gen_ai.usage.output_tokens", response.outputTokens());
        if (!response.stopReason().isBlank()) span.setAttribute("gen_ai.response.finish_reasons", response.stopReason());
        span.setStatus(StatusCode.OK);
        span.end();
    }

    /** Starts the span for one tool run; finish it with {@link #toolDone} or {@link #failed}. */
    public static Span toolCall(String name, JsonNode args) {
        Span span = tracer().spanBuilder("execute_tool " + name).startSpan();
        span.setAttribute("gen_ai.operation.name", "execute_tool");
        span.setAttribute("gen_ai.tool.name", name);
        span.setAttribute("gen_ai.tool.call.arguments", args == null ? "{}" : args.toString());
        return span;
    }

    public static void toolDone(Span span, boolean ok, String result) {
        span.setAttribute("gen_ai.tool.call.result", result == null ? "" : result);
        span.setStatus(ok ? StatusCode.OK : StatusCode.ERROR);
        span.end();
    }

    public static void failed(Span span, Exception e) {
        span.recordException(e);
        span.setStatus(StatusCode.ERROR, String.valueOf(e.getMessage()));
        span.end();
    }

    /** The system prompt and the conversation in the {role, content[, tool_calls]} shape of the template's bridge. */
    static ArrayNode inputMessages(LlmRequest request) {
        ArrayNode messages = JSON.createArrayNode();
        if (request.system() != null && !request.system().isBlank()) {
            messages.addObject().put("role", "system").put("content", request.system());
        }
        for (Message m : request.messages()) {
            ObjectNode o = messages.addObject();
            switch (m.role()) {
                case USER -> o.put("role", "user").put("content", m.content());
                case ASSISTANT -> {
                    o.put("role", "assistant").put("content", m.content());
                    if (!m.toolCalls().isEmpty()) o.set("tool_calls", toolCalls(m.toolCalls()));
                }
                case TOOL -> o.put("role", "tool").put("tool_call_id", m.toolCallId()).put("content", m.content());
            }
        }
        return messages;
    }

    private static ArrayNode toolCalls(java.util.List<ToolCall> calls) {
        ArrayNode a = JSON.createArrayNode();
        for (ToolCall c : calls) {
            ObjectNode call = a.addObject().put("id", c.id()).put("type", "function");
            call.putObject("function").put("name", c.name())
                    .put("arguments", c.args() == null ? "{}" : c.args().toString());
        }
        return a;
    }
}
