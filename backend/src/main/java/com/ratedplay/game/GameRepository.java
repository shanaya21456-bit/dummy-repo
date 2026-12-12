package com.ratedplay.game;

import com.ratedplay.common.Jdbc;
import com.ratedplay.rating.engine.GameResult;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Repository
public class GameRepository {

    private static final RowMapper<GameRow> MAPPER = (rs, i) -> new GameRow(
            Jdbc.uuid(rs, "id"), Jdbc.uuid(rs, "session_id"), rs.getInt("round_index"),
            Jdbc.uuid(rs, "team_a_p1"), Jdbc.uuid(rs, "team_a_p2"), Jdbc.uuid(rs, "team_b_p1"), Jdbc.uuid(rs, "team_b_p2"),
            Jdbc.nullableInt(rs, "score_a"), Jdbc.nullableInt(rs, "score_b"), GameStatus.valueOf(rs.getString("status")),
            Jdbc.uuid(rs, "submission_id"), Jdbc.uuid(rs, "submitted_by"), Jdbc.instant(rs, "submitted_at"),
            Jdbc.uuid(rs, "confirmed_by"), rs.getLong("version"));

    private final JdbcClient jdbc;
    private final NamedParameterJdbcTemplate named;

    public GameRepository(JdbcClient jdbc, NamedParameterJdbcTemplate named) {
        this.jdbc = jdbc;
        this.named = named;
    }

    public void insertAll(List<GameRow> games) {
        SqlParameterSource[] batch = games.stream()
                .map(g -> new MapSqlParameterSource()
                        .addValue("id", g.id()).addValue("s", g.sessionId()).addValue("r", g.roundIndex())
                        .addValue("a1", g.a1()).addValue("a2", g.a2()).addValue("b1", g.b1()).addValue("b2", g.b2())
                        .addValue("status", g.status().name()))
                .toArray(SqlParameterSource[]::new);
        named.batchUpdate("""
                INSERT INTO games (id, session_id, round_index, team_a_p1, team_a_p2, team_b_p1, team_b_p2, status)
                VALUES (:id, :s, :r, :a1, :a2, :b1, :b2, :status)
                """, batch);
    }

    public Optional<GameRow> lock(UUID id) {
        return jdbc.sql("SELECT * FROM games WHERE id = :id FOR UPDATE").param("id", id).query(MAPPER).optional();
    }

    public Optional<UUID> bySessionIdOf(UUID gameId) {
        return jdbc.sql("SELECT session_id FROM games WHERE id = :id").param("id", gameId).query(UUID.class).optional();
    }

    public List<GameRow> bySession(UUID sessionId) {
        return jdbc.sql("SELECT * FROM games WHERE session_id = :s ORDER BY round_index")
                .param("s", sessionId).query(MAPPER).list();
    }

    public void markSubmitted(UUID gameId, int scoreA, int scoreB, UUID by, UUID submissionId, Instant at) {
        jdbc.sql("""
                        UPDATE games SET score_a = :a, score_b = :b, status = 'SUBMITTED', submitted_by = :by,
                            submission_id = :sub, submitted_at = :at, version = version + 1
                        WHERE id = :id
                        """)
                .param("a", scoreA).param("b", scoreB).param("by", by).param("sub", submissionId)
                .param("at", Jdbc.ts(at)).param("id", gameId)
                .update();
    }

    /** Opponent confirms the submitted score as-is. */
    public void markConfirmed(UUID gameId, UUID by, Instant at) {
        jdbc.sql("""
                        UPDATE games SET status = 'CONFIRMED', confirmed_by = :by, confirmed_at = :at, version = version + 1
                        WHERE id = :id
                        """)
                .param("by", by).param("at", Jdbc.ts(at)).param("id", gameId)
                .update();
    }

    /** Host sets the final score. */
    public void markResolved(UUID gameId, int scoreA, int scoreB, UUID by, Instant at) {
        jdbc.sql("""
                        UPDATE games SET score_a = :a, score_b = :b, status = 'CONFIRMED', confirmed_by = :by,
                            confirmed_at = :at, version = version + 1
                        WHERE id = :id
                        """)
                .param("a", scoreA).param("b", scoreB).param("by", by).param("at", Jdbc.ts(at)).param("id", gameId)
                .update();
    }

    public void markDisputed(UUID gameId, UUID by, Instant at) {
        jdbc.sql("""
                        UPDATE games SET status = 'DISPUTED', disputed_by = :by, disputed_at = :at,
                            version = version + 1
                        WHERE id = :id
                        """).param("by", by).param("at", Jdbc.ts(at)).param("id", gameId).update();
    }

    public void markStatus(UUID gameId, GameStatus status) {
        jdbc.sql("UPDATE games SET status = :st, version = version + 1 WHERE id = :id")
                .param("st", status.name()).param("id", gameId).update();
    }

    public int deleteUnplayed(UUID sessionId) {
        return jdbc.sql("DELETE FROM games WHERE session_id = :s AND status <> 'CONFIRMED'")
                .param("s", sessionId).update();
    }

    public int voidUnplayed(UUID sessionId) {
        return jdbc.sql("""
                        UPDATE games SET status = 'VOID', version = version + 1
                        WHERE session_id = :s AND status <> 'CONFIRMED'
                        """)
                .param("s", sessionId).update();
    }

    /** Unconfirmed results older than the timeout go to the host (spec §4.4). Batched for multi-pod safety. */
    public int escalateStale(Instant cutoff, int limit) {
        return jdbc.sql("""
                        UPDATE games SET status = 'NEEDS_HOST', version = version + 1
                        WHERE id IN (SELECT id FROM games WHERE status = 'SUBMITTED' AND submitted_at < :cutoff
                                     LIMIT :limit FOR UPDATE SKIP LOCKED)
                        """)
                .param("cutoff", Jdbc.ts(cutoff)).param("limit", limit).update();
    }

    public List<GameResult> confirmedResults(UUID sessionId) {
        return confirmedResultsFor(List.of(sessionId)).getOrDefault(sessionId, List.of());
    }

    public Map<UUID, List<GameResult>> confirmedResultsFor(Collection<UUID> sessionIds) {
        Map<UUID, List<GameResult>> out = new LinkedHashMap<>();
        if (sessionIds.isEmpty()) {
            return out;
        }
        jdbc.sql("""
                        SELECT * FROM games WHERE session_id IN (:ids) AND status = 'CONFIRMED'
                        ORDER BY session_id, round_index
                        """)
                .param("ids", sessionIds)
                .query(MAPPER).list()
                .forEach(g -> out.computeIfAbsent(g.sessionId(), k -> new java.util.ArrayList<>())
                        .add(new GameResult(g.id(), g.teamA(), g.teamB(), g.scoreA(), g.scoreB())));
        return out;
    }
}
