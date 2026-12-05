package com.senotify.pulse.timelineservice;

import com.senotify.pulse.timeline.TimelineEntry;
import com.senotify.pulse.timeline.TimelineGraph;
import java.sql.Types;
import java.util.Collection;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The follow graph and recent posts, read from the API's PostgreSQL (the service writes nothing there). */
@Repository
class JdbcTimelineGraph implements TimelineGraph {

    private final JdbcClient jdbc;

    JdbcTimelineGraph(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<Long> followerIds(long userId) {
        return jdbc.sql("SELECT follower_id FROM follows WHERE followee_id = :u")
                .param("u", userId)
                .query(Long.class)
                .list();
    }

    @Override
    public long followerCount(long userId) {
        return jdbc.sql("SELECT COUNT(*) FROM follows WHERE followee_id = :u")
                .param("u", userId)
                .query(Long.class)
                .single();
    }

    @Override
    public List<TimelineEntry> recentByAuthors(Collection<Long> authorIds, Long beforeId, int limit) {
        if (authorIds.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("""
                SELECT p.id AS post_id, p.author_id FROM posts p
                WHERE p.reply_to_id IS NULL
                  AND p.author_id IN (:authors)
                  AND (:before IS NULL OR p.id < :before)
                ORDER BY p.id DESC
                LIMIT :limit
                """)
                .param("authors", authorIds)
                .param("before", beforeId, Types.BIGINT)
                .param("limit", limit)
                .query(TimelineEntry.class)
                .list();
    }
}
