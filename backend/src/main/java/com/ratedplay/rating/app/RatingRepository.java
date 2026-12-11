package com.ratedplay.rating.app;

import com.ratedplay.common.Jdbc;
import com.ratedplay.rating.engine.Band;
import com.ratedplay.rating.engine.GameContribution;
import com.ratedplay.rating.engine.PlayerSessionOutcome;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Repository
public class RatingRepository {

    private static final RowMapper<StoredRating> MAPPER = (rs, i) -> new StoredRating(
            Jdbc.uuid(rs, "player_id"), rs.getDouble("rating"), rs.getDouble("deviation"), rs.getDouble("volatility"),
            rs.getInt("games_played"), rs.getDouble("peak_90d"), Jdbc.nullableDouble(rs, "promotion_floor"),
            Jdbc.instant(rs, "promotion_floor_until"), rs.getInt("ceiling_streak"), Jdbc.instant(rs, "last_played_at"));

    private final JdbcClient jdbc;
    private final NamedParameterJdbcTemplate named;

    public RatingRepository(JdbcClient jdbc, NamedParameterJdbcTemplate named) {
        this.jdbc = jdbc;
        this.named = named;
    }

    public Optional<StoredRating> find(UUID playerId, String sport, String version) {
        return jdbc.sql("""
                        SELECT * FROM player_ratings
                        WHERE player_id = :id AND sport = :sport AND algorithm_version = :v
                        """)
                .param("id", playerId).param("sport", sport).param("v", version)
                .query(MAPPER).optional();
    }

    public Map<UUID, StoredRating> findAll(Collection<UUID> playerIds, String sport, String version) {
        return toMap(jdbc.sql("""
                        SELECT * FROM player_ratings
                        WHERE player_id IN (:ids) AND sport = :sport AND algorithm_version = :v
                        """)
                .param("ids", playerIds).param("sport", sport).param("v", version)
                .query(MAPPER).list());
    }

    /** Locks rows in primary-key order so concurrent session completions cannot deadlock. */
    public Map<UUID, StoredRating> lockAll(Collection<UUID> playerIds, String sport, String version) {
        return toMap(jdbc.sql("""
                        SELECT * FROM player_ratings
                        WHERE player_id IN (:ids) AND sport = :sport AND algorithm_version = :v
                        ORDER BY player_id
                        FOR UPDATE
                        """)
                .param("ids", playerIds).param("sport", sport).param("v", version)
                .query(MAPPER).list());
    }

    public boolean insertIfAbsent(UUID playerId, String sport, String version, double rating, double deviation,
                                  double volatility) {
        return jdbc.sql("""
                        INSERT INTO player_ratings (player_id, sport, algorithm_version, rating, deviation, volatility,
                            peak_90d, promotion_floor)
                        VALUES (:id, :sport, :v, :r, :rd, :vol, :r, :bandFloor)
                        ON CONFLICT DO NOTHING
                        """)
                .param("id", playerId).param("sport", sport).param("v", version)
                .param("r", rating).param("rd", deviation).param("vol", volatility)
                .param("bandFloor", Band.of(rating).floorValue())
                .update() == 1;
    }

    private static final String UPSERT_SQL = """
            INSERT INTO player_ratings (player_id, sport, algorithm_version, rating, deviation, volatility,
                games_played, peak_90d, promotion_floor, promotion_floor_until, ceiling_streak, last_played_at)
            VALUES (:id, :sport, :v, :r, :rd, :vol, :games, :peak, :floor, :floorUntil, :streak, :last)
            ON CONFLICT (player_id, sport, algorithm_version) DO UPDATE SET
                rating = EXCLUDED.rating, deviation = EXCLUDED.deviation, volatility = EXCLUDED.volatility,
                games_played = EXCLUDED.games_played, peak_90d = EXCLUDED.peak_90d,
                promotion_floor = EXCLUDED.promotion_floor,
                promotion_floor_until = EXCLUDED.promotion_floor_until,
                ceiling_streak = EXCLUDED.ceiling_streak, last_played_at = EXCLUDED.last_played_at,
                version = player_ratings.version + 1, updated_at = now()
            """;

    public void upsertAll(Collection<StoredRating> ratings, String sport, String version) {
        if (ratings.isEmpty()) {
            return;
        }
        SqlParameterSource[] batch = ratings.stream()
                .map(r -> new MapSqlParameterSource()
                        .addValue("id", r.playerId()).addValue("sport", sport).addValue("v", version)
                        .addValue("r", r.rating()).addValue("rd", r.deviation()).addValue("vol", r.volatility())
                        .addValue("games", r.gamesPlayed()).addValue("peak", r.peak90d())
                        .addValue("floor", r.promotionFloor(), Types.DOUBLE)
                        .addValue("floorUntil", Jdbc.ts(r.promotionFloorUntil()), Types.TIMESTAMP_WITH_TIMEZONE)
                        .addValue("streak", r.ceilingStreak())
                        .addValue("last", Jdbc.ts(r.lastPlayedAt()), Types.TIMESTAMP_WITH_TIMEZONE))
                .toArray(SqlParameterSource[]::new);
        named.batchUpdate(UPSERT_SQL, batch);
    }

    public void applyAdjustment(UUID playerId, String sport, String version, double delta) {
        jdbc.sql("""
                        UPDATE player_ratings SET rating = rating + :d, peak_90d = GREATEST(peak_90d, rating + :d),
                            version = version + 1, updated_at = now()
                        WHERE player_id = :p AND sport = :sport AND algorithm_version = :v
                        """)
                .param("d", delta).param("p", playerId).param("sport", sport).param("v", version)
                .update();
    }

    public boolean sessionAlreadyRated(UUID sessionId, String version) {
        return jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM session_rating_results WHERE session_id = :s AND algorithm_version = :v)
                        """)
                .param("s", sessionId).param("v", version)
                .query(Boolean.class).single();
    }

    /** Highest post-session rating per player since {@code since}. */
    public Map<UUID, Double> peakSince(Collection<UUID> playerIds, String sport, String version, Instant since) {
        Map<UUID, Double> out = new LinkedHashMap<>();
        jdbc.sql("""
                        SELECT player_id, MAX(rating_after) AS peak FROM session_rating_results
                        WHERE player_id IN (:ids) AND sport = :sport AND algorithm_version = :v AND created_at >= :since
                        GROUP BY player_id
                        """)
                .param("ids", playerIds).param("sport", sport).param("v", version).param("since", Jdbc.ts(since))
                .query((rs, i) -> out.put(Jdbc.uuid(rs, "player_id"), rs.getDouble("peak")))
                .list();
        return out;
    }

    /** Batched: a 6-player session writes 6 result rows and 36 event rows in two round trips. */
    public void insertSessionOutcomes(UUID sessionId, String sport, String version,
                                      Collection<PlayerSessionOutcome> outcomes, Instant at) {
        List<SqlParameterSource> results = new ArrayList<>();
        List<SqlParameterSource> events = new ArrayList<>();
        for (PlayerSessionOutcome o : outcomes) {
            results.add(new MapSqlParameterSource()
                    .addValue("s", sessionId).addValue("p", o.playerId()).addValue("sport", sport)
                    .addValue("v", version).addValue("before", o.before().rating())
                    .addValue("after", o.after().rating()).addValue("rd", o.after().deviation())
                    .addValue("capped", o.capped()).addValue("at", Jdbc.ts(at)));
            for (GameContribution g : o.games()) {
                events.add(new MapSqlParameterSource()
                        .addValue("id", UUID.randomUUID()).addValue("p", o.playerId()).addValue("sport", sport)
                        .addValue("v", version).addValue("s", sessionId).addValue("g", g.gameId())
                        .addValue("e", g.expected()).addValue("es", g.expectedShadow()).addValue("a", g.actual())
                        .addValue("d", g.delta()).addValue("at", Jdbc.ts(at)));
            }
        }
        named.batchUpdate("""
                INSERT INTO session_rating_results (session_id, player_id, sport, algorithm_version,
                    rating_before, rating_after, deviation_after, capped, created_at)
                VALUES (:s, :p, :sport, :v, :before, :after, :rd, :capped, :at)
                """, results.toArray(SqlParameterSource[]::new));
        named.batchUpdate("""
                INSERT INTO rating_events (id, player_id, sport, algorithm_version, session_id, game_id,
                    expected, expected_shadow, actual, delta, created_at)
                VALUES (:id, :p, :sport, :v, :s, :g, :e, :es, :a, :d, :at)
                """, events.toArray(SqlParameterSource[]::new));
    }

    /** Clears a non-live algorithm version before a replay rebuilds it. */
    public void deleteVersion(String sport, String version) {
        for (String table : List.of("rating_events", "session_rating_results", "player_ratings")) {
            jdbc.sql("DELETE FROM " + table + " WHERE sport = :sport AND algorithm_version = :v")
                    .param("sport", sport).param("v", version).update();
        }
    }

    public List<RatingHistoryPoint> history(UUID playerId, String sport, String version, int limit) {
        return jdbc.sql("""
                        SELECT session_id, rating_before, rating_after, created_at FROM session_rating_results
                        WHERE player_id = :p AND sport = :sport AND algorithm_version = :v
                        ORDER BY created_at DESC
                        LIMIT :limit
                        """)
                .param("p", playerId).param("sport", sport).param("v", version).param("limit", limit)
                .query((rs, i) -> new RatingHistoryPoint(Jdbc.uuid(rs, "session_id"), rs.getDouble("rating_before"),
                        rs.getDouble("rating_after"), Jdbc.instant(rs, "created_at")))
                .list();
    }

    public Optional<RatingReveal> reveal(UUID sessionId, UUID playerId, String version) {
        Optional<RatingReveal> header = jdbc.sql("""
                        SELECT rating_before, rating_after, capped FROM session_rating_results
                        WHERE session_id = :s AND player_id = :p AND algorithm_version = :v
                        """)
                .param("s", sessionId).param("p", playerId).param("v", version)
                .query((rs, i) -> new RatingReveal(sessionId, rs.getDouble("rating_before"), rs.getDouble("rating_after"),
                        rs.getBoolean("capped"), List.of()))
                .optional();
        return header.map(h -> new RatingReveal(sessionId, h.ratingBefore(), h.ratingAfter(), h.capped(),
                jdbc.sql("""
                                SELECT e.game_id, g.round_index, e.expected, e.actual, e.delta
                                FROM rating_events e JOIN games g ON g.id = e.game_id
                                WHERE e.session_id = :s AND e.player_id = :p AND e.algorithm_version = :v
                                ORDER BY g.round_index
                                """)
                        .param("s", sessionId).param("p", playerId).param("v", version)
                        .query((rs, i) -> new RatingReveal.Game(Jdbc.uuid(rs, "game_id"), rs.getInt("round_index"),
                                rs.getDouble("expected"), rs.getDouble("actual"), rs.getDouble("delta")))
                        .list()));
    }

    private static Map<UUID, StoredRating> toMap(List<StoredRating> rows) {
        Map<UUID, StoredRating> map = new LinkedHashMap<>();
        rows.forEach(r -> map.put(r.playerId(), r));
        return map;
    }

    public record RatingHistoryPoint(UUID sessionId, double before, double after, Instant at) {
    }

    public record RatingReveal(UUID sessionId, double ratingBefore, double ratingAfter, boolean capped, List<Game> games) {
        public record Game(UUID gameId, int round, double expected, double actual, double delta) {
        }
    }
}
