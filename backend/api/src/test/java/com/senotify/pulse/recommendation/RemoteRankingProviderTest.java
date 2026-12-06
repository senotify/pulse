package com.senotify.pulse.recommendation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class RemoteRankingProviderTest {

    private final Ranking local = new Ranking("local-v1",
            List.of(new RankedEntry(1, CandidateSourceType.TRENDING, "Popular right now", 0.5, null)));
    private final RankingProvider fallback = new RankingProvider() {
        @Override
        public Ranking rank(long viewer) {
            return local;
        }

        @Override
        public String modelVersion() {
            return "local-v1";
        }
    };

    private MockRestServiceServer server;
    private RemoteRankingProvider provider;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://recs");
        server = MockRestServiceServer.bindTo(builder).build();
        provider = new RemoteRankingProvider(builder.build(), "secret", fallback);
    }

    @Test
    void usesTheRemoteRankingAndRemembersItsModelVersion() {
        assertThat(provider.modelVersion()).isEqualTo("local-v1");
        server.expect(requestTo("http://recs/internal/for-you?viewer=7"))
                .andExpect(header(RemoteRankingProvider.TOKEN_HEADER, "secret"))
                .andRespond(withSuccess("""
                        {"modelVersion":"remote-v2","entries":[
                          {"postId":42,"source":"IN_NETWORK","reason":"From an account you follow","score":1.5,"features":null}]}
                        """, MediaType.APPLICATION_JSON));

        Ranking ranking = provider.rank(7);

        assertThat(ranking.modelVersion()).isEqualTo("remote-v2");
        assertThat(ranking.entries()).extracting(RankedEntry::postId).containsExactly(42L);
        assertThat(ranking.entries().get(0).source()).isEqualTo(CandidateSourceType.IN_NETWORK);
        assertThat(provider.modelVersion()).isEqualTo("remote-v2");
        server.verify();
    }

    @Test
    void fallsBackInProcessOnServerError() {
        server.expect(requestTo("http://recs/internal/for-you?viewer=7")).andRespond(withServerError());

        assertThat(provider.rank(7)).isSameAs(local);
    }

    @Test
    void fallsBackInProcessWhenTheServiceIsUnreachable() {
        server.expect(requestTo("http://recs/internal/for-you?viewer=7")).andRespond(request -> {
            throw new IOException("connection refused");
        });

        assertThat(provider.rank(7)).isSameAs(local);
    }

    @Test
    void fallsBackInProcessOnAnIncompleteBody() {
        server.expect(requestTo("http://recs/internal/for-you?viewer=7"))
                .andRespond(withSuccess("{\"modelVersion\":\"x\"}", MediaType.APPLICATION_JSON));

        assertThat(provider.rank(7)).isSameAs(local);
    }
}
