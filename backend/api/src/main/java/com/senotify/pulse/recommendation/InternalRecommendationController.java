package com.senotify.pulse.recommendation;

import com.senotify.pulse.common.ApiException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Service-to-service ranking endpoint: this is what a recommendation service exposes. Disabled
 * (404) unless {@code pulse.recommendation.internal-token} is set, and every call must present that
 * token. It is not meant to be routed publicly.
 */
@RestController
@RequestMapping("/internal")
class InternalRecommendationController {

    private final LocalRankingProvider ranking;
    private final String token;

    InternalRecommendationController(LocalRankingProvider ranking,
                                     @Value("${pulse.recommendation.internal-token:}") String token) {
        this.ranking = ranking;
        this.token = token;
    }

    @GetMapping("/for-you")
    Ranking forYou(@RequestParam long viewer,
                   @RequestHeader(value = RemoteRankingProvider.TOKEN_HEADER, required = false) String presented) {
        if (token.isBlank()) {
            throw ApiException.notFound("Not found");
        }
        if (presented == null || !MessageDigest.isEqual(token.getBytes(StandardCharsets.UTF_8),
                presented.getBytes(StandardCharsets.UTF_8))) {
            throw ApiException.forbidden("Invalid internal token");
        }
        return ranking.rank(viewer);
    }
}
