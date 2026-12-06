package com.senotify.pulse.recommendation;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** Default configuration (no internal token): the endpoint must not exist for anyone. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class InternalRecommendationDisabledTest {

    @Autowired
    MockMvc mvc;

    @Test
    void isNotFoundWithoutAConfiguredToken() throws Exception {
        mvc.perform(get("/internal/for-you").param("viewer", "1")
                .header(RemoteRankingProvider.TOKEN_HEADER, "anything")).andExpect(status().isNotFound());
    }
}
