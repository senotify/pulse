package com.senotify.pulse.recommendation;

import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** Switches For You ranking to a remote recommendation service when {@code pulse.recommendation.mode=remote}. */
@Configuration
@ConditionalOnProperty(name = "pulse.recommendation.mode", havingValue = "remote")
class RankingProviderConfig {

    @Bean
    @Primary
    RankingProvider remoteRankingProvider(LocalRankingProvider local,
                                          RestClient.Builder restClientBuilder,
                                          @Value("${pulse.recommendation.remote.url}") String url,
                                          @Value("${pulse.recommendation.remote.timeout:PT1S}") Duration timeout,
                                          @Value("${pulse.recommendation.internal-token:}") String token) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(timeout);
        factory.setReadTimeout(timeout);
        // Boot's builder carries the observation setup, so calls add a client span and a traceparent header.
        RestClient client = restClientBuilder
                .baseUrl(url)
                .requestFactory(factory)
                .build();
        return new RemoteRankingProvider(client, token, local);
    }
}
