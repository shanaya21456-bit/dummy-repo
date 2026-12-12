package com.ratedplay.booking;

import com.ratedplay.common.Jdbc;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Types;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Repository
public class BookingRepository {

    private static final RowMapper<BookingRow> MAPPER = (rs, i) -> new BookingRow(
            Jdbc.uuid(rs, "id"), Jdbc.uuid(rs, "session_id"), Jdbc.uuid(rs, "player_id"),
            BookingState.valueOf(rs.getString("state")), rs.getString("idempotency_key"),
            rs.getString("payment_intent_id"), rs.getInt("amount_minor"), Jdbc.instant(rs, "hold_expires_at"),
            Jdbc.instant(rs, "checked_in_at"));

    private final JdbcClient jdbc;

    public BookingRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(BookingRow b) {
        jdbc.sql("""
                        INSERT INTO bookings (id, session_id, player_id, state, idempotency_key, amount_minor, hold_expires_at)
                        VALUES (:id, :s, :p, :state, :key, :amount, :hold)
                        """)
                .param("id", b.id()).param("s", b.sessionId()).param("p", b.playerId())
                .param("state", b.state().name()).param("key", b.idempotencyKey())
                .param("amount", b.amountMinor()).param("hold", Jdbc.ts(b.holdExpiresAt()), Types.TIMESTAMP_WITH_TIMEZONE)
                .update();
    }

    public Optional<BookingRow> findByIdempotencyKey(UUID playerId, String key) {
        return jdbc.sql("SELECT * FROM bookings WHERE player_id = :p AND idempotency_key = :k")
                .param("p", playerId).param("k", key).query(MAPPER).optional();
    }

    public Optional<BookingRow> find(UUID id) {
        return jdbc.sql("SELECT * FROM bookings WHERE id = :id").param("id", id).query(MAPPER).optional();
    }

    public Optional<BookingRow> lock(UUID id) {
        return jdbc.sql("SELECT * FROM bookings WHERE id = :id FOR UPDATE").param("id", id).query(MAPPER).optional();
    }

    public Optional<BookingRow> lockByPaymentIntent(String intentId) {
        return jdbc.sql("SELECT * FROM bookings WHERE payment_intent_id = :i FOR UPDATE")
                .param("i", intentId).query(MAPPER).optional();
    }

    public void attachPaymentIntent(UUID id, String intentId) {
        jdbc.sql("""
                        UPDATE bookings SET payment_intent_id = :i, updated_at = now(), version = version + 1
                        WHERE id = :id AND payment_intent_id IS NULL
                        """)
                .param("i", intentId).param("id", id).update();
    }

    public void updateState(UUID id, BookingState state, String cancelOutcome) {
        jdbc.sql("""
                        UPDATE bookings SET state = :st, cancel_outcome = COALESCE(:co, cancel_outcome),
                            hold_expires_at = CASE WHEN :st = 'PENDING_PAYMENT' THEN hold_expires_at ELSE NULL END,
                            updated_at = now(), version = version + 1
                        WHERE id = :id
                        """)
                .param("st", state.name()).param("co", cancelOutcome, Types.VARCHAR).param("id", id).update();
    }

    /** Claimed with SKIP LOCKED so every pod can run the expiry job concurrently. */
    public List<BookingRow> lockExpiredHolds(Instant now, int limit) {
        return jdbc.sql("""
                        SELECT * FROM bookings
                        WHERE state = 'PENDING_PAYMENT' AND hold_expires_at < :now
                        ORDER BY hold_expires_at
                        LIMIT :limit
                        FOR UPDATE SKIP LOCKED
                        """)
                .param("now", Jdbc.ts(now)).param("limit", limit).query(MAPPER).list();
    }

    public boolean checkIn(UUID sessionId, UUID playerId, Instant at) {
        return jdbc.sql("""
                        UPDATE bookings SET state = 'CHECKED_IN', checked_in_at = :at, updated_at = now(),
                            version = version + 1
                        WHERE session_id = :s AND player_id = :p AND state = 'CONFIRMED'
                        """)
                .param("at", Jdbc.ts(at)).param("s", sessionId).param("p", playerId).update() == 1;
    }

    public List<UUID> checkedInPlayers(UUID sessionId) {
        return jdbc.sql("SELECT player_id FROM bookings WHERE session_id = :s AND state = 'CHECKED_IN' ORDER BY checked_in_at")
                .param("s", sessionId).query(UUID.class).list();
    }

    /** Confirmed-but-absent players at start become no-shows and lose reliability (spec §4.10). */
    public void markNoShows(UUID sessionId) {
        jdbc.sql("""
                        WITH absent AS (
                            UPDATE bookings SET state = 'NO_SHOW', updated_at = now(), version = version + 1
                            WHERE session_id = :s AND state = 'CONFIRMED'
                            RETURNING player_id
                        )
                        UPDATE players SET reliability = GREATEST(0, reliability - 10)
                        WHERE id IN (SELECT player_id FROM absent)
                        """)
                .param("s", sessionId).update();
    }

    public List<BookingRow> lockActiveForSession(UUID sessionId) {
        return jdbc.sql("""
                        SELECT * FROM bookings WHERE session_id = :s AND state IN ('PENDING_PAYMENT', 'CONFIRMED', 'CHECKED_IN')
                        ORDER BY id FOR UPDATE
                        """)
                .param("s", sessionId).query(MAPPER).list();
    }

    /** Roster avatars for discovery cards: one query for a whole page of sessions. */
    public Map<UUID, List<UUID>> rosters(Collection<UUID> sessionIds) {
        Map<UUID, List<UUID>> out = new LinkedHashMap<>();
        if (sessionIds.isEmpty()) {
            return out;
        }
        jdbc.sql("""
                        SELECT session_id, player_id FROM bookings
                        WHERE session_id IN (:ids) AND state IN ('CONFIRMED', 'CHECKED_IN')
                        ORDER BY session_id, created_at
                        """)
                .param("ids", sessionIds)
                .query((rs, i) -> out.computeIfAbsent(Jdbc.uuid(rs, "session_id"), k -> new java.util.ArrayList<>())
                        .add(Jdbc.uuid(rs, "player_id")))
                .list();
        return out;
    }

    public boolean markWebhookProcessed(String eventId) {
        return jdbc.sql("INSERT INTO processed_webhooks (event_id) VALUES (:id) ON CONFLICT DO NOTHING")
                .param("id", eventId).update() == 1;
    }

    public void addCredit(UUID playerId, int amountMinor, String currency, String reason, UUID bookingId) {
        jdbc.sql("""
                        INSERT INTO credit_ledger (id, player_id, amount_minor, currency, reason, booking_id)
                        VALUES (:id, :p, :a, :c, :r, :b) ON CONFLICT (booking_id, reason) DO NOTHING
                        """)
                .param("id", UUID.randomUUID()).param("p", playerId).param("a", amountMinor).param("c", currency)
                .param("r", reason).param("b", bookingId).update();
    }

    /** Oldest <6h NO_REFUND cancellation in this session that has not yet been refunded via resale. */
    public Optional<BookingRow> findResaleCandidate(UUID sessionId, UUID excludeBookingId) {
        return jdbc.sql("""
                        SELECT * FROM bookings
                        WHERE session_id = :s AND id <> :exclude AND state = 'CANCELLED'
                          AND cancel_outcome = 'NO_REFUND' AND resale_refunded_at IS NULL
                          AND payment_intent_id IS NOT NULL
                        ORDER BY updated_at LIMIT 1 FOR UPDATE SKIP LOCKED
                        """).param("s", sessionId).param("exclude", excludeBookingId)
                .query(MAPPER).optional();
    }

    public void markResaleRefund(UUID originalBookingId, UUID resaleBookingId) {
        jdbc.sql("""
                        UPDATE bookings SET resale_refunded_at = now(), cancel_outcome = 'FULL_REFUND',
                            updated_at = now(), version = version + 1
                        WHERE id = :id
                        """).param("id", originalBookingId).update();
        jdbc.sql("UPDATE bookings SET resold_from_booking_id = :orig WHERE id = :id")
                .param("orig", originalBookingId).param("id", resaleBookingId).update();
    }

    // ---- waitlist ----

    public void joinWaitlist(UUID sessionId, UUID playerId) {
        jdbc.sql("""
                        INSERT INTO waitlist_entries (id, session_id, player_id, state)
                        VALUES (:id, :s, :p, 'WAITING') ON CONFLICT DO NOTHING
                        """)
                .param("id", UUID.randomUUID()).param("s", sessionId).param("p", playerId).update();
    }

    public Optional<UUID[]> lockNextWaiting(UUID sessionId) {
        return jdbc.sql("""
                        SELECT id, player_id FROM waitlist_entries
                        WHERE session_id = :s AND state = 'WAITING'
                        ORDER BY created_at
                        LIMIT 1
                        FOR UPDATE SKIP LOCKED
                        """)
                .param("s", sessionId)
                .query((rs, i) -> new UUID[]{Jdbc.uuid(rs, "id"), Jdbc.uuid(rs, "player_id")})
                .optional();
    }

    public void markWaitlistEntry(UUID entryId, String state) {
        jdbc.sql("UPDATE waitlist_entries SET state = :st WHERE id = :id")
                .param("st", state).param("id", entryId).update();
    }
}
