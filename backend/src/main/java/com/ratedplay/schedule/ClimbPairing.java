package com.ratedplay.schedule;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * "Climb" (Mexicano) mode, spec §2.3: each round is generated from live standings.
 * Rest is assigned first (fewest rests so far, then most games), then the four players on court are
 * ordered by standing and paired 1st+4th vs 2nd+3rd.
 */
public final class ClimbPairing {

    private ClimbPairing() {
    }

    /**
     * @param index      1-based index of the round to create
     * @param players    seats on court
     * @param history    rounds already played
     * @param standings  seats ordered best-to-worst by current session standing (must contain every seat)
     */
    public static Round nextRound(int index, int players, List<Round> history, List<Integer> standings) {
        if (standings.size() != players || new HashSet<>(standings).size() != players) {
            throw new IllegalArgumentException("standings must list every seat exactly once");
        }
        int[] rests = new int[players + 1];
        int[] games = new int[players + 1];
        Set<Integer> restedLastRound = history.isEmpty() ? Set.of() : history.get(history.size() - 1).resting();
        for (Round r : history) {
            for (int seat = 1; seat <= players; seat++) {
                if (r.plays(seat)) {
                    games[seat]++;
                } else {
                    rests[seat]++;
                }
            }
        }

        int restCount = players - 4;
        List<Integer> restOrder = new ArrayList<>(standings);
        restOrder.sort(Comparator
                .comparingInt((Integer s) -> restedLastRound.contains(s) ? 1 : 0)
                .thenComparingInt(s -> rests[s])
                .thenComparingInt(s -> -games[s])
                .thenComparingInt(standings::indexOf));
        Set<Integer> resting = new HashSet<>(restOrder.subList(0, restCount));

        List<Integer> onCourt = standings.stream().filter(s -> !resting.contains(s)).toList();
        return new Round(index, resting,
                Team.of(onCourt.get(0), onCourt.get(3)),
                Team.of(onCourt.get(1), onCourt.get(2)));
    }
}
