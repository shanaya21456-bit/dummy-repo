package com.ratedplay.rating.app;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ratedplay.outbox.EventHeaders;
import com.ratedplay.outbox.Events;
import com.ratedplay.outbox.Topics;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Consumes SessionCompleted and applies ratings. Partitioned by session id, so concurrency scales with
 * partitions; the service is idempotent, so redelivery is harmless. Failures are retried with backoff and
 * then dead-lettered (see KafkaErrorHandlingConfig).
 */
@Component
public class SessionCompletedListener {

    private final RatingApplicationService service;
    private final ObjectMapper mapper;

    public SessionCompletedListener(RatingApplicationService service, ObjectMapper mapper) {
        this.service = service;
        this.mapper = mapper;
    }

    @KafkaListener(topics = Topics.SESSION_EVENTS, groupId = "rating-engine", concurrency = "${ratedplay.rating.consumers:3}")
    public void onMessage(ConsumerRecord<String, String> record) throws Exception {
        if (!Events.SESSION_COMPLETED.equals(EventHeaders.eventType(record))) {
            return;
        }
        Events.SessionCompleted event = mapper.readValue(record.value(), Events.SessionCompleted.class);
        service.applySession(event.sessionId());
    }
}
