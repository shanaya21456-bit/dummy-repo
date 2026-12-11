package com.ratedplay.schedule;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClimbPairingTest {

    @Test
    void pairsFirstWithFourthAgainstSecondAndThird() {
        Round r = ClimbPairing.nextRound(1, 4, List.of(), List.of(3, 1, 4, 2));
        assertEquals(Team.of(3, 2), r.teamA(), "1st + 4th");
        assertEquals(Team.of(1, 4), r.teamB(), "2nd + 3rd");
        assertTrue(r.resting().isEmpty(), "nobody rests with four");
    }

    @Test
    void restsRotateFairlyOverNineRounds() {
        List<Round> history = new ArrayList<>();
        List<Integer> standings = List.of(1, 2, 3, 4, 5, 6);
        for (int i = 1; i <= 9; i++) {
            history.add(ClimbPairing.nextRound(i, 6, history, standings));
        }
        int[] games = new RotationSchedule(6, history).gamesPerSeat();
        for (int seat = 1; seat <= 6; seat++) {
            assertEquals(6, games[seat], "games for seat " + seat);
        }
        for (int i = 1; i < history.size(); i++) {
            Set<Integer> overlap = new java.util.HashSet<>(history.get(i).resting());
            overlap.retainAll(history.get(i - 1).resting());
            assertTrue(overlap.isEmpty(), "no back-to-back rests at round " + (i + 1));
        }
    }
}
