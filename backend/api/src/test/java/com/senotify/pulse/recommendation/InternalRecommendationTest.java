package com.senotify.pulse.recommendation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.senotify.pulse.support.Api;
import com.senotify.pulse.support.Api.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = "pulse.recommendation.internal-token=test-internal-token")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class InternalRecommendationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Test
    void rejectsMissingOrWrongToken() throws Exception {
        mvc.perform(get("/internal/for-you").param("viewer", "1")).andExpect(status().isForbidden());
        mvc.perform(get("/internal/for-you").param("viewer", "1")
                .header(RemoteRankingProvider.TOKEN_HEADER, "nope")).andExpect(status().isForbidden());
    }

    @Test
    void returnsTheRankingForTheViewer() throws Exception {
        Api api = new Api(mvc, json);
        User viewer = api.user("recviewer");
        User creator = api.user("reccreator");
        long post = api.post(creator, "ranked remotely");
        for (int i = 0; i < 3; i++) {
            api.like(api.user("recfan"), post);
        }

        String body = mvc.perform(get("/internal/for-you").param("viewer", String.valueOf(viewer.id()))
                        .header(RemoteRankingProvider.TOKEN_HEADER, "test-internal-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.modelVersion").isNotEmpty())
                .andReturn().getResponse().getContentAsString();

        Ranking ranking = json.readValue(body, Ranking.class);
        assertThat(ranking.entries()).extracting(RankedEntry::postId).contains(post);
        // The same bytes the client deserializes in remote mode.
        JsonNode first = json.readTree(body).path("entries").get(0);
        assertThat(first.has("source")).isTrue();
    }
}
