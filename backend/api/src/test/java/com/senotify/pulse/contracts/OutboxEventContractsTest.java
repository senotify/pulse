package com.senotify.pulse.contracts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import com.senotify.pulse.support.Api;
import com.senotify.pulse.support.Api.User;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Every payload written to the outbox must validate against its versioned schema in contracts/events. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OutboxEventContractsTest {

    private static final Path CONTRACTS = Path.of("..", "..", "contracts", "events");
    private static final Path SOURCES = Path.of("src", "main", "java");
    private static final Pattern APPEND = Pattern.compile("outbox\\s*\\.append\\(\\s*\"(\\w+)\"\\s*,[^,]+,\\s*\"(\\w+)\"");
    private static final Pattern FILE = Pattern.compile("(\\w+)\\.v(\\d+)\\.json");

    record Row(String aggregateType, String eventType, String payload) {
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Autowired
    JdbcClient jdbc;

    Api api;

    @BeforeEach
    void setUp() {
        api = new Api(mvc, json);
    }

    @Test
    void everyAppendedEventHasASchemaAndEverySchemaHasAProducer() throws IOException {
        Map<String, String> produced = producedAggregates();
        assertThat(produced).isNotEmpty();
        assertThat(schemas().keySet()).containsExactlyInAnyOrderElementsOf(produced.keySet());
    }

    @Test
    void schemasDeclareTheirAggregateTypeAndVersion() throws IOException {
        Map<String, String> aggregates = producedAggregates();
        for (Map.Entry<String, JsonSchema> entry : schemas().entrySet()) {
            JsonNode schema = entry.getValue().getSchemaNode();
            assertThat(schema.path("x-version").asInt()).as(entry.getKey()).isEqualTo(1);
            assertThat(schema.path("x-aggregateType").asText()).as(entry.getKey()).isEqualTo(aggregates.get(entry.getKey()));
            assertThat(schema.path("additionalProperties").asBoolean(true)).as(entry.getKey()).isFalse();
        }
    }

    @Test
    void realPayloadsValidateAgainstTheirSchemas() throws Exception {
        long baseline = jdbc.sql("SELECT COALESCE(MAX(id), 0) FROM outbox_events").query(Long.class).single();
        exerciseEveryEvent();
        List<Row> rows = jdbc.sql("SELECT aggregate_type, event_type, payload FROM outbox_events WHERE id > :id ORDER BY id")
                .param("id", baseline)
                .query((rs, n) -> new Row(rs.getString(1), rs.getString(2), rs.getString(3)))
                .list();
        Map<String, JsonSchema> schemas = schemas();
        Set<String> emitted = rows.stream().map(Row::eventType).collect(Collectors.toSet());
        assertThat(emitted).as("the scenario must emit every event type").containsExactlyInAnyOrderElementsOf(schemas.keySet());
        for (Row row : rows) {
            JsonSchema schema = schemas.get(row.eventType());
            assertThat(schema.validate(json.readTree(row.payload())))
                    .as("%s payload %s", row.eventType(), row.payload())
                    .isEmpty();
            assertThat(schema.getSchemaNode().path("x-aggregateType").asText()).isEqualTo(row.aggregateType());
        }
    }

    @Test
    void schemasRejectMalformedPayloads() throws IOException {
        JsonSchema liked = schemas().get("PostLiked");
        assertThat(liked.validate(json.readTree("{\"postId\":1,\"userId\":2}"))).isEmpty();
        assertThat(liked.validate(json.readTree("{\"postId\":1}"))).isNotEmpty();
        assertThat(liked.validate(json.readTree("{\"postId\":\"1\",\"userId\":2}"))).isNotEmpty();
        assertThat(liked.validate(json.readTree("{\"postId\":1,\"userId\":2,\"extra\":true}"))).isNotEmpty();
    }

    private void exerciseEveryEvent() throws Exception {
        User alice = api.user("contract");
        User bob = api.user("contract");
        User carol = api.user("contract");
        long post = api.post(alice, "contract post");
        api.reply(bob, post, "contract reply");
        api.like(bob, post);
        edge(delete("/api/posts/" + post + "/like"), bob);
        api.repost(bob, post);
        edge(delete("/api/posts/" + post + "/repost"), bob);
        long doomed = api.post(alice, "to be deleted");
        edge(delete("/api/posts/" + doomed), alice);
        api.follow(bob, alice);
        api.unfollow(bob, alice);
        api.mute(bob, alice);
        api.unmute(bob, alice);
        api.block(carol, alice);
        edge(delete("/api/users/" + alice.username() + "/block"), carol);
    }

    private void edge(MockHttpServletRequestBuilder request, User user) throws Exception {
        mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + user.token()))
                .andExpect(status().is2xxSuccessful());
    }

    private Map<String, JsonSchema> schemas() throws IOException {
        JsonSchemaFactory factory = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012);
        Map<String, JsonSchema> result = new TreeMap<>();
        try (Stream<Path> files = Files.list(CONTRACTS)) {
            for (Path file : files.filter(f -> FILE.matcher(f.getFileName().toString()).matches()).toList()) {
                Matcher m = FILE.matcher(file.getFileName().toString());
                m.matches();
                assertThat(result).as("only v1 exists so far: " + file).doesNotContainKey(m.group(1));
                result.put(m.group(1), factory.getSchema(json.readTree(Files.readString(file))));
            }
        }
        return result;
    }

    /** Event type to aggregate type, discovered from every {@code outbox.append("agg", id, "Event", ...)} call. */
    private static Map<String, String> producedAggregates() throws IOException {
        Map<String, String> found = new TreeMap<>();
        try (Stream<Path> files = Files.walk(SOURCES)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                Matcher m = APPEND.matcher(Files.readString(file));
                while (m.find()) {
                    found.put(m.group(2), m.group(1));
                }
            }
        }
        return found;
    }
}
