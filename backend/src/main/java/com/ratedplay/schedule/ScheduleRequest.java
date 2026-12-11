package com.ratedplay.schedule;

import java.util.List;

/**
 * Input to a {@link RotationScheduler}.
 *
 * @param players        seats on court, 4..8
 * @param totalRounds    total rounds in the session, including {@code history}
 * @param history        rounds already played (used when re-solving after a late arrival or injury);
 *                       seats in history must already be remapped to {@code 1..players}
 * @param seatRatings    optional rating per seat (index 0 unused) for the balance objective; may be null
 */
public record ScheduleRequest(int players, int totalRounds, List<Round> history, double[] seatRatings) {

    public static final int MIN_PLAYERS = 4;
    public static final int MAX_PLAYERS = 8;

    public ScheduleRequest {
        if (players < MIN_PLAYERS || players > MAX_PLAYERS) {
            throw new IllegalArgumentException("Players per court must be between 4 and 8, was " + players);
        }
        history = history == null ? List.of() : List.copyOf(history);
        if (totalRounds < history.size() || totalRounds < 1) {
            throw new IllegalArgumentException("totalRounds must be >= 1 and >= rounds already played");
        }
        if (seatRatings != null && seatRatings.length != players + 1) {
            throw new IllegalArgumentException("seatRatings must have length players + 1");
        }
    }

    public static ScheduleRequest fresh(int players, int totalRounds) {
        return new ScheduleRequest(players, totalRounds, List.of(), null);
    }
}
