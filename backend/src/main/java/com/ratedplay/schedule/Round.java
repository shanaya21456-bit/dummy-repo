package com.ratedplay.schedule;

import java.util.Set;
import java.util.TreeSet;

/** One round on one court: four seats play, the rest sit out. {@code index} is 1-based. */
public record Round(int index, Set<Integer> resting, Team teamA, Team teamB) {

    public Round {
        resting = Set.copyOf(new TreeSet<>(resting));
        if (teamA.contains(teamB.first()) || teamA.contains(teamB.second())) {
            throw new IllegalArgumentException("Teams in round " + index + " overlap");
        }
        for (int seat : resting) {
            if (teamA.contains(seat) || teamB.contains(seat)) {
                throw new IllegalArgumentException("Seat " + seat + " both rests and plays in round " + index);
            }
        }
    }

    public boolean plays(int seat) {
        return teamA.contains(seat) || teamB.contains(seat);
    }
}
