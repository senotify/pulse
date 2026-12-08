package com.senotify.pulse.common.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.tracing.otel.bridge.OtelCurrentTraceContext;
import io.micrometer.tracing.otel.bridge.OtelPropagator;
import io.micrometer.tracing.otel.bridge.OtelTracer;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.propagation.ContextPropagators;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import java.nio.charset.StandardCharsets;
import org.apache.kafka.clients.producer.MockProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;

/** Exercises the Kafka path against Kafka's MockProducer; no broker needed. */
class KafkaEventPublisherTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static OutboxEvent event() {
        return new OutboxEvent(42, "post", 7, "PostCreated", MAPPER.createObjectNode().put("postId", 7), 0);
    }

    @Test
    void sendsPayloadKeyedByAggregateWithTypeHeaders() {
        MockProducer<String, String> producer = new MockProducer<>(true, new StringSerializer(),
                new StringSerializer());
        new KafkaEventPublisher(producer, "pulse.", 1000).publish(event());

        assertThat(producer.history()).hasSize(1);
        ProducerRecord<String, String> sent = producer.history().get(0);
        assertThat(sent.topic()).isEqualTo("pulse.post");
        assertThat(sent.key()).isEqualTo("7");
        assertThat(sent.value()).isEqualTo("{\"postId\":7}");
        assertThat(new String(sent.headers().lastHeader("event-type").value(), StandardCharsets.UTF_8))
                .isEqualTo("PostCreated");
        assertThat(new String(sent.headers().lastHeader("event-id").value(), StandardCharsets.UTF_8))
                .isEqualTo("42");
    }

    @Test
    void brokerFailureSurfacesSoTheRelayRetries() {
        MockProducer<String, String> producer = new MockProducer<>(false, new StringSerializer(),
                new StringSerializer());
        KafkaEventPublisher publisher = new KafkaEventPublisher(producer, "pulse.", 1000);
        Thread failer = new Thread(() -> {
            while (producer.history().isEmpty()) {
                Thread.onSpinWait();
            }
            producer.errorNext(new RuntimeException("broker down"));
        });
        failer.start();
        assertThatThrownBy(() -> publisher.publish(event()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("42");
    }

    @Test
    void carriesTheTraceContextInATraceparentHeader() {
        OpenTelemetry otel = OpenTelemetrySdk.builder()
                .setTracerProvider(SdkTracerProvider.builder().build())
                .setPropagators(ContextPropagators.create(W3CTraceContextPropagator.getInstance()))
                .build();
        io.opentelemetry.api.trace.Tracer otelTracer = otel.getTracer("test");
        var tracer = new OtelTracer(otelTracer, new OtelCurrentTraceContext(), e -> { });
        var propagator = new OtelPropagator(otel.getPropagators(), otelTracer);
        MockProducer<String, String> producer = new MockProducer<>(true, new StringSerializer(),
                new StringSerializer());

        new KafkaEventPublisher(producer, "pulse.", 1000, tracer, propagator).publish(event());

        var header = producer.history().get(0).headers().lastHeader("traceparent");
        assertThat(header).isNotNull();
        assertThat(new String(header.value(), StandardCharsets.UTF_8))
                .matches("00-[0-9a-f]{32}-[0-9a-f]{16}-01");
        assertThat(tracer.currentSpan()).isNull();
    }

    @Test
    void sendsNoTraceparentWithoutATracer() {
        MockProducer<String, String> producer = new MockProducer<>(true, new StringSerializer(),
                new StringSerializer());
        new KafkaEventPublisher(producer, "pulse.", 1000).publish(event());
        assertThat(producer.history().get(0).headers().lastHeader("traceparent")).isNull();
    }
}
