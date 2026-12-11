package com.ratedplay.schedule;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * General single-court scheduler for 4..8 players (spec §2.4).
 *
 * <p>Uses randomised greedy construction with restarts: each round picks the (resting set, team split)
 * with the lowest incremental cost, breaking ties randomly; the cheapest full schedule over all restarts wins.
 * The search space per round is at most C(8,4) x 3 = 210 options, so even 2,000 restarts of a 12-round
 * session run in well under a second. The RNG is seeded from the request, so results are reproducible
 * (important for offline clients that recompute the same schedule).
 *
 * <p>For the canonical 6-player / 9-round session with no history, the proven-optimal table is returned.
 * Stateless and thread-safe.
 */
public final class ConstraintRotationScheduler implements RotationScheduler {

    private static final double TIE_EPSILON = 1e-9;

    private final ScheduleWeights weights;
    private final int restarts;

    public ConstraintRotationScheduler(ScheduleWeights weights, int restarts) {
        if (restarts < 1) {
            throw new IllegalArgumentException("restarts must be >= 1");
        }
        this.weights = weights;
        this.restarts = restarts;
    }

    @Override
    public RotationSchedule schedule(ScheduleRequest request) {
        if (request.history().isEmpty()
                && request.players() == OptimalSixPlayerSchedule.PLAYERS
                && request.totalRounds() == OptimalSixPlayerSchedule.ROUNDS
                && request.seatRatings() == null) {
            return OptimalSixPlayerSchedule.get();
        }

        List<int[]> fourSets = combinationsOfFour(request.players());
        Random random = new Random(seedFor(request));

        List<Round> best = null;
        double bestCost = Double.POSITIVE_INFINITY;
        for (int attempt = 0; attempt < restarts; attempt++) {
            State state = State.from(request);
            List<Round> planned = new ArrayList<>(request.history());
            double cost = 0;
            for (int index = request.history().size() + 1; index <= request.totalRounds(); index++) {
                Choice choice = chooseRound(state, fourSets, index, request, random);
                cost += choice.cost;
                state.apply(choice.round);
                planned.add(choice.round);
            }
            cost += state.terminalCost(weights);
            if (cost < bestCost) {
                bestCost = cost;
                best = planned;
            }
        }
        return new RotationSchedule(request.players(), best);
    }

    private Choice chooseRound(State state, List<int[]> fourSets, int index, ScheduleRequest request, Random random) {
        double targetGames = index * 4.0 / request.players();
        Choice best = null;
        int ties = 0;
        for (int[] four : fourSets) {
            for (Team[] split : splits(four)) {
                double cost = incrementalCost(state, four, split, targetGames, request);
                if (best == null || cost < best.cost - TIE_EPSILON) {
                    best = new Choice(toRound(index, request.players(), split), cost);
                    ties = 1;
                } else if (Math.abs(cost - best.cost) <= TIE_EPSILON) {
                    ties++;
                    if (random.nextInt(ties) == 0) { // reservoir sampling over equal-cost options
                        best = new Choice(toRound(index, request.players(), split), cost);
                    }
                }
            }
        }
        return best;
    }

    private double incrementalCost(State s, int[] four, Team[] split, double targetGames, ScheduleRequest request) {
        double cost = 0;
        boolean[] playing = new boolean[s.players + 1];
        for (int seat : four) {
            playing[seat] = true;
        }
        for (int seat = 1; seat <= s.players; seat++) {
            double gamesAfter = s.games[seat] + (playing[seat] ? 1 : 0);
            cost += weights.gamesBalance() * (gamesAfter - targetGames) * (gamesAfter - targetGames);
            if (playing[seat]) {
                if (s.playingRun[seat] >= weights.maxConsecutivePlay()) {
                    cost += weights.longPlayingRun() * (s.playingRun[seat] - weights.maxConsecutivePlay() + 1);
                }
            } else if (s.restingRun[seat] > 0) {
                cost += weights.consecutiveRest() * s.restingRun[seat];
            }
        }
        Team a = split[0];
        Team b = split[1];
        int pa = s.partner[a.first()][a.second()];
        int pb = s.partner[b.first()][b.second()];
        cost += weights.repeatedPartner() * (pa * (pa + 1) + pb * (pb + 1));
        for (int x : new int[]{a.first(), a.second()}) {
            for (int y : new int[]{b.first(), b.second()}) {
                cost += weights.repeatedOpponent() * s.opponent[x][y];
            }
        }
        if (request.seatRatings() != null && weights.ratingImbalance() > 0) {
            double[] r = request.seatRatings();
            double diff = (r[a.first()] + r[a.second()]) - (r[b.first()] + r[b.second()]);
            cost += weights.ratingImbalance() * Math.abs(diff) / 100.0;
        }
        return cost;
    }

    private static Round toRound(int index, int players, Team[] split) {
        java.util.Set<Integer> resting = new java.util.HashSet<>();
        for (int seat = 1; seat <= players; seat++) {
            if (!split[0].contains(seat) && !split[1].contains(seat)) {
                resting.add(seat);
            }
        }
        return new Round(index, resting, split[0], split[1]);
    }

    private static Team[][] splits(int[] f) {
        return new Team[][]{
                {Team.of(f[0], f[1]), Team.of(f[2], f[3])},
                {Team.of(f[0], f[2]), Team.of(f[1], f[3])},
                {Team.of(f[0], f[3]), Team.of(f[1], f[2])}
        };
    }

    private static List<int[]> combinationsOfFour(int n) {
        List<int[]> out = new ArrayList<>();
        for (int a = 1; a <= n; a++) {
            for (int b = a + 1; b <= n; b++) {
                for (int c = b + 1; c <= n; c++) {
                    for (int d = c + 1; d <= n; d++) {
                        out.add(new int[]{a, b, c, d});
                    }
                }
            }
        }
        return out;
    }

    private static long seedFor(ScheduleRequest request) {
        long seed = 31L * request.players() + request.totalRounds();
        for (Round r : request.history()) {
            seed = 31 * seed + r.hashCode();
        }
        return seed;
    }

    private record Choice(Round round, double cost) {
    }

    /** Mutable counters for one construction attempt. */
    private static final class State {
        final int players;
        final int[] games;
        final int[] playingRun;
        final int[] restingRun;
        final int[][] partner;
        final int[][] opponent;

        private State(int players) {
            this.players = players;
            this.games = new int[players + 1];
            this.playingRun = new int[players + 1];
            this.restingRun = new int[players + 1];
            this.partner = new int[players + 1][players + 1];
            this.opponent = new int[players + 1][players + 1];
        }

        static State from(ScheduleRequest request) {
            State s = new State(request.players());
            request.history().forEach(s::apply);
            return s;
        }

        void apply(Round r) {
            for (int seat = 1; seat <= players; seat++) {
                if (r.plays(seat)) {
                    games[seat]++;
                    playingRun[seat]++;
                    restingRun[seat] = 0;
                } else {
                    restingRun[seat]++;
                    playingRun[seat] = 0;
                }
            }
            link(partner, r.teamA().first(), r.teamA().second());
            link(partner, r.teamB().first(), r.teamB().second());
            for (int x : new int[]{r.teamA().first(), r.teamA().second()}) {
                for (int y : new int[]{r.teamB().first(), r.teamB().second()}) {
                    link(opponent, x, y);
                }
            }
        }

        /** Penalises pairs that never partnered and leftover spread in games played. */
        double terminalCost(ScheduleWeights w) {
            int min = Integer.MAX_VALUE;
            int max = Integer.MIN_VALUE;
            int neverPartnered = 0;
            for (int a = 1; a <= players; a++) {
                min = Math.min(min, games[a]);
                max = Math.max(max, games[a]);
                for (int b = a + 1; b <= players; b++) {
                    if (partner[a][b] == 0) {
                        neverPartnered++;
                    }
                }
            }
            return w.gamesBalance() * (max - min) + w.repeatedPartner() * 0.5 * neverPartnered;
        }

        private static void link(int[][] m, int a, int b) {
            m[a][b]++;
            m[b][a]++;
        }
    }
}
