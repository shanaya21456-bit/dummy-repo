package com.ratedplay.rating.engine;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class Glicko2Test {

    /** Worked example from Glickman's "Example of the Glicko-2 system". */
    @Test
    void matchesGlickmanReferenceExample() {
        Glicko2.Result r = Glicko2.update(1500, 200, 0.06, List.of(
                new Glicko2.Opponent(1400, 30, 1),
                new Glicko2.Opponent(1550, 100, 0),
                new Glicko2.Opponent(1700, 300, 0)), 0.5);
        assertEquals(1464.06, r.rating(), 0.01);
        assertEquals(151.52, r.deviation(), 0.01);
        assertEquals(0.05999, r.volatility(), 0.00001);
    }

    @Test
    void contributionsSumToTotalChange() {
        Glicko2.Result r = Glicko2.update(1500, 200, 0.06, List.of(
                new Glicko2.Opponent(1400, 30, 0.88),
                new Glicko2.Opponent(1550, 100, 0.2)), 0.5);
        double sum = 0;
        for (double c : r.contributions()) {
            sum += c;
        }
        assertEquals(r.rating() - 1500, sum, 1e-9);
    }

    @Test
    void noGamesOnlyWidensDeviation() {
        Glicko2.Result r = Glicko2.update(1500, 50, 0.06, List.of(), 0.5);
        assertEquals(1500.0, r.rating(), 0.0);
        assertEquals(Math.sqrt(Math.pow(50 / Glicko2.SCALE, 2) + 0.0036) * Glicko2.SCALE, r.deviation(), 1e-9);
    }
}
