package com.senotify.pulse.common.outbox;

import java.nio.charset.StandardCharsets;
import java.util.Properties;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Kafka transport, enabled with {@code pulse.events.transport=kafka}. Each event is sent to the
 * topic {@code <topic-prefix><aggregateType>} keyed by aggregate id, so events of one aggregate stay
 * ordered within a partition. The value is the JSON payload (validated by the schemas in
 * {@code contracts/events/}); the event type and outbox id travel as the {@code event-type} and
 * {@code event-id} headers. The send is awaited, so a broker failure surfaces to the relay, which
 * retries with backoff (at-least-once; consumers deduplicate on {@code event-id}).
 */
@Component
@ConditionalOnProperty(name = "pulse.events.transport", havingValue = "kafka")
public class KafkaEventPublisher implements EventPublisher, DisposableBean {

    private final Producer<String, String> producer;
    private final String topicPrefix;
    private final long sendTimeoutMs;

    public KafkaEventPublisher(
            @Value("${pulse.events.kafka.bootstrap-servers:localhost:9092}") String bootstrapServers,
            @Value("${pulse.events.kafka.topic-prefix:pulse.}") String topicPrefix,
            @Value("${pulse.events.kafka.send-timeout-ms:10000}") long sendTimeoutMs) {
        this(createProducer(bootstrapServers, sendTimeoutMs), topicPrefix, sendTimeoutMs);
    }

    KafkaEventPublisher(Producer<String, String> producer, String topicPrefix, long sendTimeoutMs) {
        this.producer = producer;
        this.topicPrefix = topicPrefix;
        this.sendTimeoutMs = sendTimeoutMs;
    }

    private static Producer<String, String> createProducer(String bootstrapServers, long sendTimeoutMs) {
        Properties props = new Properties();
        props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        props.put(ProducerConfig.ACKS_CONFIG, "all");
        props.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, "true");
        props.put(ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, (int) sendTimeoutMs);
        props.put(ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, (int) Math.min(sendTimeoutMs, 5000));
        props.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, (int) sendTimeoutMs);
        props.put(ProducerConfig.CLIENT_ID_CONFIG, "pulse-outbox");
        return new KafkaProducer<>(props);
    }

    @Override
    public void publish(OutboxEvent event) {
        ProducerRecord<String, String> record = new ProducerRecord<>(topicPrefix + event.aggregateType(), null,
                Long.toString(event.aggregateId()), event.payload().toString());
        record.headers().add("event-type", event.eventType().getBytes(StandardCharsets.UTF_8));
        record.headers().add("event-id", Long.toString(event.id()).getBytes(StandardCharsets.UTF_8));
        try {
            producer.send(record).get(sendTimeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while publishing event " + event.id(), e);
        } catch (ExecutionException | TimeoutException e) {
            throw new IllegalStateException("Kafka publish failed for event " + event.id(), e);
        }
    }

    @Override
    public void destroy() {
        producer.close();
    }
}
