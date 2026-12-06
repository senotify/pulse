package com.senotify.pulse.recommendation;

/**
 * Produces the ranked For You list for a viewer. The default runs the pipeline in this JVM;
 * {@code pulse.recommendation.mode=remote} asks a recommendation service instead.
 */
interface RankingProvider {

    Ranking rank(long viewer);

    /** Model version to report when a page is served from a snapshot and nothing was ranked. */
    String modelVersion();
}
