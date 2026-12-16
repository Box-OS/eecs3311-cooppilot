package ca.yorku.cooppilot.llm;

import ca.yorku.cooppilot.eval.Tracing;
import io.opentelemetry.api.trace.Span;

/**
 * Decorator pattern: wraps any {@link LLMClient} and records each call as a GenAI {@code chat} span (input messages,
 * output message, tool calls, token usage). Used only by the KUMA evaluation session; everything else sees the
 * plain client, so callers and tests are unchanged.
 */
public class TracingLlmClient implements LLMClient {

    private final LLMClient inner;

    public TracingLlmClient(LLMClient inner) {
        this.inner = inner;
    }

    @Override
    public LlmResponse complete(LlmRequest request) {
        Span span = Tracing.modelCall(inner.modelName(), request);
        try {
            LlmResponse response = inner.complete(request);
            Tracing.modelDone(span, response);
            return response;
        } catch (RuntimeException e) {
            Tracing.failed(span, e);
            throw e;
        }
    }

    @Override
    public String modelName() {
        return inner.modelName();
    }

    public LLMClient inner() {
        return inner;
    }
}
