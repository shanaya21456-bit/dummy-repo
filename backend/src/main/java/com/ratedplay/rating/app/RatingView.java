package com.ratedplay.rating.app;

import java.util.UUID;

/**
 * What users see (spec §3.1): an Elo-like number and a friendly confidence %, never sigma.
 * {@code eligibilityRating} is the max of current, 90-day peak and any active promotion floor.
 */
public record RatingView(UUID playerId, String sport, int rating, int confidencePercent, int gamesPlayed,
                         boolean provisional, boolean rusty, String band, String bandLabel, int pointsToNextBand,
                         double currentRaw, double peak90d, Double activeFloor) {
}
