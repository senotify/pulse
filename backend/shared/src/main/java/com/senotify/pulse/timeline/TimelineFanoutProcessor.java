package com.senotify.pulse.timeline;

import com.senotify.pulse.common.outbox.OutboxEvent;
import java.util.List;
import java.util.Set;

/**
 * Keeps materialized timelines in step with outbox events. Framework-free so the monolith (as an
 * in-process handler) and the timeline service (as a Kafka consumer) share one implementation.
 * Every operation is idempotent (sorted-set adds and removes), so redelivery after a failure is harmless.
 *
 * <p>Hybrid fan-out: a post is pushed to the author's own timeline and, unless the author has at
 * least {@code fanoutThreshold} followers, to every follower's. High-reach authors are pulled and
 * merged at read time instead, which bounds the write cost of a single post.
 *
 * <p>Deleted posts are not chased through timelines: rendering skips ids that no longer exist.
 */
public class TimelineFanoutProcessor {

    public static final Set<String> EVENT_TYPES =
            Set.of("PostCreated", "PostReposted", "UserFollowed", "UserUnfollowed", "UserBlocked");

    private final TimelineStore store;
    private final TimelineGraph graph;
    private final int fanoutThreshold;
    private final int followBackfill;
    private final Runnable onFanoutWrite;

    public TimelineFanoutProcessor(TimelineStore store, TimelineGraph graph, int fanoutThreshold, int followBackfill,
                                   Runnable onFanoutWrite) {
        this.store = store;
        this.graph = graph;
        this.fanoutThreshold = fanoutThreshold;
        this.followBackfill = followBackfill;
        this.onFanoutWrite = onFanoutWrite;
    }

    public void handle(OutboxEvent event) {
        switch (event.eventType()) {
            case "PostCreated" -> {
                if (!event.hasField("replyToId")) {
                    fanOut(new TimelineEntry(event.longField("postId"), event.longField("authorId")));
                }
            }
            case "PostReposted" -> fanOut(new TimelineEntry(event.longField("postId"), event.longField("userId")));
            case "UserFollowed" -> backfill(event.longField("followerId"), event.longField("followeeId"));
            case "UserUnfollowed" -> store.removeAuthor(event.longField("followerId"), event.longField("followeeId"));
            case "UserBlocked" -> {
                long blocker = event.longField("blockerId");
                long blocked = event.longField("blockedId");
                store.removeAuthor(blocker, blocked);
                store.removeAuthor(blocked, blocker);
            }
            default -> {
            }
        }
    }

    private void fanOut(TimelineEntry entry) {
        List<TimelineEntry> one = List.of(entry);
        store.addIfPresent(entry.authorId(), one);
        onFanoutWrite.run();
        if (isHighReach(entry.authorId())) {
            return;
        }
        for (long follower : graph.followerIds(entry.authorId())) {
            store.addIfPresent(follower, one);
            onFanoutWrite.run();
        }
    }

    /** Copies the new followee's recent posts in, so the timeline doesn't wait for their next post. */
    private void backfill(long follower, long followee) {
        if (isHighReach(followee)) {
            return; // merged at read time
        }
        store.addIfPresent(follower, graph.recentByAuthors(List.of(followee), null, followBackfill));
    }

    private boolean isHighReach(long authorId) {
        return graph.followerCount(authorId) >= fanoutThreshold;
    }
}
