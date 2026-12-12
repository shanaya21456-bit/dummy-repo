package com.ratedplay.notifications;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Push notifications via the Expo push service. Notifications are first written to the
 * {@code notifications} table (so they survive restarts and can be shown in-app), then a scheduled
 * dispatcher sends pending rows to every registered device token of the player.
 * Set {@code ratedplay.notifications.expo-enabled=false} to log instead of sending (local dev).
 */
@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);
    private static final String EXPO_PUSH_URL = "https://exp.host/--/api/v2/push/send";

    private final JdbcClient jdbc;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final boolean expoEnabled;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    public NotificationService(JdbcClient jdbc, ObjectMapper mapper, Clock clock,
                               @Value("${ratedplay.notifications.expo-enabled:true}") boolean expoEnabled) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.clock = clock;
        this.expoEnabled = expoEnabled;
    }

    public record Notification(UUID id, UUID playerId, String type, String title, String body,
                               String state, Instant createdAt) {
    }

    @Transactional
    public UUID enqueue(UUID playerId, String type, String title, String body, Map<String, Object> data) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                        INSERT INTO notifications (id, player_id, type, title, body, data)
                        VALUES (:id, :p, :type, :title, :body, CAST(:data AS jsonb))
                        """).param("id", id).param("p", playerId).param("type", type).param("title", title)
                .param("body", body).param("data", toJson(data)).update();
        return id;
    }

    /** Enqueues unless an identical (player, type, dedupeKey in data) notification already exists. */
    @Transactional
    public boolean enqueueOnce(UUID playerId, String type, String title, String body,
                               Map<String, Object> data, String dedupeKey) {
        boolean exists = jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM notifications
                                       WHERE player_id = :p AND type = :type AND data->>'dedupeKey' = :key)
                        """).param("p", playerId).param("type", type).param("key", dedupeKey)
                .query(Boolean.class).single();
        if (exists) {
            return false;
        }
        Map<String, Object> withKey = new java.util.HashMap<>(data);
        withKey.put("dedupeKey", dedupeKey);
        enqueue(playerId, type, title, body, withKey);
        return true;
    }

    @Transactional(readOnly = true)
    public List<Notification> forPlayer(UUID playerId, int limit) {
        return jdbc.sql("""
                        SELECT id, player_id, type, title, body, state, created_at FROM notifications
                        WHERE player_id = :p ORDER BY created_at DESC LIMIT :limit
                        """).param("p", playerId).param("limit", Math.min(Math.max(limit, 1), 100))
                .query((rs, i) -> new Notification(com.ratedplay.common.Jdbc.uuid(rs, "id"),
                        com.ratedplay.common.Jdbc.uuid(rs, "player_id"), rs.getString("type"),
                        rs.getString("title"), rs.getString("body"), rs.getString("state"),
                        com.ratedplay.common.Jdbc.instant(rs, "created_at")))
                .list();
    }

    @Scheduled(fixedDelayString = "${ratedplay.jobs.notifications-ms:15000}")
    @Transactional
    public int dispatchPending() {
        List<Notification> pending = jdbc.sql("""
                        SELECT id, player_id, type, title, body, state, created_at FROM notifications
                        WHERE state = 'PENDING' ORDER BY created_at LIMIT 200 FOR UPDATE SKIP LOCKED
                        """)
                .query((rs, i) -> new Notification(com.ratedplay.common.Jdbc.uuid(rs, "id"),
                        com.ratedplay.common.Jdbc.uuid(rs, "player_id"), rs.getString("type"),
                        rs.getString("title"), rs.getString("body"), rs.getString("state"),
                        com.ratedplay.common.Jdbc.instant(rs, "created_at")))
                .list();
        for (Notification n : pending) {
            List<String> tokens = jdbc.sql("SELECT token FROM device_tokens WHERE player_id = :p")
                    .param("p", n.playerId()).query(String.class).list();
            boolean sent = tokens.isEmpty() || sendExpo(tokens, n);
            jdbc.sql("UPDATE notifications SET state = :st, sent_at = :at WHERE id = :id")
                    .param("st", sent ? "SENT" : "FAILED")
                    .param("at", com.ratedplay.common.Jdbc.ts(clock.instant()))
                    .param("id", n.id()).update();
        }
        return pending.size();
    }

    /** Expo push payload for one notification to many devices. Pure, so it is unit-testable. */
    public static List<Map<String, Object>> expoPayload(List<String> tokens, String title, String body,
                                                 Map<String, Object> data) {
        return tokens.stream()
                .map(t -> Map.<String, Object>of("to", t, "title", title, "body", body, "data", data,
                        "sound", "default"))
                .toList();
    }

    private boolean sendExpo(List<String> tokens, Notification n) {
        if (!expoEnabled) {
            log.info("Push (disabled) to {} devices: {} — {}", tokens.size(), n.title(), n.body());
            return true;
        }
        try {
            String payload = mapper.writeValueAsString(
                    expoPayload(tokens, n.title(), n.body(), Map.of("type", n.type(), "notificationId", n.id().toString())));
            HttpResponse<String> res = http.send(HttpRequest.newBuilder(URI.create(EXPO_PUSH_URL))
                            .header("Content-Type", "application/json")
                            .header("Accept", "application/json")
                            .timeout(Duration.ofSeconds(10))
                            .POST(HttpRequest.BodyPublishers.ofString(payload)).build(),
                    HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() / 100 != 2) {
                log.warn("Expo push failed {}: {}", res.statusCode(), res.body());
                return false;
            }
            return true;
        } catch (Exception e) {
            log.warn("Expo push failed", e);
            return false;
        }
    }

    private String toJson(Map<String, Object> data) {
        try {
            return mapper.writeValueAsString(data == null ? Map.of() : data);
        } catch (JsonProcessingException e) {
            return "{}";
        }
    }
}
