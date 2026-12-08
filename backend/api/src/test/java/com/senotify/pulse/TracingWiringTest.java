package com.senotify.pulse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** Tracing is wired but sampling stays off unless configured, so production behaviour is unchanged. */
// Spring Boot test contexts switch tracing off unless asked to keep it.
@AutoConfigureObservability
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TracingWiringTest {

    @Autowired
    Tracer tracer;

    @Autowired
    Propagator propagator;

    @Autowired
    MockMvc mvc;

    @Value("${management.tracing.sampling.probability}")
    double sampling;

    @Test
    void tracerAndPropagatorAreAvailable() {

        assertThat(tracer).isNotNull();
        var span = tracer.nextSpan().name("wiring").start();
        try {
            var carrier = new java.util.HashMap<String, String>();
            propagator.inject(span.context(), carrier, java.util.Map::put);
            assertThat(carrier).containsKey("traceparent");
        } finally {
            span.end();
        }
    }

    @Test
    void samplingIsOffByDefault() {
        assertThat(sampling).isZero();
    }

    @Test
    void requestsWithATraceparentHeaderStillSucceed() throws Exception {
        mvc.perform(get("/actuator/health")
                        .header("traceparent", "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                        .exists("X-Request-Id"));
        assertThat(tracer.currentSpan()).isNull();
    }
}
