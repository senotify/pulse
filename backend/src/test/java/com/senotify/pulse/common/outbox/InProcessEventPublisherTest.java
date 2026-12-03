package com.senotify.pulse.common.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class InProcessEventPublisherTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static class Recorder implements OutboxEventHandler {
        private final Set<String> types;
        final List<OutboxEvent> seen = new ArrayList<>();

        Recorder(String... types) {
            this.types = Set.of(types);
        }

        @Override
        public Set<String> eventTypes() {
            return types;
        }

        @Override
        public void handle(OutboxEvent event) {
            seen.add(event);
        }
    }

    private static OutboxEvent event(String type) {
        return new OutboxEvent(1, "post", 7, type, MAPPER.createObjectNode(), 0);
    }

    @Test
    void deliversOnlyToHandlersSubscribedToTheType() {
        Recorder posts = new Recorder("PostCreated");
        Recorder likes = new Recorder("PostLiked");
        Recorder both = new Recorder("PostCreated", "PostLiked");
        InProcessEventPublisher publisher = new InProcessEventPublisher(List.of(posts, likes, both));

        publisher.publish(event("PostCreated"));

        assertThat(posts.seen).hasSize(1);
        assertThat(both.seen).hasSize(1);
        assertThat(likes.seen).isEmpty();
    }

    @Test
    void ignoresEventsNobodySubscribesTo() {
        Recorder posts = new Recorder("PostCreated");
        new InProcessEventPublisher(List.of(posts)).publish(event("Unknown"));
        assertThat(posts.seen).isEmpty();
    }

    @Test
    void handlerFailurePropagatesSoTheRelayCanRetry() {
        OutboxEventHandler failing = new OutboxEventHandler() {
            @Override
            public Set<String> eventTypes() {
                return Set.of("PostCreated");
            }

            @Override
            public void handle(OutboxEvent event) {
                throw new IllegalStateException("boom");
            }
        };
        InProcessEventPublisher publisher = new InProcessEventPublisher(List.of(failing));
        assertThatThrownBy(() -> publisher.publish(event("PostCreated")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("boom");
    }
}
