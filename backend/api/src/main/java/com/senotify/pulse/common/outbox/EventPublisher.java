package com.senotify.pulse.common.outbox;

/**
 * Transport for outbox events. {@link OutboxRelay} owns ordering, retries and dead-lettering and
 * calls {@link #publish} once per delivery attempt; a thrown exception defers the event.
 * Delivery is at-least-once, so consumers must be idempotent.
 *
 * <p>The transport is selected with {@code pulse.events.transport}: {@code in-process} (default)
 * or {@code kafka}.
 */
public interface EventPublisher {

    void publish(OutboxEvent event);
}
