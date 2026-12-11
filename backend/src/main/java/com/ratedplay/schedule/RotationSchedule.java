package com.ratedplay.schedule;

import java.util.List;

/** An ordered list of rounds for {@code players} seats, plus fairness metrics used by tests and the UI. */
public record RotationSchedule(int players, List<Round> rounds) {

    public RotationSchedule {
        rounds = List.copyOf(rounds);
    }

    public int[] gamesPerSeat() {
        int[] games = new int[players + 1];
        for (Round r : rounds) {
            games[r.teamA().first()]++;
            games[r.teamA().second()]++;
            games[r.teamB().first()]++;
            games[r.teamB().second()]++;
        }
        return games;
    }

    public int[][] partnerCounts() {
        int[][] counts = new int[players + 1][players + 1];
        for (Round r : rounds) {
            bump(counts, r.teamA().first(), r.teamA().second());
            bump(counts, r.teamB().first(), r.teamB().second());
        }
        return counts;
    }

    public int[][] opponentCounts() {
        int[][] counts = new int[players + 1][players + 1];
        for (Round r : rounds) {
            for (int a : new int[]{r.teamA().first(), r.teamA().second()}) {
                for (int b : new int[]{r.teamB().first(), r.teamB().second()}) {
                    bump(counts, a, b);
                }
            }
        }
        return counts;
    }

    /** Longest run of consecutive rounds the seat spends on court. */
    public int longestPlayingRun(int seat) {
        int best = 0;
        int run = 0;
        for (Round r : rounds) {
            run = r.plays(seat) ? run + 1 : 0;
            best = Math.max(best, run);
        }
        return best;
    }

    /** True when the uneven player count means not everyone gets the same number of games. */
    public boolean hasUnevenRest() {
        int[] games = gamesPerSeat();
        int min = Integer.MAX_VALUE;
        int max = Integer.MIN_VALUE;
        for (int seat = 1; seat <= players; seat++) {
            min = Math.min(min, games[seat]);
            max = Math.max(max, games[seat]);
        }
        return max != min;
    }

    private static void bump(int[][] counts, int a, int b) {
        counts[a][b]++;
        counts[b][a]++;
    }
}
