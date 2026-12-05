package com.senotify.pulse.timelineservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.senotify.pulse.timeline.TimelineEntry;
import com.senotify.pulse.timeline.TimelineFanoutProcessor;
import com.senotify.pulse.timeline.TimelineGraph;
import com.senotify.pulse.timeline.TimelineStore;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Consumer logic against in-memory fakes: no broker, Redis or database. */
class TimelineEventConsumerTest {

    private final FakeStore store = new FakeStore();
    private final FakeGraph graph = new FakeGraph();
    private final AtomicInteger writes = new AtomicInteger();
    private TimelineEventConsumer consumer;

    @BeforeEach
    void setUp() {
        var processor = new TimelineFanoutProcessor(store, graph, 3, 10, writes::incrementAndGet);
        consumer = new TimelineEventConsumer(processor, new ObjectMapper());
        // users 1 (author), 2 and 3 follow 1; all three have built timelines
        graph.followers.put(1L, List.of(2L, 3L));
        for (long user : List.of(1L, 2L, 3L)) {
            store.replace(user, List.of());
        }
    }

    @Test
    void postCreatedFansOutToAuthorAndFollowers() {
        assertThat(post("100", 500, 1)).isTrue();

        assertThat(ids(1)).containsExactly(500L);
        assertThat(ids(2)).containsExactly(500L);
        assertThat(ids(3)).containsExactly(500L);
        assertThat(writes).hasValue(3);
    }

    @Test
    void timelineThatWasNeverBuiltIsNotCreated() {
        graph.followers.put(1L, List.of(2L, 9L));

        post("100", 500, 1);

        assertThat(store.exists(9)).isFalse();
    }

    @Test
    void repliesAreNotFannedOut() {
        consumer.accept("PostCreated", "101", "501", "{\"postId\":501,\"authorId\":1,\"replyToId\":500}");

        assertThat(ids(2)).isEmpty();
    }

    @Test
    void highReachAuthorsAreOnlyWrittenToTheirOwnTimeline() {
        graph.followers.put(1L, List.of(2L, 3L, 4L)); // threshold in this test is 3

        post("100", 500, 1);

        assertThat(ids(1)).containsExactly(500L);
        assertThat(ids(2)).isEmpty();
    }

    @Test
    void repostFansOutUnderTheReposter() {
        graph.followers.put(2L, List.of(3L));

        consumer.accept("PostReposted", "102", "600", "{\"postId\":600,\"userId\":2,\"originalPostId\":500}");

        assertThat(store.page(3, null, 10)).containsExactly(new TimelineEntry(600, 2));
    }

    @Test
    void followBackfillsRecentPostsAndUnfollowRemovesThem() {
        graph.recent.put(1L, List.of(new TimelineEntry(500, 1), new TimelineEntry(400, 1)));
        store.replace(4, List.of());

        consumer.accept("UserFollowed", "103", "4", "{\"followerId\":4,\"followeeId\":1}");
        assertThat(ids(4)).containsExactly(500L, 400L);

        consumer.accept("UserUnfollowed", "104", "4", "{\"followerId\":4,\"followeeId\":1}");
        assertThat(ids(4)).isEmpty();
    }

    @Test
    void blockRemovesEachSidesPostsFromTheOther() {
        store.replace(2, List.of(new TimelineEntry(1, 3)));
        store.replace(3, List.of(new TimelineEntry(2, 2)));

        consumer.accept("UserBlocked", "105", "2", "{\"blockerId\":2,\"blockedId\":3}");

        assertThat(ids(2)).isEmpty();
        assertThat(ids(3)).isEmpty();
    }

    @Test
    void redeliveredEventIsAppliedOnce() {
        assertThat(post("100", 500, 1)).isTrue();
        assertThat(post("100", 500, 1)).isFalse();

        assertThat(writes).hasValue(3);
    }

    @Test
    void failedEventIsRetriedRatherThanRemembered() {
        store.failing = true;
        assertThatThrownBy(() -> post("100", 500, 1)).isInstanceOf(IllegalStateException.class);

        store.failing = false;
        assertThat(post("100", 500, 1)).isTrue();
        assertThat(ids(2)).containsExactly(500L);
    }

    @Test
    void otherEventTypesAreIgnored() {
        assertThat(consumer.accept("PostLiked", "106", "500", "{\"postId\":500,\"userId\":2}")).isFalse();
        assertThat(consumer.accept(null, null, null, "{}")).isFalse();
    }

    @Test
    void malformedRecordsAreRejected() {
        assertThatThrownBy(() -> consumer.accept("PostCreated", "107", "500", "not json"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> consumer.accept("PostCreated", "abc", "500", "{}"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private boolean post(String eventId, long postId, long authorId) {
        return consumer.accept("PostCreated", eventId, Long.toString(postId),
                "{\"postId\":" + postId + ",\"authorId\":" + authorId + "}");
    }

    private List<Long> ids(long userId) {
        return store.page(userId, null, 100).stream().map(TimelineEntry::postId).toList();
    }

    private static class FakeGraph implements TimelineGraph {
        final Map<Long, List<Long>> followers = new HashMap<>();
        final Map<Long, List<TimelineEntry>> recent = new HashMap<>();

        @Override
        public List<Long> followerIds(long userId) {
            return followers.getOrDefault(userId, List.of());
        }

        @Override
        public long followerCount(long userId) {
            return followerIds(userId).size();
        }

        @Override
        public List<TimelineEntry> recentByAuthors(Collection<Long> authorIds, Long beforeId, int limit) {
            return authorIds.stream().flatMap(a -> recent.getOrDefault(a, List.of()).stream()).limit(limit).toList();
        }
    }

    private static class FakeStore implements TimelineStore {
        final Map<Long, List<TimelineEntry>> timelines = new HashMap<>();
        boolean failing;

        @Override
        public boolean exists(long userId) {
            return timelines.containsKey(userId);
        }

        @Override
        public void addIfPresent(long userId, Collection<TimelineEntry> entries) {
            if (failing) {
                throw new IllegalStateException("simulated outage");
            }
            List<TimelineEntry> timeline = timelines.get(userId);
            if (timeline != null) {
                timeline.addAll(entries);
            }
        }

        @Override
        public void replace(long userId, List<TimelineEntry> entries) {
            timelines.put(userId, new ArrayList<>(entries));
        }

        @Override
        public List<TimelineEntry> page(long userId, Long beforeId, int count) {
            return timelines.getOrDefault(userId, List.of()).stream()
                    .filter(e -> beforeId == null || e.postId() < beforeId)
                    .sorted(Comparator.comparingLong(TimelineEntry::postId).reversed())
                    .limit(count)
                    .toList();
        }

        @Override
        public void removeAuthor(long userId, long authorId) {
            List<TimelineEntry> timeline = timelines.get(userId);
            if (timeline != null) {
                timeline.removeIf(e -> e.authorId() == authorId);
            }
        }

        @Override
        public void evict(long userId) {
            timelines.remove(userId);
        }
    }
}
