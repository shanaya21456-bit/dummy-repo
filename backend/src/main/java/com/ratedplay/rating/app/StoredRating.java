package com.ratedplay.rating.app;

import com.ratedplay.rating.engine.RatingState;

import java.time.Instant;
import java.util.UUID;

/** Row of {@code player_ratings}. */
public record StoredRating(UUID playerId, double rating, double deviation, double volatility, int gamesPlayed,
                           double peak90d, Double promotionFloor, Instant promotionFloorUntil, int ceilingStreak,
                           Instant lastPlayedAt) {

    public RatingState toState() {
        return new RatingState(rating, deviation, volatility, gamesPlayed, lastPlayedAt);
    }

    /** Official band membership (sticky after promotion); falls back to the raw rating for legacy rows. */
    public com.ratedplay.rating.engine.Band officialBand() {
        return com.ratedplay.rating.engine.Band.of(promotionFloor == null ? rating : promotionFloor);
    }

    /** Floor only counts for eligibility while the post-promotion sticky window is in force. */
    public Double activeFloor(Instant now) {
        return promotionFloorUntil != null && promotionFloorUntil.isAfter(now) ? promotionFloor : null;
    }
}
