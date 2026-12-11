package com.ratedplay.outbox;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Publishes outbox rows to Kafka. Safe to run on every pod: rows are claimed with
 * FOR UPDATE SKIP LOCKED, so pods share the backlog instead of double-publishing.
 * Delivery is at-least-once; every consumer is idempotent. Key = aggregate id keeps per-aggregate ordering.
 */
@Component
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private final JdbcClient jdbc;
    private final KafkaTemplate<String, String> kafka;
    private final int batchSize;

    public OutboxRelay(JdbcClient jdbc, KafkaTemplate<String, String> kafka,
                       @Value("${ratedplay.outbox.batch-size:200}") int batchSize) {
        this.jdbc = jdbc;
        this.kafka = kafka;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${ratedplay.outbox.poll-interval-ms:500}")
    @Transactional
    public void relay() {
        List<Row> rows = jdbc.sql("""
                        SELECT id, aggregate_id, event_type, topic, payload::text AS payload
                        FROM outbox_events
                        WHERE published_at IS NULL
                        ORDER BY id
                        LIMIT :limit
                        FOR UPDATE SKIP LOCKED
                        """)
                .param("limit", batchSize)
                .query((rs, i) -> new Row(rs.getLong("id"), rs.getObject("aggregate_id", UUID.class),
                        rs.getString("event_type"), rs.getString("topic"), rs.getString("payload")))
                .list();
        if (rows.isEmpty()) {
            return;
        }

        List<CompletableFuture<?>> sends = rows.stream()
                .<CompletableFuture<?>>map(r -> kafka.send(MessageBuilder.withPayload(r.payload())
                        .setHeader(KafkaHeaders.TOPIC, r.topic())
                        .setHeader(KafkaHeaders.KEY, r.aggregateId().toString())
                        // byte[] headers pass through the header mapper untouched (no JSON quoting)
                        .setHeader(EventHeaders.EVENT_TYPE, r.eventType().getBytes(StandardCharsets.UTF_8))
                        .setHeader(EventHeaders.OUTBOX_ID, Long.toString(r.id()).getBytes(StandardCharsets.UTF_8))
                        .build()))
                .toList();
        try {
            CompletableFuture.allOf(sends.toArray(CompletableFuture[]::new)).get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            // Roll back the claim; rows stay unpublished and are retried on the next tick.
            log.warn("Outbox publish failed for {} rows, will retry", rows.size(), e);
            throw new IllegalStateException("Outbox publish failed", e);
        }

        jdbc.sql("UPDATE outbox_events SET published_at = now() WHERE id IN (:ids)")
                .param("ids", rows.stream().map(Row::id).toList())
                .update();
    }

    /** Housekeeping: published rows are only needed briefly for debugging. */
    @Scheduled(cron = "${ratedplay.outbox.cleanup-cron:0 15 3 * * *}")
    @Transactional
    public void purgePublished() {
        int deleted = jdbc.sql("DELETE FROM outbox_events WHERE published_at < now() - interval '3 days'").update();
        log.info("Purged {} published outbox rows", deleted);
    }

    private record Row(long id, UUID aggregateId, String eventType, String topic, String payload) {
    }
}
