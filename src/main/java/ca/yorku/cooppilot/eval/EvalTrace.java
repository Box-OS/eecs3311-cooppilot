package ca.yorku.cooppilot.eval;

import com.fasterxml.jackson.databind.JsonNode;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.exporter.otlp.http.trace.OtlpHttpSpanExporter;
import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import io.opentelemetry.sdk.trace.export.SpanExporter;

import java.time.Duration;
import java.util.Collection;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;

/**
 * Owns the trace exporter for one KUMA Input (adapted from the course template's EvalTrace). The runner sends fresh
 * OTLP settings with every Input, so each Input gets its own exporter; {@link #requireDelivered()} checks that the
 * spans really reached the receiver before the answer is returned, so telemetry_export_ok is never claimed blindly.
 */
final class EvalTrace implements AutoCloseable {

    static final String SCOPE = "ca.yorku.cooppilot.eval";

    private final CheckedExporter exporter;
    private final SdkTracerProvider provider;

    private EvalTrace(CheckedExporter exporter) {
        this.exporter = exporter;
        this.provider = SdkTracerProvider.builder().addSpanProcessor(SimpleSpanProcessor.create(exporter)).build();
    }

    /** Builds the exporter from the Input's otlp object; throws if the settings are not the course runner's. */
    static EvalTrace fromSettings(JsonNode settings) {
        String endpoint = settings.path("OTEL_EXPORTER_OTLP_TRACES_ENDPOINT").asText("");
        String protocol = settings.path("OTEL_EXPORTER_OTLP_TRACES_PROTOCOL").asText("");
        String headers = settings.path("OTEL_EXPORTER_OTLP_TRACES_HEADERS").asText("");
        String prefix = "Authorization=";
        if (endpoint.isBlank() || !protocol.equals("http/protobuf") || !headers.startsWith(prefix + "Bearer ")) {
            throw new IllegalStateException("Expected the OTLP settings from the course runner");
        }
        SpanExporter delegate = OtlpHttpSpanExporter.builder()
                .setEndpoint(endpoint)
                .addHeader("Authorization", headers.substring(prefix.length()))
                .setTimeout(Duration.ofSeconds(3))
                .build();
        return new EvalTrace(new CheckedExporter(delegate));
    }

    Tracer tracer() {
        return provider.get(SCOPE);
    }

    /** Throws unless every span batch of this Input was flushed and accepted by the receiver. */
    void requireDelivered() {
        boolean flushed = provider.forceFlush().join(4, TimeUnit.SECONDS).isSuccess();
        boolean delivered = !exporter.exports.isEmpty()
                && CompletableResultCode.ofAll(exporter.exports).join(4, TimeUnit.SECONDS).isSuccess();
        if (!flushed || !delivered) throw new IllegalStateException("Trace export failed");
    }

    @Override
    public void close() {
        provider.close();
    }

    private static final class CheckedExporter implements SpanExporter {
        private final SpanExporter delegate;
        private final Collection<CompletableResultCode> exports = new ConcurrentLinkedQueue<>();

        CheckedExporter(SpanExporter delegate) {
            this.delegate = delegate;
        }

        @Override
        public CompletableResultCode export(Collection<SpanData> spans) {
            CompletableResultCode result = delegate.export(spans);
            exports.add(result);
            return result;
        }

        @Override
        public CompletableResultCode flush() {
            return delegate.flush();
        }

        @Override
        public CompletableResultCode shutdown() {
            return delegate.shutdown();
        }
    }
}
