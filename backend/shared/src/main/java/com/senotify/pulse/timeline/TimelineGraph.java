package com.senotify.pulse.timeline;

import java.util.Collection;
import java.util.List;

/** The PostgreSQL reads fan-out needs: who follows an author, and an author's recent posts. */
public interface TimelineGraph {

    List<Long> followerIds(long userId);

    long followerCount(long userId);

    /** Recent top-level posts and reposts by the given authors, newest first. */
    List<TimelineEntry> recentByAuthors(Collection<Long> authorIds, Long beforeId, int limit);
}
