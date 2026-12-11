package com.ratedplay.schedule;

/**
 * A doubles pair, identified by 1-based seat numbers. Seats are normalised so {@code first < second},
 * which makes value equality order-independent.
 */
public record Team(int first, int second) {

    public Team {
        if (first == second) {
            throw new IllegalArgumentException("A team needs two distinct players");
        }
        if (first > second) {
            int tmp = first;
            first = second;
            second = tmp;
        }
    }

    public static Team of(int a, int b) {
        return new Team(a, b);
    }

    public boolean contains(int seat) {
        return first == seat || second == seat;
    }
}
