package com.senotify.pulse.recommendation;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/** The remote client is built from Boot's RestClient.Builder (tracing-aware) and context still starts. */
@SpringBootTest(properties = "pulse.recommendation.mode=remote")
@ActiveProfiles("test")
class RemoteModeWiringTest {

    @Autowired
    RankingProvider provider;

    @Test
    void remoteProviderIsPrimary() {
        assertThat(provider).isInstanceOf(RemoteRankingProvider.class);
    }
}
