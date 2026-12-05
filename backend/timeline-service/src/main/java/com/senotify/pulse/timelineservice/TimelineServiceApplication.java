package com.senotify.pulse.timelineservice;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Dev-only service (see the {@code services} compose profile). Consumes post and follow events from
 * Kafka and keeps the Redis timelines the API reads, using the same fan-out logic as the monolith.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class TimelineServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(TimelineServiceApplication.class, args);
    }
}
