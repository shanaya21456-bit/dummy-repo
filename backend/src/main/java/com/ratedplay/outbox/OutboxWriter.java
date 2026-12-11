package com.ratedplay.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Writes an event in the caller's transaction (MANDATORY), so the event exists if and only if the state
 * change committed. Avoids the dual-write problem of publishing to Kafka directly from a service.
 */
@Component
public class OutboxWriter {

    private final JdbcClient jdbc;
    private final ObjectMapper mapper;

    public OutboxWriter(JdbcClient jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void write(String topic, String aggregateType, UUID aggregateId, String eventType, Object payload) {
        String json;
        try {
            json = mapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot serialise " + eventType, e);
        }
        jdbc.sql("""
                        INSERT INTO outbox_events (aggregate_type, aggregate_id, event_type, topic, payload)
                        VALUES (:type, :id, :event, :topic, CAST(:payload AS jsonb))
                        """)
                .param("type", aggregateType)
                .param("id", aggregateId)
                .param("event", eventType)
                .param("topic", topic)
                .param("payload", json)
                .update();
    }
}
