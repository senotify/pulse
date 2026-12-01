package com.senotify.pulse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RequestIdTest {

    @Autowired
    MockMvc mvc;

    @Test
    void generatesAnIdWhenNoneIsSent() throws Exception {
        String id = mvc.perform(get("/actuator/health")).andReturn().getResponse().getHeader("X-Request-Id");
        assertThat(id).isNotNull();
        UUID.fromString(id);
    }

    @Test
    void reusesAWellFormedIncomingId() throws Exception {
        String id = mvc.perform(get("/actuator/health").header("X-Request-Id", "abc-123.DEF_4"))
                .andReturn().getResponse().getHeader("X-Request-Id");
        assertThat(id).isEqualTo("abc-123.DEF_4");
    }

    @Test
    void replacesMalformedIds() throws Exception {
        String id = mvc.perform(get("/actuator/health").header("X-Request-Id", "bad id\"{}"))
                .andReturn().getResponse().getHeader("X-Request-Id");
        assertThat(id).isNotEqualTo("bad id\"{}");
        UUID.fromString(id);
    }

    @Test
    void clearsTheMdcAfterTheRequest() throws Exception {
        mvc.perform(get("/actuator/health"));
        assertThat(MDC.get("requestId")).isNull();
    }
}
