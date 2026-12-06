package com.senotify.pulse.recommendation;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.RestClient;

/**
 * Asks a recommendation service for the ranking. Any failure (timeout, connection refused, bad
 * status, malformed body) falls back to the in-process pipeline, so the feed never depends on the
 * service being up.
 */
class RemoteRankingProvider implements RankingProvider {

    static final String TOKEN_HEADER = "X-Internal-Token";

    private static final Logger log = LoggerFactory.getLogger(RemoteRankingProvider.class);

    private final RestClient client;
    private final String token;
    private final RankingProvider fallback;
    private volatile String lastModelVersion;

    RemoteRankingProvider(RestClient client, String token, RankingProvider fallback) {
        this.client = client;
        this.token = token;
        this.fallback = fallback;
    }

    @Override
    public Ranking rank(long viewer) {
        try {
            Ranking ranking = client.get()
                    .uri("/internal/for-you?viewer={viewer}", viewer)
                    .header(TOKEN_HEADER, token)
                    .retrieve()
                    .body(Ranking.class);
            if (ranking == null || ranking.entries() == null || ranking.modelVersion() == null) {
                throw new IllegalStateException("empty response");
            }
            lastModelVersion = ranking.modelVersion();
            return ranking;
        } catch (RuntimeException e) {
            log.warn("Recommendation service unavailable for user {}, ranking in-process: {}", viewer, e.getMessage());
            return fallback.rank(viewer);
        }
    }

    @Override
    public String modelVersion() {
        String version = lastModelVersion;
        return version != null ? version : fallback.modelVersion();
    }
}
