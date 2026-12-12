package com.ratedplay.game;

import com.ratedplay.common.ApiException;
import com.ratedplay.config.RatedPlayProperties;
import com.ratedplay.session.SessionRepository;
import com.ratedplay.session.SessionRow;
import com.ratedplay.session.SessionService;
import com.ratedplay.session.SessionStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

/**
 * Score entry with dual confirmation (spec §4.4): any player submits, an opponent confirms;
 * unconfirmed for longer than the timeout → host resolves. Submissions carry a client-generated id so the
 * offline-first app can replay its queue on reconnect without creating duplicates.
 */
@Service
public class ScoreService {

    private final GameRepository games;
    private final SessionRepository sessions;
    private final SessionService sessionService;
    private final RatedPlayProperties props;
    private final Clock clock;

    public ScoreService(GameRepository games, SessionRepository sessions, SessionService sessionService,
                        RatedPlayProperties props, Clock clock) {
        this.games = games;
        this.sessions = sessions;
        this.sessionService = sessionService;
        this.props = props;
        this.clock = clock;
    }

    @Transactional
    public GameRow submit(UUID gameId, UUID playerId, int scoreA, int scoreB, UUID submissionId) {
        Locked l = lock(gameId);
        if (submissionId.equals(l.game.submissionId())) {
            return l.game; // replayed offline submission
        }
        if (!l.game.involves(playerId)) {
            throw ApiException.forbidden("Only players in this game can submit its score");
        }
        if (l.game.status() == GameStatus.CONFIRMED || l.game.status() == GameStatus.VOID) {
            throw ApiException.conflict("GAME_CLOSED", "Game is " + l.game.status());
        }
        validate(scoreA, scoreB);
        games.markSubmitted(gameId, scoreA, scoreB, playerId, submissionId, clock.instant());
        return games.lock(gameId).orElseThrow();
    }

    @Transactional
    public GameRow confirm(UUID gameId, UUID playerId) {
        Locked l = lock(gameId);
        if (l.game.status() == GameStatus.CONFIRMED && playerId.equals(l.game.confirmedBy())) {
            return l.game; // idempotent
        }
        if (l.game.status() != GameStatus.SUBMITTED) {
            throw ApiException.conflict("NOTHING_TO_CONFIRM", "Game is " + l.game.status());
        }
        if (!l.game.involves(playerId) || l.game.onTeamA(playerId) == l.game.onTeamA(l.game.submittedBy())) {
            throw ApiException.forbidden("Only an opponent of the submitter can confirm");
        }
        games.markConfirmed(gameId, playerId, clock.instant());
        sessionService.onGameConfirmed(l.session);
        return games.lock(gameId).orElseThrow();
    }

    @Transactional
    public void dispute(UUID gameId, UUID playerId) {
        Locked l = lock(gameId);
        if (l.game.status() != GameStatus.SUBMITTED) {
            throw ApiException.conflict("NOTHING_TO_DISPUTE", "Game is " + l.game.status());
        }
        if (!l.game.involves(playerId) || l.game.onTeamA(playerId) == l.game.onTeamA(l.game.submittedBy())) {
            throw ApiException.forbidden("Only an opponent of the submitter can dispute");
        }
        games.markDisputed(gameId, playerId, clock.instant());
    }

    /** Host decision is final for the session; a post-session dispute queue can still roll back via replay. */
    @Transactional
    public GameRow resolve(UUID gameId, UUID hostId, int scoreA, int scoreB) {
        Locked l = lock(gameId);
        if (!l.session.hostId().equals(hostId)) {
            throw ApiException.forbidden("Only the host can resolve scores");
        }
        if (l.game.status() == GameStatus.CONFIRMED || l.game.status() == GameStatus.VOID) {
            throw ApiException.conflict("GAME_CLOSED", "Game is " + l.game.status());
        }
        validate(scoreA, scoreB);
        games.markResolved(gameId, scoreA, scoreB, hostId, clock.instant());
        sessionService.onGameConfirmed(l.session);
        return games.lock(gameId).orElseThrow();
    }

    @Scheduled(fixedDelayString = "${ratedplay.jobs.escalate-scores-ms:30000}")
    @Transactional
    public void escalateStaleSubmissions() {
        games.escalateStale(clock.instant().minus(props.scoring().confirmTimeout()), 500);
    }

    /** Rally scoring to 15, no setting; the buzzer may end a game early, but never as a tie. */
    private void validate(int a, int b) {
        int max = props.scoring().maxPoints();
        if (a < 0 || b < 0 || a > max || b > max) {
            throw ApiException.unprocessable("INVALID_SCORE", "Scores must be between 0 and " + max);
        }
        if (a == b) {
            throw ApiException.unprocessable("INVALID_SCORE", "Games cannot end tied; play a sudden point");
        }
    }

    private Locked lock(UUID gameId) {
        // Read the session id without a lock, then lock session → game (global lock order).
        UUID sessionId = games.bySessionIdOf(gameId).orElseThrow(() -> ApiException.notFound("Game", gameId));
        SessionRow session = sessions.lock(sessionId).orElseThrow();
        if (session.status() != SessionStatus.IN_PROGRESS) {
            throw ApiException.conflict("SESSION_NOT_LIVE", "Session is " + session.status());
        }
        GameRow game = games.lock(gameId).orElseThrow(() -> ApiException.notFound("Game", gameId));
        return new Locked(session, game);
    }

    private record Locked(SessionRow session, GameRow game) {
    }
}
