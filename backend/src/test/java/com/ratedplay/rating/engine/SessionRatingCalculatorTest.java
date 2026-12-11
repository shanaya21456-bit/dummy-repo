package com.ratedplay.rating.engine;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SessionRatingCalculatorTest {

    private static final Instant NOW = Instant.parse("2026-12-11T21:00:00Z");
    private final RatingParameters params = RatingParameters.defaults();
    private final SessionRatingCalculator calc = new SessionRatingCalculator(params,
            TeamRatingStrategy.AVERAGE, TeamRatingStrategy.weakerWeighted(0.6));

    @Test
    void scoreModelMatchesSpecExamples() {
        ScoreModel m = new ScoreModel(0.75);
        assertEquals(0.884, m.actualScore(15, 13), 0.001);
        assertEquals(0.9375, m.actualScore(15, 5), 0.0001);
        assertEquals(1.0, m.actualScore(15, 0), 1e-12);
        assertEquals(0.116, m.actualScore(13, 15), 0.001);
    }

    @Test
    void ratingChangeIsZeroSumForEqualPlayersAndOrderIndependent() {
        List<UUID> p = ids(4);
        Map<UUID, RatingState> pre = new HashMap<>();
        p.forEach(id -> pre.put(id, new RatingState(1500, 80, 0.06, 50, NOW.minus(3, ChronoUnit.DAYS))));
        List<GameResult> games = new ArrayList<>(List.of(
                new GameResult(UUID.randomUUID(), List.of(p.get(0), p.get(1)), List.of(p.get(2), p.get(3)), 15, 10),
                new GameResult(UUID.randomUUID(), List.of(p.get(0), p.get(2)), List.of(p.get(1), p.get(3)), 12, 15)));

        Map<UUID, PlayerSessionOutcome> first = calc.rate(pre, games, NOW);
        Collections.reverse(games);
        Map<UUID, PlayerSessionOutcome> reversed = calc.rate(pre, games, NOW);

        double total = 0;
        for (UUID id : p) {
            total += first.get(id).delta();
            assertEquals(first.get(id).after().rating(), reversed.get(id).after().rating(), 1e-9);
            assertEquals(first.get(id).before().gamesPlayed() + 2, first.get(id).after().gamesPlayed(), "games");
        }
        assertEquals(0.0, total, 1e-6);
    }

    @Test
    void establishedPlayersAreCappedAtSixtyPerSession() {
        List<UUID> p = ids(4);
        Map<UUID, RatingState> pre = new HashMap<>();
        pre.put(p.get(0), new RatingState(1500, 200, 0.06, 60, NOW));
        pre.put(p.get(1), new RatingState(1500, 200, 0.06, 60, NOW));
        pre.put(p.get(2), new RatingState(1900, 50, 0.06, 60, NOW));
        pre.put(p.get(3), new RatingState(1900, 50, 0.06, 60, NOW));
        List<GameResult> games = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            games.add(new GameResult(UUID.randomUUID(), List.of(p.get(0), p.get(1)), List.of(p.get(2), p.get(3)), 15, 0));
        }
        PlayerSessionOutcome upset = calc.rate(pre, games, NOW).get(p.get(0));
        assertTrue(upset.capped(), "should hit the cap");
        assertEquals(60.0, upset.delta(), 1e-9);
        double sum = upset.games().stream().mapToDouble(GameContribution::delta).sum();
        assertEquals(upset.delta(), sum, 1e-9);
    }

    @Test
    void closeLossToStrongerPairCostsLittle() {
        List<UUID> p = ids(4);
        Map<UUID, RatingState> pre = new HashMap<>();
        pre.put(p.get(0), new RatingState(1400, 80, 0.06, 50, NOW));
        pre.put(p.get(1), new RatingState(1400, 80, 0.06, 50, NOW));
        pre.put(p.get(2), new RatingState(1650, 80, 0.06, 50, NOW));
        pre.put(p.get(3), new RatingState(1650, 80, 0.06, 50, NOW));
        GameResult g = new GameResult(UUID.randomUUID(), List.of(p.get(0), p.get(1)), List.of(p.get(2), p.get(3)), 13, 15);
        double delta = calc.rate(pre, List.of(g), NOW).get(p.get(0)).delta();
        assertTrue(Math.abs(delta) < 3, "close loss to a much stronger pair moved rating by " + delta);
    }

    @Test
    void inactivityRaisesDeviationButNotRating() {
        RatingState idle = new RatingState(1700, 50, 0.06, 80, NOW.minus(90, ChronoUnit.DAYS));
        RatingState rusty = calc.applyInactivity(idle, NOW);
        assertEquals(1700.0, rusty.rating(), 0.0);
        assertEquals(params.rustyDeviationFloor(), rusty.deviation(), 1e-9);
        assertTrue(calc.isRusty(idle, NOW), "should be rusty");
    }

    @Test
    void confidenceMapsDeviationToPercent() {
        assertEquals(100, calc.confidencePercent(30));
        assertEquals(0, calc.confidencePercent(350));
        assertEquals(50, calc.confidencePercent(190));
    }

    private static List<UUID> ids(int n) {
        List<UUID> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            out.add(UUID.randomUUID());
        }
        return out;
    }
}
