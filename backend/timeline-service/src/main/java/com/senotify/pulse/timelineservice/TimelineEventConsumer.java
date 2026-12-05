package com.senotify.pulse.timelineservice;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.senotify.pulse.common.outbox.OutboxEvent;
import com.senotify.pulse.timeline.TimelineFanoutProcessor;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Broker-free consumer logic: turns one Kafka record (type and id from the headers, JSON value) into
 * an {@link OutboxEvent} and applies it. Delivery is at-least-once; the fan-out is idempotent anyway,
 * and a bounded set of recent event ids additionally skips obvious redeliveries.
 */
class TimelineEventConsumer {

    private static final int RECENT_IDS = 10_000;

    private final TimelineFanoutProcessor processor;
    private final ObjectMapper json;
    private final Map<Long, Boolean> recent = new LinkedHashMap<>(16, 0.75f, false) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, Boolean> eldest) {
            return size() > RECENT_IDS;
        }
    };

    TimelineEventConsumer(TimelineFanoutProcessor processor, ObjectMapper json) {
        this.processor = processor;
        this.json = json;
    }

    /**
     * @return true if the event was applied, false if it was ignored (other event type, duplicate)
     * @throws IllegalArgumentException for a malformed record, which would never succeed on retry
     */
    boolean accept(String eventType, String eventId, String aggregateKey, String value) {
        if (eventType == null || !TimelineFanoutProcessor.EVENT_TYPES.contains(eventType)) {
            return false;
        }
        long id;
        long aggregateId;
        JsonNode payload;
        try {
            id = eventId == null ? -1 : Long.parseLong(eventId);
            aggregateId = aggregateKey == null ? 0 : Long.parseLong(aggregateKey);
            payload = json.readTree(value);
        } catch (Exception e) {
            throw new IllegalArgumentException("Malformed " + eventType + " event " + eventId, e);
        }
        if (payload == null || !payload.isObject()) {
            throw new IllegalArgumentException("Malformed " + eventType + " event " + eventId);
        }
        if (id >= 0 && recent.containsKey(id)) {
            return false;
        }
        processor.handle(new OutboxEvent(id, "", aggregateId, eventType, payload, 0));
        if (id >= 0) {
            recent.put(id, Boolean.TRUE); // only after success, so a failed attempt is retried
        }
        return true;
    }
}
