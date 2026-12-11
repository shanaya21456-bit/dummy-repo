package com.ratedplay.rating.app;

import com.ratedplay.common.AfterCommit;
import com.ratedplay.common.ApiException;
import com.ratedplay.config.RatedPlayProperties;
import com.ratedplay.game.GameRepository;
import com.ratedplay.outbox.Events;
import com.ratedplay.outbox.OutboxWriter;
import com.ratedplay.outbox.Topics;
import com.ratedplay.player.PlayerRepository;
import com.ratedplay.rating.engine.GameResult;
import com.ratedplay.rating.engine.PlayerSessionOutcome;
import com.ratedplay.rating.engine.RatingState;
import com.ratedplay.rating.engine.SessionRatingCalculator;
import com.ratedplay.session.SessionRepository;
import com.ratedplay.session.SessionRow;
import com.ratedplay.session.SessionStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Writes rating changes. Invoked asynchronously from the SessionCompleted event, so the session-runner
 * request path never waits on rating maths. Idempotent per (session, algorithm version).
 */
@Service
public class RatingApplicationService {

    private static final Logger log = LoggerFactory.getLogger(RatingApplicationService.class);
    private static final Duration PEAK_WINDOW = Duration.ofDays(90);
    private static final double MAX_CALIBRATION = 100;

    private final RatingRepository ratings;
    private final SessionRepository sessions;
    private final GameRepository games;
    private final PlayerRepository players;
    private final SessionRatingCalculator calculator;
    private final RatingQueryService query;
    private final OutboxWriter outbox;
    private final RatedPlayProperties props;
    private final JdbcClient jdbc;
    private final Clock clock;
    private final RatingProgression progression;

    public RatingApplicationService(RatingRepository ratings, SessionRepository sessions, GameRepository games,
                                    PlayerRepository players, SessionRatingCalculator calculator,
                                    RatingQueryService query, OutboxWriter outbox, RatedPlayProperties props,
                                    JdbcClient jdbc, Clock clock) {
        this.ratings = ratings;
        this.sessions = sessions;
        this.games = games;
        this.players = players;
        this.calculator = calculator;
        this.query = query;
        this.outbox = outbox;
        this.props = props;
        this.jdbc = jdbc;
        this.clock = clock;
        this.progression = new RatingProgression(props.rating().promotionStreakSessions(),
                Duration.ofDays(props.rating().promotionFloorDays()));
    }

    @Transactional
    public void applySession(UUID sessionId) {
        String version = props.rating().algorithmVersion();
        // Session row lock serialises duplicate deliveries of the same event.
        SessionRow session = sessions.lock(sessionId).orElseThrow(() -> ApiException.notFound("Session", sessionId));
        if (session.status() != SessionStatus.COMPLETED) {
            log.warn("Ignoring rating request for session {} in status {}", sessionId, session.status());
            return;
        }
        if (ratings.sessionAlreadyRated(sessionId, version)) {
            log.debug("Session {} already rated under {}", sessionId, version);
            return;
        }
        List<GameResult> results = games.confirmedResults(sessionId);
        if (results.isEmpty()) {
            log.info("Session {} has no confirmed games; nothing to rate", sessionId);
            return;
        }

        Set<UUID> playerIds = new LinkedHashSet<>();
        results.forEach(g -> {
            playerIds.addAll(g.teamA());
            playerIds.addAll(g.teamB());
        });
        Map<UUID, StoredRating> stored = ratings.lockAll(playerIds, session.sport(), version);
        if (stored.size() != playerIds.size()) {
            throw new IllegalStateException("Session " + sessionId + " has players without a rating row");
        }

        Map<UUID, RatingState> pre = new HashMap<>();
        stored.forEach((id, r) -> pre.put(id, r.toState()));
        Instant at = session.completedAt();
        Map<UUID, PlayerSessionOutcome> outcomes = calculator.rate(pre, results, at);
        Map<UUID, Double> peaks = ratings.peakSince(playerIds, session.sport(), version, at.minus(PEAK_WINDOW));

        List<StoredRating> updated = new java.util.ArrayList<>(outcomes.size());
        for (PlayerSessionOutcome outcome : outcomes.values()) {
            RatingProgression.Next next = progression.next(stored.get(outcome.playerId()), outcome.after(),
                    peaks.get(outcome.playerId()), at);
            updated.add(next.rating());
            if (next.promotedTo() != null) {
                outbox.write(Topics.RATING_EVENTS, "Player", outcome.playerId(), Events.PLAYER_PROMOTED,
                        new Events.PlayerPromoted(outcome.playerId(), session.sport(), next.promotedTo().name()));
            }
        }
        ratings.upsertAll(updated, session.sport(), version);
        ratings.insertSessionOutcomes(sessionId, session.sport(), version, outcomes.values(), at);
        outbox.write(Topics.RATING_EVENTS, "Session", sessionId, Events.RATINGS_UPDATED,
                new Events.RatingsUpdated(sessionId, session.sport(), version));

        AfterCommit.run(() -> query.evict(playerIds, session.sport()));
        log.info("Rated session {}: {} players, {} games", sessionId, outcomes.size(), results.size());
    }

    /**
     * Verified-host nudge for a provisional player they just hosted (spec §3.8). Recorded as an adjustment
     * so history replay reproduces it.
     */
    @Transactional
    public void calibrate(UUID hostId, UUID playerId, UUID sessionId, double delta, String reason) {
        if (Math.abs(delta) > MAX_CALIBRATION) {
            throw ApiException.unprocessable("CALIBRATION_TOO_LARGE", "Calibration is limited to +/-100");
        }
        if (!players.isVerifiedHost(hostId)) {
            throw ApiException.forbidden("Only verified hosts can calibrate");
        }
        SessionRow session = sessions.find(sessionId).orElseThrow(() -> ApiException.notFound("Session", sessionId));
        if (!session.hostId().equals(hostId) || session.status() != SessionStatus.COMPLETED
                || !sessions.activeSeats(sessionId).contains(playerId)) {
            throw ApiException.forbidden("You can only calibrate players from a completed session you hosted");
        }
        String version = props.rating().algorithmVersion();
        StoredRating current = ratings.lockAll(List.of(playerId), session.sport(), version).get(playerId);
        if (current == null) {
            throw ApiException.notFound("Rating for player", playerId);
        }
        if (!calculator.isProvisional(current.toState())) {
            throw ApiException.conflict("NOT_PROVISIONAL", "Only provisional players can be calibrated");
        }
        jdbc.sql("""
                        INSERT INTO rating_adjustments (id, player_id, sport, delta, reason, actor_id, created_at)
                        VALUES (:id, :p, :sport, :d, :reason, :actor, :at)
                        """)
                .param("id", UUID.randomUUID()).param("p", playerId).param("sport", session.sport())
                .param("d", delta).param("reason", reason).param("actor", hostId)
                .param("at", com.ratedplay.common.Jdbc.ts(clock.instant()))
                .update();
        ratings.applyAdjustment(playerId, session.sport(), version, delta);
        AfterCommit.run(() -> query.evict(List.of(playerId), session.sport()));
    }
}
