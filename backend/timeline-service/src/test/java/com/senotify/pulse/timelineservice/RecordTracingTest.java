package com.senotify.pulse.timelineservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.micrometer.tracing.otel.bridge.OtelCurrentTraceContext;
import io.micrometer.tracing.otel.bridge.OtelPropagator;
import io.micrometer.tracing.otel.bridge.OtelTracer;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.propagation.ContextPropagators;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.junit.jupiter.api.Test;

class RecordTracingTest {

    private static final String PARENT_TRACE = "4bf92f3577b34da6a3ce929d0e0e4736";

    private final OpenTelemetry otel = OpenTelemetrySdk.builder()
            .setTracerProvider(SdkTracerProvider.builder().build())
            .setPropagators(ContextPropagators.create(W3CTraceContextPropagator.getInstance()))
            .build();
    private final io.opentelemetry.api.trace.Tracer otelTracer = otel.getTracer("test");
    private final OtelTracer tracer = new OtelTracer(otelTracer, new OtelCurrentTraceContext(), e -> { });
    private final RecordTracing tracing = new RecordTracing(tracer, new OtelPropagator(otel.getPropagators(), otelTracer));

    @Test
    void continuesTheTraceFromTheTraceparentHeader() {
        RecordHeaders headers = new RecordHeaders();
        headers.add("traceparent",
                ("00-" + PARENT_TRACE + "-00f067aa0ba902b7-01").getBytes(StandardCharsets.UTF_8));
        AtomicReference<String> seen = new AtomicReference<>();

        tracing.run("timeline apply PostCreated", headers, () -> seen.set(tracer.currentSpan().context().traceId()));

        assertThat(seen.get()).isEqualTo(PARENT_TRACE);
        assertThat(tracer.currentSpan()).isNull();
    }

    @Test
    void startsANewTraceWithoutAHeader() {
        AtomicReference<String> seen = new AtomicReference<>();

        tracing.run("timeline apply PostCreated", new RecordHeaders(),
                () -> seen.set(tracer.currentSpan().context().traceId()));

        assertThat(seen.get()).hasSize(32).isNotEqualTo(PARENT_TRACE);
    }

    @Test
    void closesTheSpanAndRethrowsWhenTheWorkFails() {
        assertThatThrownBy(() -> tracing.run("x", new RecordHeaders(), () -> {
            throw new IllegalStateException("boom");
        })).isInstanceOf(IllegalStateException.class).hasMessage("boom");
        assertThat(tracer.currentSpan()).isNull();
    }

    @Test
    void justRunsTheWorkWithoutATracer() {
        AtomicReference<Boolean> ran = new AtomicReference<>(false);
        new RecordTracing(null, null).run("x", new RecordHeaders(), () -> ran.set(true));
        assertThat(ran.get()).isTrue();
    }
}
