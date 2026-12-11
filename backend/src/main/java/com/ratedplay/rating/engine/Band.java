package com.ratedplay.rating.engine;

/** Rating bands from spec §3.2. Lower bound inclusive, upper bound exclusive. */
public enum Band {
    E("Newcomer", Double.NEGATIVE_INFINITY, 1200),
    D("Social", 1200, 1400),
    C("Intermediate", 1400, 1600),
    B("Advanced", 1600, 1800),
    A("Competitive", 1800, 2000),
    OPEN("Elite", 2000, Double.POSITIVE_INFINITY);

    private final String label;
    private final double min;
    private final double max;

    Band(String label, double min, double max) {
        this.label = label;
        this.min = min;
        this.max = max;
    }

    public String label() {
        return label;
    }

    public double min() {
        return min;
    }

    public double max() {
        return max;
    }

    /** Storable lower bound (the open-ended bottom band is stored as 0). */
    public double floorValue() {
        return Double.isInfinite(min) ? 0 : min;
    }

    public static Band of(double rating) {
        for (Band band : values()) {
            if (rating >= band.min && rating < band.max) {
                return band;
            }
        }
        throw new IllegalStateException("Unreachable: no band for " + rating);
    }

    /** Points to the next band's floor, or 0 at the top band. */
    public static int pointsToNextBand(double rating) {
        Band band = of(rating);
        return band == OPEN ? 0 : (int) Math.ceil(band.max - rating);
    }
}
