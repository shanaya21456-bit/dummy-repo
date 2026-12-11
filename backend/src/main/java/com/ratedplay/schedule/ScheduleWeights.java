package com.ratedplay.schedule;

/**
 * Weights for the scheduler's objective function (spec §2.4). Externalised so they can be tuned
 * behind feature flags without a release.
 */
public record ScheduleWeights(
        double gamesBalance,
        double repeatedPartner,
        double repeatedOpponent,
        double consecutiveRest,
        double longPlayingRun,
        int maxConsecutivePlay,
        double ratingImbalance) {

    public static ScheduleWeights defaults() {
        return new ScheduleWeights(100.0, 40.0, 6.0, 25.0, 15.0, 4, 0.0);
    }
}
