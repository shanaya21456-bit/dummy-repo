package com.ratedplay.config;

import com.ratedplay.outbox.Topics;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

/** Partition counts sized for horizontal consumer scaling; keys are aggregate ids so per-session order holds.
 *  Configurable because free-tier Kafka (e.g. Aiven free: max 2 partitions/topic, 1 replica) cannot
 *  take the production defaults — set KAFKA_PARTITIONS_*=2 and KAFKA_REPLICAS=1 there. */
@Configuration
public class KafkaTopicsConfig {

    private final int replicas;
    private final int sessionPartitions;
    private final int bookingPartitions;
    private final int ratingPartitions;

    public KafkaTopicsConfig(@Value("${ratedplay.kafka.replicas:3}") int replicas,
                             @Value("${ratedplay.kafka.partitions.session:24}") int sessionPartitions,
                             @Value("${ratedplay.kafka.partitions.booking:24}") int bookingPartitions,
                             @Value("${ratedplay.kafka.partitions.rating:12}") int ratingPartitions) {
        this.replicas = replicas;
        this.sessionPartitions = sessionPartitions;
        this.bookingPartitions = bookingPartitions;
        this.ratingPartitions = ratingPartitions;
    }

    @Bean
    NewTopic sessionEvents() {
        return TopicBuilder.name(Topics.SESSION_EVENTS).partitions(sessionPartitions).replicas(replicas).build();
    }

    @Bean
    NewTopic bookingEvents() {
        return TopicBuilder.name(Topics.BOOKING_EVENTS).partitions(bookingPartitions).replicas(replicas).build();
    }

    @Bean
    NewTopic ratingEvents() {
        return TopicBuilder.name(Topics.RATING_EVENTS).partitions(ratingPartitions).replicas(replicas).build();
    }
}
