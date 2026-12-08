package com.senotify.pulse.timelineservice;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.errors.WakeupException;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;

/**
 * Polls the post and user topics on one thread and hands each record to {@link TimelineEventConsumer}.
 * Offsets are committed after a batch is fully applied. If a record fails, the partitions rewind to the
 * first unapplied record and the batch is retried after a backoff, so nothing is skipped. Malformed
 * records are logged and skipped, as retrying them cannot help.
 *
 * <p>Not covered by an automated test: it needs a live broker (see the README for a manual check).
 */
class KafkaTimelineListener implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(KafkaTimelineListener.class);

    private final TimelineServiceProperties.Consumer config;
    private final TimelineEventConsumer consumer;
    private final RecordTracing tracing;
    private volatile KafkaConsumer<String, String> kafka;
    private volatile boolean running;
    private Thread thread;

    KafkaTimelineListener(TimelineServiceProperties.Consumer config, TimelineEventConsumer consumer,
                          RecordTracing tracing) {
        this.config = config;
        this.consumer = consumer;
        this.tracing = tracing;
    }

    @Override
    public void start() {
        Properties props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, config.bootstrapServers());
        props.put(ConsumerConfig.GROUP_ID_CONFIG, config.groupId());
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, "false");
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        kafka = new KafkaConsumer<>(props);
        kafka.subscribe(config.topics());
        running = true;
        thread = Thread.ofPlatform().name("timeline-consumer").start(this::loop);
    }

    private void loop() {
        try {
            while (running) {
                ConsumerRecords<String, String> records = kafka.poll(Duration.ofMillis(500));
                if (records.isEmpty()) {
                    continue;
                }
                Map<TopicPartition, Long> next = new HashMap<>();
                records.partitions().forEach(tp -> next.put(tp, records.records(tp).get(0).offset()));
                try {
                    for (ConsumerRecord<String, String> record : records) {
                        apply(record);
                        next.put(new TopicPartition(record.topic(), record.partition()), record.offset() + 1);
                    }
                    kafka.commitSync();
                } catch (WakeupException e) {
                    throw e;
                } catch (RuntimeException e) {
                    log.warn("Timeline update failed, retrying from the first unapplied record", e);
                    next.forEach(kafka::seek);
                    Thread.sleep(config.retryBackoff().toMillis());
                }
            }
        } catch (WakeupException | InterruptedException e) {
            // shutting down
        } finally {
            kafka.close();
        }
    }

    private void apply(ConsumerRecord<String, String> record) {
        try {
            tracing.run("timeline apply " + header(record, "event-type"), record.headers(), () ->
                    consumer.accept(header(record, "event-type"), header(record, "event-id"), record.key(),
                            record.value()));
        } catch (IllegalArgumentException e) {
            log.error("Skipping malformed record {}-{}@{}", record.topic(), record.partition(), record.offset(), e);
        }
    }

    private static String header(ConsumerRecord<?, ?> record, String name) {
        Header header = record.headers().lastHeader(name);
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }

    @Override
    public void stop() {
        running = false;
        if (kafka != null) {
            kafka.wakeup();
        }
        try {
            if (thread != null) {
                thread.join(5000);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }
}
