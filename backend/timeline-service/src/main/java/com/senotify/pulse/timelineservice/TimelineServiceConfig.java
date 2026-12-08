package com.senotify.pulse.timelineservice;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.senotify.pulse.timeline.RedisTimelineStore;
import com.senotify.pulse.timeline.TimelineFanoutProcessor;
import com.senotify.pulse.timeline.TimelineGraph;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

@Configuration
class TimelineServiceConfig {

    @Bean
    RedisTimelineStore timelineStore(StringRedisTemplate redis, TimelineServiceProperties properties) {
        return new RedisTimelineStore(redis, properties.capacity(), properties.idleTtl());
    }

    @Bean
    TimelineFanoutProcessor fanoutProcessor(RedisTimelineStore store, TimelineGraph graph,
                                            TimelineServiceProperties properties, MeterRegistry meters) {
        var writes = meters.counter("pulse.timeline.fanout.writes");
        return new TimelineFanoutProcessor(store, graph, properties.fanoutThreshold(), properties.followBackfill(),
                writes::increment);
    }

    @Bean
    TimelineEventConsumer timelineEventConsumer(TimelineFanoutProcessor processor, ObjectMapper json) {
        return new TimelineEventConsumer(processor, json);
    }

    @Bean
    RecordTracing recordTracing(ObjectProvider<Tracer> tracer, ObjectProvider<Propagator> propagator) {
        return new RecordTracing(tracer.getIfAvailable(), propagator.getIfAvailable());
    }

    @Bean
    @ConditionalOnProperty(name = "pulse.timeline.consumer.enabled", havingValue = "true", matchIfMissing = true)
    KafkaTimelineListener kafkaTimelineListener(TimelineServiceProperties properties,
                                                TimelineEventConsumer consumer,
                                                RecordTracing tracing) {
        return new KafkaTimelineListener(properties.consumer(), consumer, tracing);
    }
}
