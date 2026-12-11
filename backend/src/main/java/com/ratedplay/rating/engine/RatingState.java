package com.ratedplay.rating.engine;

import java.time.Instant;

/**
 * A player's rating for one sport, in display (Elo-like) units.
 *
 * @param rating       displayed rating, centred on 1500
 * @param deviation    Glicko RD, 30..350; higher means less confidence
 * @param volatility   Glicko-2 sigma; never shown to users
 * @param gamesPlayed  rated games so far
 * @param lastPlayedAt end of the last rated session, null for a brand-new player
 */
public record RatingState(double rating, double deviation, double volatility, int gamesPlayed, Instant lastPlayedAt) {

    public RatingState {
        if (deviation <= 0 || volatility <= 0) {
            throw new IllegalArgumentException("deviation and volatility must be positive");
        }
        if (gamesPlayed < 0) {
            throw new IllegalArgumentException("gamesPlayed must be >= 0");
        }
    }

    public static RatingState seed(double rating, double deviation, double volatility) {
        return new RatingState(rating, deviation, volatility, 0, null);
    }
}
