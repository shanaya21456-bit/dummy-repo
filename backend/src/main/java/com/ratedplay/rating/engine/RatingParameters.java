package com.ratedplay.rating.engine;

/**
 * Every tunable in the rating system (spec §3), kept in one immutable object so it can be bound from
 * configuration / a feature-flag service and versioned alongside the algorithm.
 */
public record RatingParameters(
        double tau,
        double minDeviation,
        double maxDeviation,
        double defaultVolatility,
        double winWeight,
        int provisionalGames,
        int establishedGames,
        double establishedSessionCap,
        int idlePeriodDays,
        int rustyAfterDays,
        double rustyDeviationFloor) {

    public RatingParameters {
        if (winWeight < 0 || winWeight > 1) {
            throw new IllegalArgumentException("winWeight must be within [0,1]");
        }
        if (minDeviation <= 0 || maxDeviation < minDeviation) {
            throw new IllegalArgumentException("invalid deviation bounds");
        }
    }

    public static RatingParameters defaults() {
        return new RatingParameters(0.5, 30, 350, 0.06, 0.75, 12, 41, 60, 7, 60, 150);
    }
}
