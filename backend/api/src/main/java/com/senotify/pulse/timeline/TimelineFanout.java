package com.senotify.pulse.timeline;

import com.senotify.pulse.common.outbox.OutboxEvent;
import com.senotify.pulse.common.outbox.OutboxEventHandler;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * In-process timeline fan-out; the logic lives in {@link TimelineFanoutProcessor}, shared with the
 * timeline service. Switched off with {@code pulse.timeline.mode=remote}, when that service consumes
 * the events from Kafka instead (which needs {@code pulse.events.transport=kafka}).
 */
@Component
@ConditionalOnProperty(name = "pulse.timeline.mode", havingValue = "local", matchIfMissing = true)
class TimelineFanout implements OutboxEventHandler {

    private final TimelineFanoutProcessor processor;

    TimelineFanout(TimelineStore store, TimelineRepository repository, TimelineProperties properties,
                   MeterRegistry meters) {
        Counter writes = meters.counter("pulse.timeline.fanout.writes");
        this.processor = new TimelineFanoutProcessor(store, repository, properties.fanoutThreshold(),
                properties.followBackfill(), writes::increment);
    }

    @Override
    public Set<String> eventTypes() {
        return TimelineFanoutProcessor.EVENT_TYPES;
    }

    @Override
    public void handle(OutboxEvent event) {
        processor.handle(event);
    }
}
