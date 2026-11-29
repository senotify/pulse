package com.senotify.pulse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.senotify.pulse.common.outbox.OutboxRelay;
import com.senotify.pulse.support.Api;
import com.senotify.pulse.support.Api.User;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MetricsTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Autowired
    MeterRegistry meters;

    @Autowired
    OutboxRelay relay;

    private double count(String name, String... tags) {
        var counter = meters.find(name).tags(tags).counter();
        return counter == null ? 0 : counter.count();
    }

    @Test
    void countsPostsFanoutWritesAndForYouLatency() throws Exception {
        Api api = new Api(mvc, json);
        User author = api.user("metric_author");
        User follower = api.user("metric_follower");
        api.follow(follower, author);
        relay.drain();

        double posts = count("pulse.posts.created", "kind", "post");
        double replies = count("pulse.posts.created", "kind", "reply");
        double writes = count("pulse.timeline.fanout.writes");

        long id = api.post(author, "hello metrics");
        api.reply(follower, id, "a reply");
        relay.drain();

        assertThat(count("pulse.posts.created", "kind", "post")).isEqualTo(posts + 1);
        assertThat(count("pulse.posts.created", "kind", "reply")).isEqualTo(replies + 1);
        // The author's own timeline plus one follower; replies are not fanned out.
        assertThat(count("pulse.timeline.fanout.writes")).isEqualTo(writes + 2);

        long pages = meters.get("pulse.foryou.page.latency").timer().count();
        api.forYou(follower, null, 10, false);
        assertThat(meters.get("pulse.foryou.page.latency").timer().count()).isEqualTo(pages + 1);
    }

    @Test
    void prometheusEndpointIsNotServedOnTheApiPort() throws Exception {
        User user = new Api(mvc, json).user("metric_scrape");
        mvc.perform(get("/actuator/prometheus")).andExpect(status().isUnauthorized());
        mvc.perform(get("/actuator/prometheus").header("Authorization", "Bearer " + user.token()))
                .andExpect(status().isForbidden());
    }
}
