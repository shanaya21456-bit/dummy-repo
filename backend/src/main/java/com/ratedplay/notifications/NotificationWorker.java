package com.ratedplay.notifications;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ratedplay.common.Jdbc;
import com.ratedplay.outbox.EventHeaders;
import com.ratedplay.outbox.Events;
import com.ratedplay.outbox.Topics;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Turns domain events into push notifications (roadmap Phase 1): booking confirmed, waitlist offers,
 * ratings ready, promotions — plus scheduled session reminders and "a session in your band opened".
 * Every enqueue is deduplicated, so Kafka redelivery and repeated scheduler runs are harmless.
 */
@Component
public class NotificationWorker {

    private final NotificationService notifications;
    private final ObjectMapper mapper;
    private final JdbcClient jdbc;
    private final Clock clock;

    public NotificationWorker(NotificationService notifications, ObjectMapper mapper, JdbcClient jdbc, Clock clock) {
        this.notifications = notifications;
        this.mapper = mapper;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @KafkaListener(topics = Topics.BOOKING_EVENTS, groupId = "notifications")
    @Transactional
    public void onBookingEvent(ConsumerRecord<String, String> record) throws Exception {
        switch (String.valueOf(EventHeaders.eventType(record))) {
            case Events.BOOKING_CONFIRMED -> {
                var e = mapper.readValue(record.value(), Events.BookingConfirmed.class);
                notifications.enqueueOnce(e.playerId(), "BOOKING_CONFIRMED", "You're in!",
                        "Your seat is confirmed. See you on court.",
                        Map.of("sessionId", e.sessionId().toString()), "booking:" + e.bookingId());
            }
            case Events.WAITLIST_SEAT_OFFERED -> {
                var e = mapper.readValue(record.value(), Events.WaitlistSeatOffered.class);
                notifications.enqueueOnce(e.playerId(), "WAITLIST_OFFER", "A seat opened up",
                        "You have 30 minutes to claim your seat.",
                        Map.of("sessionId", e.sessionId().toString(), "bookingId", e.bookingId().toString()),
                        "waitlist:" + e.bookingId());
            }
            default -> {
                // Other booking events need no push.
            }
        }
    }

    @KafkaListener(topics = Topics.RATING_EVENTS, groupId = "notifications")
    @Transactional
    public void onRatingEvent(ConsumerRecord<String, String> record) throws Exception {
        switch (String.valueOf(EventHeaders.eventType(record))) {
            case Events.RATINGS_UPDATED -> {
                var e = mapper.readValue(record.value(), Events.RatingsUpdated.class);
                List<UUID> players = jdbc.sql(
                                "SELECT player_id FROM session_rating_results WHERE session_id = :s")
                        .param("s", e.sessionId()).query(UUID.class).list();
                for (UUID playerId : players) {
                    notifications.enqueueOnce(playerId, "RATINGS_READY", "Your rating moved",
                            "Tap to see your rating reveal.",
                            Map.of("sessionId", e.sessionId().toString()), "ratings:" + e.sessionId());
                }
            }
            case Events.PLAYER_PROMOTED -> {
                var e = mapper.readValue(record.value(), Events.PlayerPromoted.class);
                notifications.enqueueOnce(e.playerId(), "PROMOTED", "Promoted!",
                        "You've moved up to band " + e.band() + ".",
                        Map.of("band", e.band()), "promoted:" + e.playerId() + ":" + e.band() + ":"
                                + clock.instant().toEpochMilli() / Duration.ofDays(30).toMillis());
            }
            default -> {
            }
        }
    }

    /** 24 h and 2 h reminders for confirmed bookings (spec §6). */
    @Scheduled(fixedDelayString = "${ratedplay.jobs.reminders-ms:900000}")
    @Transactional
    public int sendReminders() {
        int sent = 0;
        for (Duration lead : List.of(Duration.ofHours(24), Duration.ofHours(2))) {
            Instant from = clock.instant().plus(lead).minus(Duration.ofMinutes(15));
            Instant to = clock.instant().plus(lead).plus(Duration.ofMinutes(15));
            var rows = jdbc.sql("""
                            SELECT b.player_id, s.id AS session_id, v.name AS venue_name
                            FROM bookings b JOIN sessions s ON s.id = b.session_id
                            JOIN venues v ON v.id = s.venue_id
                            WHERE b.state IN ('CONFIRMED','CHECKED_IN') AND s.starts_at >= :from AND s.starts_at < :to
                            """).param("from", Jdbc.ts(from)).param("to", Jdbc.ts(to))
                    .query((rs, i) -> new Object[]{Jdbc.uuid(rs, "player_id"), Jdbc.uuid(rs, "session_id"),
                            rs.getString("venue_name")})
                    .list();
            for (Object[] r : rows) {
                boolean added = notifications.enqueueOnce((UUID) r[0], "SESSION_REMINDER",
                        lead.toHours() >= 24 ? "Session tomorrow" : "Session soon",
                        "Your session at " + r[2] + " starts in about " + lead.toHours() + " hours.",
                        Map.of("sessionId", r[1].toString()),
                        "reminder:" + r[1] + ":" + lead.toHours() + "h");
                if (added) sent++;
            }
        }
        return sent;
    }

    /** "A session in your band opened" for sessions created in the last day with seats left. */
    @Scheduled(fixedDelayString = "${ratedplay.jobs.band-opened-ms:3600000}")
    @Transactional
    public int notifyBandOpened() {
        int sent = 0;
        var sessions = jdbc.sql("""
                        SELECT s.id, s.city, s.band_min, s.band_max, v.name AS venue_name
                        FROM sessions s JOIN venues v ON v.id = s.venue_id
                        WHERE s.status = 'OPEN' AND s.club_id IS NULL
                          AND s.created_at > :since AND s.starts_at > :now AND s.booked_count < s.capacity
                        """).param("since", Jdbc.ts(clock.instant().minus(Duration.ofDays(1))))
                .param("now", Jdbc.ts(clock.instant()))
                .query((rs, i) -> new Object[]{Jdbc.uuid(rs, "id"), rs.getString("city"),
                        rs.getDouble("band_min"), rs.getDouble("band_max"), rs.getString("venue_name")})
                .list();
        for (Object[] s : sessions) {
            List<UUID> eligible = jdbc.sql("""
                            SELECT p.id FROM players p
                            JOIN player_ratings r ON r.player_id = p.id AND r.sport = 'BADMINTON'
                            WHERE p.city = :city AND r.rating >= :min - 50 AND r.rating < :max + 50
                              AND NOT EXISTS (SELECT 1 FROM bookings b WHERE b.session_id = :sid AND b.player_id = p.id
                                              AND b.state IN ('PENDING_PAYMENT','CONFIRMED','CHECKED_IN'))
                            LIMIT 200
                            """).param("city", s[1]).param("min", s[2]).param("max", s[3]).param("sid", s[0])
                    .query(UUID.class).list();
            for (UUID playerId : eligible) {
                if (notifications.enqueueOnce(playerId, "BAND_SESSION_OPENED", "A session in your band opened",
                        "New session at " + s[4] + " — grab a seat before it fills.",
                        Map.of("sessionId", s[0].toString()), "band-opened:" + s[0])) {
                    sent++;
                }
            }
        }
        return sent;
    }
}
