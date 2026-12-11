package com.ratedplay.rating.engine;

/**
 * Who may join a session (spec §3.2, §3.10). Eligibility uses the highest of current rating,
 * 90-day peak and any promotion floor, so a player cannot tank their way into a lower band.
 */
public final class EligibilityPolicy {

    private final double overlap;

    public EligibilityPolicy(double overlap) {
        if (overlap < 0) {
            throw new IllegalArgumentException("overlap must be >= 0");
        }
        this.overlap = overlap;
    }

    public double eligibilityRating(double current, double peak90d, Double promotionFloor) {
        double r = Math.max(current, peak90d);
        return promotionFloor == null ? r : Math.max(r, promotionFloor);
    }

    /**
     * Sandbagging only matters from above, so the upper bound uses the eligibility rating; the lower bound uses
     * the current rating so a player who is genuinely dropping can still find a game at their level.
     */
    public boolean isEligible(double current, double peak90d, Double promotionFloor, double bandMin, double bandMax) {
        double upperCheck = eligibilityRating(current, peak90d, promotionFloor);
        return upperCheck < bandMax + overlap && current >= bandMin - overlap;
    }
}
