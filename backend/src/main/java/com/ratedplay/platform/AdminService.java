package com.ratedplay.platform;

import com.ratedplay.common.ApiException;
import com.ratedplay.common.Jdbc;
import com.ratedplay.config.RatedPlayProperties;
import com.ratedplay.rating.app.RatingApplicationService;
import com.ratedplay.rating.app.RatingQueryService;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Admin console backend (roadmap Phase 1): the score-dispute queue and rating rollback.
 * Rollback reverses one session's rating application exactly (per-game deltas are stored in
 * {@code rating_events}), deletes its session results so it can be re-rated after a correction,
 * and evicts cached ratings. Full-history correction still goes through rating replay into a new
 * algorithm version — this is the surgical, single-session version for dispute resolution.
 */
@Service
public class AdminService {

    private final JdbcClient jdbc;
    private final RatedPlayProperties props;
    private final RatingQueryService ratingQuery;
    private final RatingApplicationService ratingWrites;

    public AdminService(JdbcClient jdbc, RatedPlayProperties props, RatingQueryService ratingQuery,
                        RatingApplicationService ratingWrites) {
        this.jdbc = jdbc;
        this.props = props;
        this.ratingQuery = ratingQuery;
        this.ratingWrites = ratingWrites;
    }

    public record Dispute(UUID gameId, UUID sessionId, int round, String status, Integer scoreA, Integer scoreB,
                          UUID submittedBy, UUID disputedBy, Instant submittedAt, String sessionStatus) {
    }

    @Transactional(readOnly = true)
    public List<Dispute> disputeQueue() {
        return jdbc.sql("""
                        SELECT g.id, g.session_id, g.round_index, g.status, g.score_a, g.score_b,
                               g.submitted_by, g.disputed_by, g.submitted_at, s.status AS session_status
                        FROM games g JOIN sessions s ON s.id = g.session_id
                        WHERE g.status IN ('DISPUTED', 'NEEDS_HOST')
                        ORDER BY g.submitted_at NULLS LAST
                        LIMIT 200
                        """)
                .query((rs, i) -> new Dispute(Jdbc.uuid(rs, "id"), Jdbc.uuid(rs, "session_id"),
                        rs.getInt("round_index"), rs.getString("status"), Jdbc.nullableInt(rs, "score_a"),
                        Jdbc.nullableInt(rs, "score_b"), Jdbc.uuid(rs, "submitted_by"),
                        Jdbc.uuid(rs, "disputed_by"), Jdbc.instant(rs, "submitted_at"),
                        rs.getString("session_status")))
                .list();
    }

    /**
     * Resolves a disputed game with a corrected score (or voids it when scores are null).
     * If the session was already rated, its ratings are rolled back and re-applied with the
     * corrected result, so the reveal and current ratings stay consistent.
     */
    @Transactional
    public void resolveDispute(UUID gameId, Integer scoreA, Integer scoreB) {
        var row = jdbc.sql("""
                        SELECT g.session_id, s.status AS session_status, s.sport
                        FROM games g JOIN sessions s ON s.id = g.session_id WHERE g.id = :id FOR UPDATE OF g
                        """).param("id", gameId)
                .query((rs, i) -> new Object[]{Jdbc.uuid(rs, "session_id"), rs.getString("session_status"),
                        rs.getString("sport")})
                .optional().orElseThrow(() -> ApiException.notFound("Game", gameId));
        UUID sessionId = (UUID) row[0];
        boolean completed = "COMPLETED".equals(row[1]);
        if (completed) {
            rollbackSessionRatings(sessionId, (String) row[2]);
        }
        if (scoreA == null || scoreB == null) {
            jdbc.sql("UPDATE games SET status = 'VOID', version = version + 1 WHERE id = :id")
                    .param("id", gameId).update();
        } else {
            if (scoreA.equals(scoreB) || scoreA < 0 || scoreB < 0 || scoreA > 30 || scoreB > 30) {
                throw ApiException.unprocessable("INVALID_SCORE", "Scores must differ and be between 0 and 30");
            }
            jdbc.sql("""
                            UPDATE games SET score_a = :a, score_b = :b, status = 'CONFIRMED', version = version + 1
                            WHERE id = :id
                            """).param("a", scoreA).param("b", scoreB).param("id", gameId).update();
        }
        if (completed) {
            ratingWrites.applySession(sessionId);
        }
    }

    /** Reverses exactly one session's rating application. Returns how many players were rolled back. */
    @Transactional
    public int rollbackSessionRatings(UUID sessionId, String sport) {
        String version = props.rating().algorithmVersion();
        var deltas = jdbc.sql("""
                        SELECT player_id, sum(delta) AS total, count(*) AS games FROM rating_events
                        WHERE session_id = :s AND algorithm_version = :v GROUP BY player_id
                        """).param("s", sessionId).param("v", version)
                .query((rs, i) -> new Object[]{Jdbc.uuid(rs, "player_id"), rs.getDouble("total"), rs.getInt("games")})
                .list();
        for (Object[] d : deltas) {
            jdbc.sql("""
                            UPDATE player_ratings
                            SET rating = rating - :delta, games_played = GREATEST(0, games_played - :games),
                                version = version + 1, updated_at = now()
                            WHERE player_id = :p AND sport = :sport AND algorithm_version = :v
                            """).param("delta", d[1]).param("games", d[2]).param("p", d[0])
                    .param("sport", sport).param("v", version).update();
        }
        jdbc.sql("DELETE FROM rating_events WHERE session_id = :s AND algorithm_version = :v")
                .param("s", sessionId).param("v", version).update();
        jdbc.sql("DELETE FROM session_rating_results WHERE session_id = :s AND algorithm_version = :v")
                .param("s", sessionId).param("v", version).update();
        ratingQuery.evict(deltas.stream().map(d -> (UUID) d[0]).toList(), sport);
        return deltas.size();
    }

    public record Overview(long players, long sessionsOpen, long sessionsCompleted, long disputesOpen,
                           long notificationsPending) {
    }

    @Transactional(readOnly = true)
    public Overview overview() {
        return jdbc.sql("""
                        SELECT (SELECT count(*) FROM players) AS players,
                               (SELECT count(*) FROM sessions WHERE status IN ('OPEN','FULL')) AS open_sessions,
                               (SELECT count(*) FROM sessions WHERE status = 'COMPLETED') AS completed,
                               (SELECT count(*) FROM games WHERE status IN ('DISPUTED','NEEDS_HOST')) AS disputes,
                               (SELECT count(*) FROM notifications WHERE state = 'PENDING') AS pending
                        """)
                .query((rs, i) -> new Overview(rs.getLong("players"), rs.getLong("open_sessions"),
                        rs.getLong("completed"), rs.getLong("disputes"), rs.getLong("pending")))
                .single();
    }
}
