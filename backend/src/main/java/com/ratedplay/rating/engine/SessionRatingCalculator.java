package com.ratedplay.rating.engine;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Rates a whole session as one Glicko-2 rating period against the pre-session snapshot (spec §3.7),
 * so round order has no effect and the result is reproducible during history replay.
 *
 * <p>Doubles handling: a player's expectation equals their team's expectation. We achieve this by rating
 * each player against a composite opponent whose rating is {@code R_player + (R_oppTeam - R_ownTeam)}.
 *
 * <p>Pure and thread-safe.
 */
public final class SessionRatingCalculator {

    private final RatingParameters params;
    private final TeamRatingStrategy activeStrategy;
    private final TeamRatingStrategy shadowStrategy;
    private final ScoreModel scoreModel;

    public SessionRatingCalculator(RatingParameters params, TeamRatingStrategy activeStrategy,
                                   TeamRatingStrategy shadowStrategy) {
        this.params = params;
        this.activeStrategy = activeStrategy;
        this.shadowStrategy = shadowStrategy;
        this.scoreModel = new ScoreModel(params.winWeight());
    }

    public Map<UUID, PlayerSessionOutcome> rate(Map<UUID, RatingState> preSession, List<GameResult> games,
                                                Instant sessionEndedAt) {
        Map<UUID, RatingState> effective = new LinkedHashMap<>();
        preSession.forEach((id, state) -> effective.put(id, applyInactivity(state, sessionEndedAt)));

        Map<UUID, List<GameResult>> gamesByPlayer = new LinkedHashMap<>();
        for (GameResult game : games) {
            for (UUID id : concat(game.teamA(), game.teamB())) {
                if (!effective.containsKey(id)) {
                    throw new IllegalArgumentException("No pre-session rating for player " + id);
                }
                gamesByPlayer.computeIfAbsent(id, k -> new ArrayList<>()).add(game);
            }
        }

        Map<UUID, PlayerSessionOutcome> outcomes = new LinkedHashMap<>();
        gamesByPlayer.forEach((playerId, playerGames) ->
                outcomes.put(playerId, ratePlayer(playerId, preSession.get(playerId), effective, playerGames, sessionEndedAt)));
        return outcomes;
    }

    /** Confidence 0..100 shown to users instead of RD (spec §3.1). */
    public int confidencePercent(double deviation) {
        double clamped = Math.max(params.minDeviation(), Math.min(params.maxDeviation(), deviation));
        double ratio = (params.maxDeviation() - clamped) / (params.maxDeviation() - params.minDeviation());
        return (int) Math.round(ratio * 100);
    }

    public boolean isProvisional(RatingState state) {
        return state.gamesPlayed() < params.provisionalGames();
    }

    public boolean isRusty(RatingState state, Instant now) {
        return state.lastPlayedAt() != null
                && Duration.between(state.lastPlayedAt(), now).toDays() >= params.rustyAfterDays();
    }

    /** Inactivity raises uncertainty, never lowers the rating itself (spec §3.9). */
    RatingState applyInactivity(RatingState state, Instant now) {
        if (state.lastPlayedAt() == null) {
            return state;
        }
        long idleDays = Math.max(0, Duration.between(state.lastPlayedAt(), now).toDays());
        long periods = idleDays / params.idlePeriodDays();
        double phi = state.deviation() / Glicko2.SCALE;
        double inflated = Math.sqrt(phi * phi + periods * state.volatility() * state.volatility()) * Glicko2.SCALE;
        if (idleDays >= params.rustyAfterDays()) {
            inflated = Math.max(inflated, params.rustyDeviationFloor());
        }
        double rd = Math.min(params.maxDeviation(), inflated);
        return new RatingState(state.rating(), rd, state.volatility(), state.gamesPlayed(), state.lastPlayedAt());
    }

    private PlayerSessionOutcome ratePlayer(UUID playerId, RatingState stored, Map<UUID, RatingState> ratings,
                                            List<GameResult> games, Instant endedAt) {
        RatingState self = ratings.get(playerId);
        List<Glicko2.Opponent> opponents = new ArrayList<>(games.size());
        double[] shadowExpected = new double[games.size()];
        double[] actual = new double[games.size()];

        for (int i = 0; i < games.size(); i++) {
            GameResult game = games.get(i);
            boolean onA = game.teamA().contains(playerId);
            List<UUID> own = onA ? game.teamA() : game.teamB();
            List<UUID> opp = onA ? game.teamB() : game.teamA();
            int ownScore = onA ? game.scoreA() : game.scoreB();
            int oppScore = onA ? game.scoreB() : game.scoreA();

            actual[i] = scoreModel.actualScore(ownScore, oppScore);
            double compositeRd = Math.sqrt((sq(ratings.get(opp.get(0)).deviation())
                    + sq(ratings.get(opp.get(1)).deviation())) / 2.0);

            double activeOpp = self.rating() + team(activeStrategy, opp, ratings) - team(activeStrategy, own, ratings);
            opponents.add(new Glicko2.Opponent(activeOpp, compositeRd, actual[i]));

            double shadowOpp = self.rating() + team(shadowStrategy, opp, ratings) - team(shadowStrategy, own, ratings);
            shadowExpected[i] = Glicko2.expected(self.rating(), shadowOpp, compositeRd);
        }

        Glicko2.Result result = Glicko2.update(self.rating(), self.deviation(), self.volatility(), opponents, params.tau());

        double rawDelta = result.rating() - self.rating();
        boolean established = stored.gamesPlayed() >= params.establishedGames();
        boolean capped = established && Math.abs(rawDelta) > params.establishedSessionCap();
        double scale = capped ? params.establishedSessionCap() / Math.abs(rawDelta) : 1.0;

        List<GameContribution> contributions = new ArrayList<>(games.size());
        for (int i = 0; i < games.size(); i++) {
            contributions.add(new GameContribution(games.get(i).gameId(), result.expected()[i], shadowExpected[i],
                    actual[i], result.contributions()[i] * scale));
        }

        double newRd = Math.max(params.minDeviation(), Math.min(params.maxDeviation(), result.deviation()));
        RatingState after = new RatingState(self.rating() + rawDelta * scale, newRd, result.volatility(),
                stored.gamesPlayed() + games.size(), endedAt);
        return new PlayerSessionOutcome(playerId, stored, after, List.copyOf(contributions), capped);
    }

    private static double team(TeamRatingStrategy strategy, List<UUID> team, Map<UUID, RatingState> ratings) {
        return strategy.teamRating(ratings.get(team.get(0)).rating(), ratings.get(team.get(1)).rating());
    }

    private static List<UUID> concat(List<UUID> a, List<UUID> b) {
        List<UUID> out = new ArrayList<>(a);
        out.addAll(b);
        return out;
    }

    private static double sq(double x) {
        return x * x;
    }
}
