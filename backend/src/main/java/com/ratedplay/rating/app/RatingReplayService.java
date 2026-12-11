package com.ratedplay.rating.app;

import com.ratedplay.common.ApiException;
import com.ratedplay.common.Jdbc;
import com.ratedplay.config.RatedPlayProperties;
import com.ratedplay.game.GameRepository;
import com.ratedplay.rating.engine.GameResult;
import com.ratedplay.rating.engine.PlayerSessionOutcome;
import com.ratedplay.rating.engine.RatingParameters;
import com.ratedplay.rating.engine.RatingState;
import com.ratedplay.rating.engine.SessionRatingCalculator;
import com.ratedplay.session.SessionRepository;
import com.ratedplay.session.SessionRow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Rebuilds every rating from seeds + confirmed games + calibrations into a <b>new algorithm version</b>
 * (spec §7: "the single most important engineering decision"). The live version is never mutated; once the
 * replay finishes and its Brier score is checked, flip {@code ratedplay.rating.algorithm-version}.
 *
 * <p>Streams sessions with keyset pagination and keeps one small state object per player in memory
 * (~200 bytes; 5M players is ~1 GB, run it on a dedicated worker). Writes are batched per page.
 */
@Service
public class RatingReplayService {

    private static final Logger log = LoggerFactory.getLogger(RatingReplayService.class);
    private static final int PAGE = 500;
    private static final Duration PEAK_WINDOW = Duration.ofDays(90);

    private final SessionRepository sessions;
    private final GameRepository games;
    private final RatingRepository ratings;
    private final SessionRatingCalculator calculator;
    private final RatingParameters params;
    private final RatedPlayProperties props;
    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(Thread.ofVirtual().factory());
    private final AtomicBoolean running = new AtomicBoolean(false);

    public RatingReplayService(SessionRepository sessions, GameRepository games, RatingRepository ratings,
                               SessionRatingCalculator calculator, RatingParameters params,
                               RatedPlayProperties props, JdbcClient jdbc, TransactionTemplate tx) {
        this.sessions = sessions;
        this.games = games;
        this.ratings = ratings;
        this.calculator = calculator;
        this.params = params;
        this.props = props;
        this.jdbc = jdbc;
        this.tx = tx;
    }

    /** Starts a replay in the background. One at a time per pod; run it from a single admin/worker pod. */
    public void start(String sport, String targetVersion) {
        if (targetVersion.equals(props.rating().algorithmVersion())) {
            throw ApiException.conflict("LIVE_VERSION", "Refusing to overwrite the live algorithm version");
        }
        if (!running.compareAndSet(false, true)) {
            throw ApiException.conflict("REPLAY_RUNNING", "A replay is already running");
        }
        executor.submit(() -> {
            try {
                replay(sport, targetVersion);
            } catch (Exception e) {
                log.error("Replay to {} failed", targetVersion, e);
            } finally {
                running.set(false);
            }
        });
    }

    void replay(String sport, String version) {
        long started = System.currentTimeMillis();
        tx.executeWithoutResult(s -> ratings.deleteVersion(sport, version));

        Map<UUID, Working> state = loadSeeds(sport);
        Deque<Adjustment> adjustments = new ArrayDeque<>(loadAdjustments(sport));
        RatingProgression progression = new RatingProgression(props.rating().promotionStreakSessions(),
                Duration.ofDays(props.rating().promotionFloorDays()));

        Instant cursorAt = Instant.EPOCH;
        UUID cursorId = new UUID(0, 0);
        long sessionCount = 0;
        while (true) {
            List<SessionRow> page = sessions.completedPage(sport, cursorAt, cursorId, PAGE);
            if (page.isEmpty()) {
                break;
            }
            Map<UUID, List<GameResult>> results = games.confirmedResultsFor(page.stream().map(SessionRow::id).toList());
            List<Runnable> writes = new ArrayList<>();

            for (SessionRow session : page) {
                Instant at = session.completedAt();
                while (!adjustments.isEmpty() && !adjustments.peek().at().isAfter(at)) {
                    Adjustment adj = adjustments.poll();
                    Working w = state.get(adj.playerId());
                    if (w != null) {
                        w.rating = new StoredRating(w.rating.playerId(), w.rating.rating() + adj.delta(),
                                w.rating.deviation(), w.rating.volatility(), w.rating.gamesPlayed(), w.rating.peak90d(),
                                w.rating.promotionFloor(), w.rating.promotionFloorUntil(), w.rating.ceilingStreak(),
                                w.rating.lastPlayedAt());
                    }
                }
                List<GameResult> sessionGames = results.getOrDefault(session.id(), List.of());
                if (sessionGames.isEmpty()) {
                    continue;
                }
                Map<UUID, RatingState> pre = new HashMap<>();
                for (GameResult g : sessionGames) {
                    for (UUID id : concat(g.teamA(), g.teamB())) {
                        pre.computeIfAbsent(id, k -> state.computeIfAbsent(k, this::defaultSeed).rating.toState());
                    }
                }
                Map<UUID, PlayerSessionOutcome> outcomes = calculator.rate(pre, sessionGames, at);
                for (PlayerSessionOutcome o : outcomes.values()) {
                    Working w = state.get(o.playerId());
                    w.pruneBefore(at.minus(PEAK_WINDOW));
                    w.rating = progression.next(w.rating, o.after(), w.peak(), at).rating();
                    w.history.addLast(new double[]{at.toEpochMilli(), o.after().rating()});
                }
                List<PlayerSessionOutcome> snapshot = List.copyOf(outcomes.values());
                writes.add(() -> ratings.insertSessionOutcomes(session.id(), sport, version, snapshot, at));
                sessionCount++;
            }
            tx.executeWithoutResult(s -> writes.forEach(Runnable::run));

            SessionRow last = page.get(page.size() - 1);
            cursorAt = last.completedAt();
            cursorId = last.id();
            log.info("Replay {}: {} sessions processed", version, sessionCount);
        }

        List<StoredRating> finals = state.values().stream().map(w -> w.rating).toList();
        for (int i = 0; i < finals.size(); i += 1000) {
            List<StoredRating> chunk = finals.subList(i, Math.min(i + 1000, finals.size()));
            tx.executeWithoutResult(s -> ratings.upsertAll(chunk, sport, version));
        }
        log.info("Replay {} complete: {} sessions, {} players in {} ms", version, sessionCount, finals.size(),
                System.currentTimeMillis() - started);
    }

    private Map<UUID, Working> loadSeeds(String sport) {
        Map<UUID, Working> out = new HashMap<>();
        jdbc.sql("SELECT player_id, rating, deviation FROM player_rating_seeds WHERE sport = :sport")
                .param("sport", sport)
                .query((rs, i) -> {
                    UUID id = Jdbc.uuid(rs, "player_id");
                    out.put(id, new Working(seedRow(id, rs.getDouble("rating"), rs.getDouble("deviation"))));
                    return null;
                })
                .list();
        return out;
    }

    private List<Adjustment> loadAdjustments(String sport) {
        return jdbc.sql("SELECT player_id, delta, created_at FROM rating_adjustments WHERE sport = :sport ORDER BY created_at")
                .param("sport", sport)
                .query((rs, i) -> new Adjustment(Jdbc.uuid(rs, "player_id"), rs.getDouble("delta"),
                        Jdbc.instant(rs, "created_at")))
                .list();
    }

    private Working defaultSeed(UUID id) {
        log.warn("Player {} has games but no seed; using default 1500/350", id);
        return new Working(seedRow(id, 1500, params.maxDeviation()));
    }

    private StoredRating seedRow(UUID id, double rating, double rd) {
        return new StoredRating(id, rating, rd, params.defaultVolatility(), 0, rating,
                com.ratedplay.rating.engine.Band.of(rating).floorValue(), null, 0, null);
    }

    private static List<UUID> concat(List<UUID> a, List<UUID> b) {
        List<UUID> out = new ArrayList<>(a);
        out.addAll(b);
        return out;
    }

    private record Adjustment(UUID playerId, double delta, Instant at) {
    }

    private static final class Working {
        StoredRating rating;
        final Deque<double[]> history = new ArrayDeque<>(); // [epochMillis, ratingAfter]

        Working(StoredRating rating) {
            this.rating = rating;
        }

        void pruneBefore(Instant cutoff) {
            while (!history.isEmpty() && history.peekFirst()[0] < cutoff.toEpochMilli()) {
                history.pollFirst();
            }
        }

        Double peak() {
            return history.stream().mapToDouble(h -> h[1]).boxed().max(Double::compare).orElse(null);
        }
    }
}
