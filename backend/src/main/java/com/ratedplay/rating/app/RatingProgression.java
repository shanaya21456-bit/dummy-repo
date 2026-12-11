package com.ratedplay.rating.app;

import com.ratedplay.rating.engine.Band;
import com.ratedplay.rating.engine.RatingState;

import java.time.Duration;
import java.time.Instant;

/**
 * Turns a post-session {@link RatingState} into the next stored row, applying the 90-day peak and sticky
 * promotion (spec §3.10). Pure, so live application and history replay share it exactly.
 */
public final class RatingProgression {

    public record Next(StoredRating rating, Band promotedTo) {
    }

    private final int streakSessions;
    private final Duration floorDuration;

    public RatingProgression(int streakSessions, Duration floorDuration) {
        this.streakSessions = streakSessions;
        this.floorDuration = floorDuration;
    }

    /**
     * {@code promotionFloor} always holds the floor of the player's <i>official</i> band; {@code promotionFloorUntil}
     * marks the sticky window after a promotion during which it also counts for eligibility.
     *
     * @param peakInWindow highest post-session rating in the last 90 days before this session, or null
     */
    public Next next(StoredRating prev, RatingState after, Double peakInWindow, Instant at) {
        double peak = peakInWindow == null ? after.rating() : Math.max(peakInWindow, after.rating());

        Band official = prev.promotionFloor() == null ? Band.of(prev.rating()) : Band.of(prev.promotionFloor());
        boolean sticky = prev.promotionFloorUntil() != null && prev.promotionFloorUntil().isAfter(at);
        Instant until = sticky ? prev.promotionFloorUntil() : null;
        Band reached = Band.of(after.rating());
        Band promoted = null;
        int streak;

        if (reached.ordinal() > official.ordinal()) {
            streak = prev.ceilingStreak() + 1;
            if (streak >= streakSessions) {
                official = reached;
                promoted = reached;
                until = at.plus(floorDuration);
                streak = 0;
            }
        } else {
            streak = 0;
            if (!sticky && reached.ordinal() < official.ordinal()) {
                official = reached; // relegation is immediate once the sticky window has lapsed
            }
        }

        StoredRating next = new StoredRating(prev.playerId(), after.rating(), after.deviation(), after.volatility(),
                after.gamesPlayed(), peak, official.floorValue(), until, streak, after.lastPlayedAt());
        return new Next(next, promoted);
    }
}
