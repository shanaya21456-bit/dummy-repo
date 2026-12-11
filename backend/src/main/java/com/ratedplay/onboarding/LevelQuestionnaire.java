package com.ratedplay.onboarding;

/**
 * Maps the six behavioural answers (spec §3.8) to a seed rating. Deliberately conservative:
 * the seed starts with a high deviation so the first sessions move it fast.
 */
public final class LevelQuestionnaire {

    public enum YearsPlaying { UNDER_1, ONE_TO_3, THREE_TO_10, OVER_10 }
    public enum LeagueLevel { NONE, SOCIAL_LEAGUE, LOWER_DIVISION, UPPER_DIVISION, NATIONAL }
    public enum Formation { SIDE_BY_SIDE, MIXED, ROTATIONAL }
    public enum WinRate { UNDER_30, THIRTY_TO_50, FIFTY_TO_70, OVER_70 }

    public record Answers(YearsPlaying years, LeagueLevel league, boolean consistentBackhandClear,
                          Formation formation, boolean recentTournament, WinRate winRate) {
        public Answers {
            java.util.Objects.requireNonNull(years, "years");
            java.util.Objects.requireNonNull(league, "league");
            java.util.Objects.requireNonNull(formation, "formation");
            java.util.Objects.requireNonNull(winRate, "winRate");
        }
    }

    public record Seed(double rating, double deviation) {
    }

    private static final double BASE = 1100;
    private static final double FLOOR = 1000;
    private static final double CEILING = 2000;
    private static final double SEED_DEVIATION = 300;

    public Seed seed(Answers a) {
        double r = BASE;
        r += switch (a.years()) {
            case UNDER_1 -> 0;
            case ONE_TO_3 -> 120;
            case THREE_TO_10 -> 220;
            case OVER_10 -> 280;
        };
        r += switch (a.league()) {
            case NONE -> 0;
            case SOCIAL_LEAGUE -> 80;
            case LOWER_DIVISION -> 180;
            case UPPER_DIVISION -> 300;
            case NATIONAL -> 450;
        };
        r += a.consistentBackhandClear() ? 120 : 0;
        r += switch (a.formation()) {
            case SIDE_BY_SIDE -> 0;
            case MIXED -> 40;
            case ROTATIONAL -> 90;
        };
        r += a.recentTournament() ? 60 : 0;
        r += switch (a.winRate()) {
            case UNDER_30 -> -60;
            case THIRTY_TO_50 -> 0;
            case FIFTY_TO_70 -> 40;
            case OVER_70 -> 80;
        };
        return new Seed(Math.max(FLOOR, Math.min(CEILING, r)), SEED_DEVIATION);
    }
}
