package com.ratedplay.session;

import com.ratedplay.booking.BookingRepository;
import com.ratedplay.booking.BookingService;
import com.ratedplay.common.ApiException;
import com.ratedplay.game.GameRepository;
import com.ratedplay.game.GameRow;
import com.ratedplay.game.GameStatus;
import com.ratedplay.outbox.Events;
import com.ratedplay.outbox.OutboxWriter;
import com.ratedplay.outbox.Topics;
import com.ratedplay.player.PlayerRepository;
import com.ratedplay.rating.app.RatingQueryService;
import com.ratedplay.rating.engine.Band;
import com.ratedplay.schedule.ClimbPairing;
import com.ratedplay.schedule.Round;
import com.ratedplay.schedule.RotationScheduler;
import com.ratedplay.schedule.ScheduleRequest;
import com.ratedplay.schedule.Team;
import com.ratedplay.venue.VenueRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Session lifecycle: create → (bookings) → start (seat by rating, generate rotation) → live scoring →
 * complete (emits SessionCompleted; ratings are applied asynchronously).
 *
 * <p>Lock order is always session row, then game rows, to rule out deadlocks between host actions and
 * score confirmations.
 */
@Service
public class SessionService {

    private static final Duration EARLY_START_ALLOWANCE = Duration.ofMinutes(30);
    private static final double OPEN_BAND_CEILING = 4000;
    private static final double NEWCOMER_FLOOR = 0;

    private final SessionRepository sessions;
    private final GameRepository games;
    private final BookingRepository bookings;
    private final BookingService bookingService;
    private final PlayerRepository players;
    private final VenueRepository venues;
    private final RatingQueryService ratings;
    private final RotationScheduler scheduler;
    private final OutboxWriter outbox;
    private final Clock clock;

    public SessionService(SessionRepository sessions, GameRepository games, BookingRepository bookings,
                          BookingService bookingService, PlayerRepository players, VenueRepository venues,
                          RatingQueryService ratings, RotationScheduler scheduler, OutboxWriter outbox, Clock clock) {
        this.sessions = sessions;
        this.games = games;
        this.bookings = bookings;
        this.bookingService = bookingService;
        this.players = players;
        this.venues = venues;
        this.ratings = ratings;
        this.scheduler = scheduler;
        this.outbox = outbox;
        this.clock = clock;
    }

    public record CreateSession(String sport, UUID venueId, String courtLabel, Instant startsAt, Instant endsAt,
                                Band band, SessionMode mode, int capacity, int totalRounds, int priceMinor,
                                String currency, UUID clubId) {
    }

    @Transactional
    public SessionRow create(UUID hostId, CreateSession cmd) {
        if (!players.isVerifiedHost(hostId)) {
            throw ApiException.forbidden("Only verified hosts can create sessions");
        }
        if (!cmd.startsAt().isAfter(clock.instant())) {
            throw ApiException.unprocessable("START_IN_PAST", "Session must start in the future");
        }
        if (!cmd.endsAt().isAfter(cmd.startsAt())) {
            throw ApiException.unprocessable("INVALID_TIME_RANGE", "endsAt must be after startsAt");
        }
        VenueRepository.Venue venue = venues.get(cmd.venueId());
        if (venue == null) {
            throw ApiException.notFound("Venue", cmd.venueId());
        }
        double bandMin = Double.isInfinite(cmd.band().min()) ? NEWCOMER_FLOOR : cmd.band().min();
        double bandMax = Double.isInfinite(cmd.band().max()) ? OPEN_BAND_CEILING : cmd.band().max();
        SessionRow row = new SessionRow(UUID.randomUUID(), cmd.sport(), venue.id(), cmd.courtLabel(), hostId,
                venue.city(), cmd.startsAt(), cmd.endsAt(), bandMin, bandMax, cmd.mode(), cmd.capacity(),
                cmd.totalRounds(), cmd.priceMinor(), cmd.currency(), 0, SessionStatus.OPEN, 0, null, cmd.clubId());
        sessions.insert(row);
        return row;
    }

    public SessionRow get(UUID id) {
        return sessions.find(id).orElseThrow(() -> ApiException.notFound("Session", id));
    }

    /** Host starts the session: locks the roster to checked-in players and generates the rotation. */
    @Transactional
    public RotationView start(UUID sessionId, UUID hostId) {
        SessionRow s = lockAsHost(sessionId, hostId);
        if (s.status() != SessionStatus.OPEN && s.status() != SessionStatus.FULL) {
            throw ApiException.conflict("INVALID_STATE", "Session is " + s.status());
        }
        if (clock.instant().isBefore(s.startsAt().minus(EARLY_START_ALLOWANCE))) {
            throw ApiException.conflict("TOO_EARLY", "Session can start at most 30 minutes early");
        }
        List<UUID> present = bookings.checkedInPlayers(sessionId);
        if (present.size() < ScheduleRequest.MIN_PLAYERS) {
            throw ApiException.conflict("NOT_ENOUGH_PLAYERS", "At least 4 checked-in players are required");
        }

        // Seat 1 = highest rated, so the fixed schedule controls the shape of match-ups (spec §2.2).
        Map<UUID, Double> rating = new HashMap<>();
        ratings.getAll(present, s.sport()).forEach(v -> rating.put(v.playerId(), v.currentRaw()));
        List<UUID> bySeat = new ArrayList<>(present);
        bySeat.sort(Comparator.comparing((UUID id) -> rating.getOrDefault(id, 0.0)).reversed()
                .thenComparing(UUID::toString));
        sessions.insertSeats(sessionId, bySeat);

        List<Round> rounds = s.mode() == SessionMode.LADDER
                ? scheduler.schedule(ScheduleRequest.fresh(bySeat.size(), s.totalRounds())).rounds()
                : List.of(ClimbPairing.nextRound(1, bySeat.size(), List.of(), seatsInOrder(bySeat.size())));
        games.insertAll(rounds.stream().map(r -> toGame(sessionId, r, bySeat)).toList());

        sessions.transition(sessionId, List.of(SessionStatus.OPEN, SessionStatus.FULL), SessionStatus.IN_PROGRESS);
        bookings.markNoShows(sessionId);
        outbox.write(Topics.SESSION_EVENTS, "Session", sessionId, Events.SESSION_STARTED,
                new Events.SessionStarted(sessionId, clock.instant()));
        return rotation(sessionId);
    }

    /**
     * Called by scoring inside its transaction after a game is confirmed (session row already locked).
     * Generates the next Climb round from live standings and completes the session after the final round.
     */
    @Transactional
    public void onGameConfirmed(SessionRow session) {
        List<GameRow> all = games.bySession(session.id());
        boolean allSettled = all.stream().allMatch(g -> g.status() == GameStatus.CONFIRMED || g.status() == GameStatus.VOID);
        if (!allSettled) {
            return;
        }
        if (session.mode() == SessionMode.CLIMB && all.size() < session.totalRounds()) {
            List<UUID> bySeat = sessions.activeSeats(session.id());
            List<Round> history = all.stream().map(g -> toRound(g, bySeat)).toList();
            Round next = ClimbPairing.nextRound(all.size() + 1, bySeat.size(), history,
                    standingsBySeat(all, bySeat));
            games.insertAll(List.of(toGame(session.id(), next, bySeat)));
            return;
        }
        complete(session.id());
    }

    /** Host ends early (e.g. hall closing): unplayed games are voided and confirmed ones are rated. */
    @Transactional
    public void forceComplete(UUID sessionId, UUID hostId) {
        SessionRow s = lockAsHost(sessionId, hostId);
        if (s.status() != SessionStatus.IN_PROGRESS) {
            throw ApiException.conflict("INVALID_STATE", "Session is " + s.status());
        }
        games.voidUnplayed(sessionId);
        complete(sessionId);
    }

    @Transactional
    public void cancel(UUID sessionId, UUID hostId) {
        SessionRow s = lockAsHost(sessionId, hostId);
        if (!sessions.transition(sessionId, List.of(SessionStatus.OPEN, SessionStatus.FULL), SessionStatus.CANCELLED)) {
            throw ApiException.conflict("INVALID_STATE", "Only sessions that have not started can be cancelled");
        }
        bookingService.refundAllForCancelledSession(s);
    }

    /**
     * Mid-session removal (injury, spec §4.4): the player leaves the roster, unplayed games are
     * discarded and the remaining rounds are re-solved from confirmed history with the smaller roster.
     * Confirmed games involving the removed player still count for ratings.
     */
    @Transactional
    public RotationView removePlayer(UUID sessionId, UUID hostId, UUID playerId) {
        SessionRow s = lockAsHost(sessionId, hostId);
        if (s.status() != SessionStatus.IN_PROGRESS) {
            throw ApiException.conflict("SESSION_NOT_LIVE", "Session is " + s.status());
        }
        List<UUID> active = sessions.activeSeats(sessionId);
        if (!active.contains(playerId)) {
            throw ApiException.conflict("NOT_IN_SESSION", "Player is not in this session");
        }
        sessions.deactivateSeat(sessionId, playerId);
        List<UUID> remaining = sessions.activeSeats(sessionId);
        if (remaining.size() < ScheduleRequest.MIN_PLAYERS) {
            games.voidUnplayed(sessionId);
            complete(sessionId);
            return rotation(sessionId);
        }
        resolveRemaining(s, remaining);
        return rotation(sessionId);
    }

    /** Late arrival (spec §4.4): add the player to the roster and re-solve the remaining rounds. */
    @Transactional
    public RotationView addLateArrival(UUID sessionId, UUID hostId, UUID playerId) {
        SessionRow s = lockAsHost(sessionId, hostId);
        if (s.status() != SessionStatus.IN_PROGRESS) {
            throw ApiException.conflict("SESSION_NOT_LIVE", "Session is " + s.status());
        }
        if (!players.exists(playerId)) {
            throw ApiException.notFound("Player", playerId);
        }
        List<UUID> active = sessions.activeSeats(sessionId);
        if (active.contains(playerId)) {
            throw ApiException.conflict("ALREADY_IN_SESSION", "Player is already in this session");
        }
        if (active.size() >= ScheduleRequest.MAX_PLAYERS) {
            throw ApiException.conflict("SESSION_FULL", "A court takes at most 8 players");
        }
        sessions.addSeat(sessionId, playerId);
        resolveRemaining(s, sessions.activeSeats(sessionId));
        return rotation(sessionId);
    }

    private void resolveRemaining(SessionRow s, List<UUID> roster) {
        List<GameRow> all = games.bySession(s.id());
        List<GameRow> confirmed = all.stream().filter(g -> g.status() == GameStatus.CONFIRMED).toList();
        int remainingRounds = (int) all.stream().filter(g -> g.status() != GameStatus.CONFIRMED).count();
        int nextRound = all.stream().mapToInt(GameRow::roundIndex).max().orElse(0) + 1;
        games.deleteUnplayed(s.id());
        if (remainingRounds == 0) {
            return;
        }
        if (s.mode() == SessionMode.CLIMB) {
            List<Round> history = confirmed.stream()
                    .filter(g -> roster.containsAll(g.teamA()) && roster.containsAll(g.teamB()))
                    .map(g -> toRound(g, roster)).toList();
            Round next = ClimbPairing.nextRound(nextRound, roster.size(), history, standingsBySeat(confirmed, roster));
            games.insertAll(List.of(toGame(s.id(), next, roster)));
            return;
        }
        List<Round> history = confirmed.stream()
                .filter(g -> roster.containsAll(g.teamA()) && roster.containsAll(g.teamB()))
                .map(g -> toRound(g, roster)).toList();
        var schedule = scheduler.schedule(
                new ScheduleRequest(roster.size(), history.size() + remainingRounds, history, null));
        List<Round> planned = schedule.rounds().subList(history.size(), schedule.rounds().size());
        List<GameRow> newGames = new ArrayList<>();
        for (int i = 0; i < planned.size(); i++) {
            Round r = planned.get(i);
            newGames.add(toGame(s.id(), new Round(nextRound + i, r.resting(), r.teamA(), r.teamB()), roster));
        }
        games.insertAll(newGames);
    }

    @Transactional(readOnly = true)
    public RotationView rotation(UUID sessionId) {
        SessionRow s = get(sessionId);
        List<UUID> bySeat = sessions.activeSeats(sessionId);
        List<GameRow> all = games.bySession(sessionId);
        List<RotationView.RoundView> rounds = all.stream().map(g -> {
            Set<UUID> resting = new HashSet<>(bySeat);
            g.teamA().forEach(resting::remove);
            g.teamB().forEach(resting::remove);
            return new RotationView.RoundView(g.roundIndex(), g.id(), g.teamA(), g.teamB(), List.copyOf(resting),
                    g.status().name(), g.scoreA(), g.scoreB(), g.submittedBy());
        }).toList();
        Integer current = all.stream().filter(g -> g.status() != GameStatus.CONFIRMED && g.status() != GameStatus.VOID)
                .map(GameRow::roundIndex).min(Integer::compare).orElse(null);
        return new RotationView(sessionId, s.status().name(), s.mode().name(), s.totalRounds(), current, bySeat,
                rounds, standings(all, bySeat), players.names(bySeat), s.hostId());
    }

    private void complete(UUID sessionId) {
        if (sessions.transition(sessionId, List.of(SessionStatus.IN_PROGRESS), SessionStatus.COMPLETED)) {
            SessionRow s = get(sessionId);
            outbox.write(Topics.SESSION_EVENTS, "Session", sessionId, Events.SESSION_COMPLETED,
                    new Events.SessionCompleted(sessionId, s.sport(), s.completedAt()));
        }
    }

    private SessionRow lockAsHost(UUID sessionId, UUID hostId) {
        SessionRow s = sessions.lock(sessionId).orElseThrow(() -> ApiException.notFound("Session", sessionId));
        if (!s.hostId().equals(hostId)) {
            throw ApiException.forbidden("Only the host can do this");
        }
        return s;
    }

    private static GameRow toGame(UUID sessionId, Round r, List<UUID> bySeat) {
        return new GameRow(UUID.randomUUID(), sessionId, r.index(),
                bySeat.get(r.teamA().first() - 1), bySeat.get(r.teamA().second() - 1),
                bySeat.get(r.teamB().first() - 1), bySeat.get(r.teamB().second() - 1),
                null, null, GameStatus.SCHEDULED, null, null, null, null, 0);
    }

    private static Round toRound(GameRow g, List<UUID> bySeat) {
        int a1 = bySeat.indexOf(g.a1()) + 1;
        int a2 = bySeat.indexOf(g.a2()) + 1;
        int b1 = bySeat.indexOf(g.b1()) + 1;
        int b2 = bySeat.indexOf(g.b2()) + 1;
        Set<Integer> resting = new HashSet<>();
        for (int seat = 1; seat <= bySeat.size(); seat++) {
            if (seat != a1 && seat != a2 && seat != b1 && seat != b2) {
                resting.add(seat);
            }
        }
        return new Round(g.roundIndex(), resting, Team.of(a1, a2), Team.of(b1, b2));
    }

    private static List<Integer> seatsInOrder(int n) {
        List<Integer> seats = new ArrayList<>(n);
        for (int i = 1; i <= n; i++) {
            seats.add(i);
        }
        return seats;
    }

    private static List<Integer> standingsBySeat(List<GameRow> all, List<UUID> bySeat) {
        return standings(all, bySeat).stream().map(st -> bySeat.indexOf(st.playerId()) + 1).toList();
    }

    /** Wins, then point differential, then points scored, then seat (the rating seed) as final tie-break. */
    static List<RotationView.Standing> standings(List<GameRow> all, List<UUID> bySeat) {
        Map<UUID, int[]> acc = new HashMap<>(); // [wins, played, pointsFor, pointsAgainst]
        bySeat.forEach(id -> acc.put(id, new int[4]));
        for (GameRow g : all) {
            if (g.status() != GameStatus.CONFIRMED) {
                continue;
            }
            for (UUID p : g.teamA()) {
                tally(acc.get(p), g.scoreA(), g.scoreB());
            }
            for (UUID p : g.teamB()) {
                tally(acc.get(p), g.scoreB(), g.scoreA());
            }
        }
        return bySeat.stream()
                .map(id -> {
                    int[] a = acc.get(id);
                    return new RotationView.Standing(id, a[0], a[1], a[2], a[2] - a[3]);
                })
                .sorted(Comparator.comparingInt(RotationView.Standing::wins).reversed()
                        .thenComparing(Comparator.comparingInt(RotationView.Standing::pointDifference).reversed())
                        .thenComparing(Comparator.comparingInt(RotationView.Standing::pointsFor).reversed())
                        .thenComparingInt(st -> bySeat.indexOf(st.playerId())))
                .toList();
    }

    private static void tally(int[] a, int own, int opp) {
        if (a == null) {
            return; // player removed from the roster mid-session
        }
        a[0] += own > opp ? 1 : 0;
        a[1]++;
        a[2] += own;
        a[3] += opp;
    }
}
