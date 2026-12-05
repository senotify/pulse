package com.senotify.pulse.timelineservice;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Timeline tuning (same keys and defaults as the API's {@code pulse.timeline}) plus the Kafka consumer. */
@ConfigurationProperties("pulse.timeline")
public record TimelineServiceProperties(int capacity, int fanoutThreshold, int followBackfill, Duration idleTtl,
                                        Consumer consumer) {

    public TimelineServiceProperties {
        if (capacity <= 0) {
            capacity = 800;
        }
        if (fanoutThreshold <= 0) {
            fanoutThreshold = 5000;
        }
        if (followBackfill <= 0) {
            followBackfill = 50;
        }
        if (idleTtl == null) {
            idleTtl = Duration.ofDays(7);
        }
        if (consumer == null) {
            consumer = new Consumer(null, null, null, null, null);
        }
    }

    /** Topics are {@code <topicPrefix><aggregateType>}, matching the API's Kafka publisher. */
    public record Consumer(Boolean enabled, String bootstrapServers, String groupId, String topicPrefix,
                           Duration retryBackoff) {

        public Consumer {
            if (enabled == null) {
                enabled = true;
            }
            if (bootstrapServers == null || bootstrapServers.isBlank()) {
                bootstrapServers = "localhost:19092";
            }
            if (groupId == null || groupId.isBlank()) {
                groupId = "pulse-timeline";
            }
            if (topicPrefix == null) {
                topicPrefix = "pulse.";
            }
            if (retryBackoff == null) {
                retryBackoff = Duration.ofSeconds(2);
            }
        }

        public List<String> topics() {
            return List.of(topicPrefix + "post", topicPrefix + "user");
        }
    }
}
