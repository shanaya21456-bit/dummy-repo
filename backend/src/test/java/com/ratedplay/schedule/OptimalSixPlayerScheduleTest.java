package com.ratedplay.schedule;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OptimalSixPlayerScheduleTest {

    private final RotationSchedule schedule = OptimalSixPlayerSchedule.get();

    @Test
    void everySeatPlaysSixAndRestsThree() {
        int[] games = schedule.gamesPerSeat();
        for (int seat = 1; seat <= 6; seat++) {
            assertEquals(6, games[seat], "games for seat " + seat);
        }
        for (int seat = 1; seat <= 6; seat++) {
            final int s = seat;
            long rests = schedule.rounds().stream().filter(r -> r.resting().contains(s)).count();
            assertEquals(3L, rests, "rests for seat " + seat);
        }
    }

    @Test
    void everyPairPartnersAndOnlyThreeDisjointPairsRepeat() {
        int[][] partners = schedule.partnerCounts();
        int repeats = 0;
        boolean[] seatInRepeat = new boolean[7];
        for (int a = 1; a <= 6; a++) {
            for (int b = a + 1; b <= 6; b++) {
                assertTrue(partners[a][b] >= 1, "pair " + a + "," + b + " never partnered");
                assertTrue(partners[a][b] <= 2, "pair " + a + "," + b + " partnered too often");
                if (partners[a][b] == 2) {
                    repeats++;
                    assertTrue(!seatInRepeat[a] && !seatInRepeat[b], "repeated pairs must be disjoint");
                    seatInRepeat[a] = true;
                    seatInRepeat[b] = true;
                }
            }
        }
        assertEquals(3, repeats, "repeated partnerships");
    }

    @Test
    void nobodyPlaysMoreThanFourRoundsInARow() {
        for (int seat = 1; seat <= 6; seat++) {
            assertTrue(schedule.longestPlayingRun(seat) <= 4, "seat " + seat + " plays too long");
        }
    }
}
