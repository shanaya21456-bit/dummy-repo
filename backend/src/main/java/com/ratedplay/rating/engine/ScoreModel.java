package com.ratedplay.rating.engine;

/** Margin-aware actual score, spec §3.5: S = w*W + (1-w) * own/(own+opp). */
public final class ScoreModel {

    private final double winWeight;

    public ScoreModel(double winWeight) {
        this.winWeight = winWeight;
    }

    public double actualScore(int own, int opponent) {
        if (own < 0 || opponent < 0 || own == opponent) {
            throw new IllegalArgumentException("Scores must be non-negative and not tied: " + own + "-" + opponent);
        }
        double win = own > opponent ? 1.0 : 0.0;
        double share = (double) own / (own + opponent);
        return winWeight * win + (1 - winWeight) * share;
    }
}
