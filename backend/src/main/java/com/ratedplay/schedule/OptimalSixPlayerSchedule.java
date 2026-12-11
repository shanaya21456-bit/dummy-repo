package com.ratedplay.schedule;

import java.util.List;
import java.util.Set;

/**
 * The hand-verified 6-player / 9-round schedule from spec §2.2. Every seat plays 6 and rests 3,
 * partners all 5 others, and repeats exactly one partner; the repeated pairs (1,4), (2,6), (3,5) are disjoint.
 * Seat 1 is the highest-rated player in the session.
 */
public final class OptimalSixPlayerSchedule {

    public static final int PLAYERS = 6;
    public static final int ROUNDS = 9;

    private static final RotationSchedule SCHEDULE = new RotationSchedule(PLAYERS, List.of(
            new Round(1, Set.of(1, 4), Team.of(2, 3), Team.of(5, 6)),
            new Round(2, Set.of(2, 5), Team.of(1, 3), Team.of(4, 6)),
            new Round(3, Set.of(3, 6), Team.of(1, 2), Team.of(4, 5)),
            new Round(4, Set.of(1, 5), Team.of(2, 6), Team.of(3, 4)),
            new Round(5, Set.of(2, 6), Team.of(1, 4), Team.of(3, 5)),
            new Round(6, Set.of(3, 4), Team.of(1, 6), Team.of(2, 5)),
            new Round(7, Set.of(1, 6), Team.of(2, 4), Team.of(3, 5)),
            new Round(8, Set.of(2, 4), Team.of(1, 5), Team.of(3, 6)),
            new Round(9, Set.of(3, 5), Team.of(1, 4), Team.of(2, 6))));

    private OptimalSixPlayerSchedule() {
    }

    public static RotationSchedule get() {
        return SCHEDULE;
    }
}
