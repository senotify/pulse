package com.senotify.pulse.recommendation;

import org.springframework.stereotype.Component;

/** Runs the For You pipeline in this JVM. Always present: it is also the fallback for remote mode. */
@Component
class LocalRankingProvider implements RankingProvider {

    private final ForYouPipeline pipeline;

    LocalRankingProvider(ForYouPipeline pipeline) {
        this.pipeline = pipeline;
    }

    @Override
    public Ranking rank(long viewer) {
        return new Ranking(pipeline.modelVersion(), pipeline.rank(viewer));
    }

    @Override
    public String modelVersion() {
        return pipeline.modelVersion();
    }
}
