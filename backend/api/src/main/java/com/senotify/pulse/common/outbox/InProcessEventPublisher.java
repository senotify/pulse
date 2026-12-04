package com.senotify.pulse.common.outbox;

import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Default transport: hands the event to every in-process handler that subscribes to its type. */
@Component
@ConditionalOnProperty(name = "pulse.events.transport", havingValue = "in-process", matchIfMissing = true)
public class InProcessEventPublisher implements EventPublisher {

    private final List<OutboxEventHandler> handlers;

    public InProcessEventPublisher(List<OutboxEventHandler> handlers) {
        this.handlers = handlers;
    }

    @Override
    public void publish(OutboxEvent event) {
        for (OutboxEventHandler handler : handlers) {
            if (handler.eventTypes().contains(event.eventType())) {
                handler.handle(event);
            }
        }
    }
}
