package com.ratedplay.session;

import com.ratedplay.common.Jdbc;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class SessionRepository {

    static final RowMapper<SessionRow> MAPPER = (rs, i) -> new SessionRow(
            Jdbc.uuid(rs, "id"), rs.getString("sport"), Jdbc.uuid(rs, "venue_id"), rs.getString("court_label"),
            Jdbc.uuid(rs, "host_id"), rs.getString("city"), Jdbc.instant(rs, "starts_at"), Jdbc.instant(rs, "ends_at"),
            rs.getDouble("band_min"), rs.getDouble("band_max"), SessionMode.valueOf(rs.getString("mode")),
            rs.getInt("capacity"), rs.getInt("total_rounds"), rs.getInt("price_minor"), rs.getString("currency"),
            rs.getInt("booked_count"), SessionStatus.valueOf(rs.getString("status")), rs.getLong("version"),
            Jdbc.instant(rs, "completed_at"), Jdbc.uuid(rs, "club_id"));

    private final JdbcClient jdbc;

    public SessionRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(SessionRow s) {
        jdbc.sql("""
                        INSERT INTO sessions (id, sport, venue_id, court_label, host_id, city, starts_at, ends_at,
                            band_min, band_max, mode, capacity, total_rounds, price_minor, currency, status, club_id)
                        VALUES (:id, :sport, :venue, :court, :host, :city, :starts, :ends,
                            :bandMin, :bandMax, :mode, :capacity, :rounds, :price, :currency, :status, :club)
                        """)
                .param("id", s.id()).param("sport", s.sport()).param("venue", s.venueId())
                .param("court", s.courtLabel()).param("host", s.hostId()).param("city", s.city())
                .param("starts", Jdbc.ts(s.startsAt())).param("ends", Jdbc.ts(s.endsAt()))
                .param("bandMin", s.bandMin()).param("bandMax", s.bandMax()).param("mode", s.mode().name())
                .param("capacity", s.capacity()).param("rounds", s.totalRounds()).param("price", s.priceMinor())
                .param("currency", s.currency()).param("status", s.status().name()).param("club", s.clubId(), java.sql.Types.OTHER)
                .update();
    }

    public Optional<SessionRow> find(UUID id) {
        return jdbc.sql("SELECT * FROM sessions WHERE id = :id").param("id", id).query(MAPPER).optional();
    }

    public Optional<SessionRow> lock(UUID id) {
        return jdbc.sql("SELECT * FROM sessions WHERE id = :id FOR UPDATE").param("id", id).query(MAPPER).optional();
    }

    /**
     * Atomic, lock-free seat claim: a single conditional UPDATE, so thousands of concurrent bookings for a hot
     * session serialise on the row inside Postgres without app-level locks and can never oversell.
     */
    public boolean claimSeat(UUID sessionId) {
        return jdbc.sql("""
                        UPDATE sessions
                        SET booked_count = booked_count + 1,
                            status = CASE WHEN booked_count + 1 >= capacity THEN 'FULL' ELSE status END,
                            version = version + 1
                        WHERE id = :id AND status = 'OPEN' AND booked_count < capacity AND starts_at > now()
                        """)
                .param("id", sessionId).update() == 1;
    }

    public void releaseSeat(UUID sessionId) {
        jdbc.sql("""
                        UPDATE sessions
                        SET booked_count = booked_count - 1,
                            status = CASE WHEN status = 'FULL' THEN 'OPEN' ELSE status END,
                            version = version + 1
                        WHERE id = :id AND booked_count > 0 AND status IN ('OPEN', 'FULL')
                        """)
                .param("id", sessionId).update();
    }

    public boolean transition(UUID sessionId, List<SessionStatus> from, SessionStatus to) {
        return jdbc.sql("""
                        UPDATE sessions SET status = :to, version = version + 1,
                            completed_at = CASE WHEN :to = 'COMPLETED' THEN now() ELSE completed_at END
                        WHERE id = :id AND status IN (:from)
                        """)
                .param("to", to.name()).param("id", sessionId)
                .param("from", from.stream().map(Enum::name).toList())
                .update() == 1;
    }

    public void insertSeats(UUID sessionId, List<UUID> playersBySeat) {
        for (int i = 0; i < playersBySeat.size(); i++) {
            jdbc.sql("INSERT INTO session_seats (session_id, seat, player_id) VALUES (:s, :seat, :p)")
                    .param("s", sessionId).param("seat", i + 1).param("p", playersBySeat.get(i))
                    .update();
        }
    }

    /** Active seat holders ordered by seat (seat 1 first). */
    public List<UUID> activeSeats(UUID sessionId) {
        return jdbc.sql("SELECT player_id FROM session_seats WHERE session_id = :s AND active ORDER BY seat")
                .param("s", sessionId).query(UUID.class).list();
    }

    public void deactivateSeat(UUID sessionId, UUID playerId) {
        jdbc.sql("UPDATE session_seats SET active = false WHERE session_id = :s AND player_id = :p")
                .param("s", sessionId).param("p", playerId).update();
    }

    public void addSeat(UUID sessionId, UUID playerId) {
        jdbc.sql("""
                        INSERT INTO session_seats (session_id, seat, player_id)
                        VALUES (:s, (SELECT COALESCE(max(seat), 0) + 1 FROM session_seats WHERE session_id = :s), :p)
                        ON CONFLICT (session_id, player_id) DO UPDATE SET active = true
                        """).param("s", sessionId).param("p", playerId).update();
    }

    public List<SessionRow> openInCity(String city, String sport, Instant from, Instant to, int limit) {
        return jdbc.sql("""
                        SELECT * FROM sessions
                        WHERE city = :city AND sport = :sport AND status IN ('OPEN', 'FULL')
                          AND starts_at >= :from AND starts_at < :to
                        ORDER BY starts_at
                        LIMIT :limit
                        """)
                .param("city", city).param("sport", sport).param("from", Jdbc.ts(from)).param("to", Jdbc.ts(to))
                .param("limit", limit)
                .query(MAPPER).list();
    }

    /** Keyset pagination over completed sessions in completion order: the replay's source of truth. */
    public List<SessionRow> completedPage(String sport, Instant afterCompletedAt, UUID afterId, int limit) {
        return jdbc.sql("""
                        SELECT * FROM sessions
                        WHERE sport = :sport AND status = 'COMPLETED'
                          AND (completed_at, id) > (:afterAt, :afterId)
                        ORDER BY completed_at, id
                        LIMIT :limit
                        """)
                .param("sport", sport).param("afterAt", Jdbc.ts(afterCompletedAt)).param("afterId", afterId)
                .param("limit", limit)
                .query(MAPPER).list();
    }
}
