package com.ratedplay.schedule;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConstraintRotationSchedulerTest {

    private final ConstraintRotationScheduler scheduler =
            new ConstraintRotationScheduler(ScheduleWeights.defaults(), 300);

    @Test
    void canonicalSessionReturnsProvenTable() {
        assertSame(OptimalSixPlayerSchedule.get(), scheduler.schedule(ScheduleRequest.fresh(6, 9)));
    }

    @Test
    void gamesStayWithinOneOfEachOtherForEverySize() {
        for (int players = 4; players <= 8; players++) {
            for (int rounds : new int[]{6, 7, 9, 12}) {
                RotationSchedule s = scheduler.schedule(ScheduleRequest.fresh(players, rounds));
                assertEquals(rounds, s.rounds().size(), "round count");
                int[] games = s.gamesPerSeat();
                int min = Integer.MAX_VALUE;
                int max = 0;
                for (int seat = 1; seat <= players; seat++) {
                    min = Math.min(min, games[seat]);
                    max = Math.max(max, games[seat]);
                }
                assertTrue(max - min <= 1, players + "p/" + rounds + "r spread " + (max - min));
            }
        }
    }

    @Test
    void eightPlayersInFourteenRoundsPartnerEveryone() {
        RotationSchedule s = scheduler.schedule(ScheduleRequest.fresh(8, 14));
        int[][] partners = s.partnerCounts();
        for (int a = 1; a <= 8; a++) {
            for (int b = a + 1; b <= 8; b++) {
                assertTrue(partners[a][b] <= 2, "pair " + a + "," + b + " partnered " + partners[a][b]);
            }
        }
    }

    @Test
    void resolvesRemainingRoundsAfterAPlayerLeaves() {
        // Rounds 1-4 were played by six; seat 6 got injured, remaining five are remapped to seats 1..5.
        List<Round> playedByFive = List.of(
                new Round(1, java.util.Set.of(1), Team.of(2, 3), Team.of(4, 5)),
                new Round(2, java.util.Set.of(2), Team.of(1, 3), Team.of(4, 5)));
        RotationSchedule s = scheduler.schedule(new ScheduleRequest(5, 9, playedByFive, null));
        assertEquals(9, s.rounds().size(), "total rounds");
        assertEquals(playedByFive.get(0), s.rounds().get(0), "history preserved");
        int[] games = s.gamesPerSeat();
        int min = Integer.MAX_VALUE;
        int max = 0;
        for (int seat = 1; seat <= 5; seat++) {
            min = Math.min(min, games[seat]);
            max = Math.max(max, games[seat]);
        }
        assertTrue(max - min <= 1, "spread after re-solve " + (max - min));
        assertTrue(s.hasUnevenRest(), "36 slots over 5 players cannot be even");
    }

    @Test
    void deterministicForSameRequest() {
        RotationSchedule a = scheduler.schedule(ScheduleRequest.fresh(7, 10));
        RotationSchedule b = scheduler.schedule(ScheduleRequest.fresh(7, 10));
        assertEquals(a, b, "schedules must be reproducible");
    }

    @Test
    void rejectsUnsupportedCourtSize() {
        assertThrows(IllegalArgumentException.class, () -> ScheduleRequest.fresh(9, 9));
    }
}
