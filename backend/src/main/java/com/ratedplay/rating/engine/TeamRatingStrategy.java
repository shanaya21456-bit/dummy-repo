package com.ratedplay.rating.engine;

/** Combines two partner ratings into one team rating (spec §3.3). */
public interface TeamRatingStrategy {

    double teamRating(double a, double b);

    String name();

    /** Naive mean. Launch default. */
    TeamRatingStrategy AVERAGE = new TeamRatingStrategy() {
        @Override
        public double teamRating(double a, double b) {
            return (a + b) / 2.0;
        }

        @Override
        public String name() {
            return "AVERAGE";
        }
    };

    /** Opponents target the weaker player, so the team skews toward them: 0.40 x stronger + 0.60 x weaker. */
    static TeamRatingStrategy weakerWeighted(double weakerWeight) {
        if (weakerWeight < 0.5 || weakerWeight > 1) {
            throw new IllegalArgumentException("weakerWeight must be within [0.5, 1]");
        }
        return new TeamRatingStrategy() {
            @Override
            public double teamRating(double a, double b) {
                return weakerWeight * Math.min(a, b) + (1 - weakerWeight) * Math.max(a, b);
            }

            @Override
            public String name() {
                return "WEAKER_WEIGHTED_" + weakerWeight;
            }
        };
    }
}
