package com.ratedplay.config;

import com.ratedplay.outbox.Topics;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

/** Partition counts sized for horizontal consumer scaling; keys are aggregate ids so per-session order holds. */
@Configuration
public class KafkaTopicsConfig {

    private final int replicas;

    public KafkaTopicsConfig(@Value("${ratedplay.kafka.replicas:3}") int replicas) {
        this.replicas = replicas;
    }

    @Bean
    NewTopic sessionEvents() {
        return TopicBuilder.name(Topics.SESSION_EVENTS).partitions(24).replicas(replicas).build();
    }

    @Bean
    NewTopic bookingEvents() {
        return TopicBuilder.name(Topics.BOOKING_EVENTS).partitions(24).replicas(replicas).build();
    }

    @Bean
    NewTopic ratingEvents() {
        return TopicBuilder.name(Topics.RATING_EVENTS).partitions(12).replicas(replicas).build();
    }
}
