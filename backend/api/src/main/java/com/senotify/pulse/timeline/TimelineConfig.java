package com.senotify.pulse.timeline;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

@Configuration
class TimelineConfig {

    @Bean
    RedisTimelineStore redisTimelineStore(StringRedisTemplate redis, TimelineProperties properties) {
        return new RedisTimelineStore(redis, properties.capacity(), properties.idleTtl());
    }
}
