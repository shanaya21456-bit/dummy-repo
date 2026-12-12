package com.ratedplay.growth;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Pure domain rules for roadmap Phases 2-4 (spec §5, §4.5-4.9, §8). No Spring, no I/O:
 * the same rules are mirrored in {@code app/src/growth/index.ts} and covered by unit tests.
 */
public final class GrowthDomain {

    private GrowthDomain() {
    }

    // ---- Seasons (§5) ----

    /** Season end: ratings pull 25% toward the mean (1500), never erasing progress outright. */
    public static double seasonEndRating(double rating) {
        return rating + 0.25 * (1500 - rating);
    }

    /** 12-week seasons anchored on Mondays; returns [start, end) for the season containing {@code at}. */
    public static Instant[] seasonWindow(Instant at) {
        LocalDate monday = LocalDate.of(2026, 1, 5);
        LocalDate day = LocalDate.ofInstant(at, ZoneOffset.UTC);
        long days = java.time.temporal.ChronoUnit.DAYS.between(monday, day);
        long seasonIndex = Math.floorDiv(days, 84);
        LocalDate start = monday.plusDays(seasonIndex * 84);
        return new Instant[]{start.atStartOfDay().toInstant(ZoneOffset.UTC),
                start.plusDays(84).atStartOfDay().toInstant(ZoneOffset.UTC)};
    }

    // ---- Badges & streaks (§5) ----

    public record PlayerStats(int sessionsPlayed, int roundsPlayed, int roundsAvailable,
                              int winsWithTopPartner, int giantKillerWins, int sessionsWon, int weeksPlayed) {
    }

    /** Badges earned from a player's aggregate stats (names are the public badge ids). */
    public static List<String> badges(PlayerStats s) {
        List<String> out = new ArrayList<>();
        if (s.sessionsPlayed() >= 50) out.add("FIRST_50");
        if (s.giantKillerWins() > 0) out.add("GIANT_KILLER");
        if (s.roundsAvailable() > 0 && s.roundsPlayed() >= s.roundsAvailable()) out.add("IRON_LUNG");
        if (s.winsWithTopPartner() >= 10) out.add("CHEMISTRY");
        return out;
    }

    /** Consecutive weeks played from a sorted set of week-start dates; a missed week breaks it. */
    public static int streakWeeks(List<LocalDate> weekStarts) {
        if (weekStarts.isEmpty()) return 0;
        List<LocalDate> weeks = weekStarts.stream().distinct().sorted().toList();
        int streak = 1, best = 1;
        for (int i = 1; i < weeks.size(); i++) {
            streak = weeks.get(i).equals(weeks.get(i - 1).plusWeeks(1)) ? streak + 1 : 1;
            best = Math.max(best, streak);
        }
        return best;
    }

    // ---- Teammate ratings / reliability (§4.5-4.7, §4.10) ----

    /** Reliability from attendance: 100 minus 10 per no-show, minus 5 per late cancellation, floored at 0. */
    public static int reliability(int noShows, int lateCancellations) {
        return Math.max(0, 100 - 10 * noShows - 5 * lateCancellations);
    }

    /** Soft penalty: repeat no-shows lose early-booking access (3+ no-shows in 90 days). */
    public static boolean losesEarlyBooking(int noShows90d) {
        return noShows90d >= 3;
    }

    /** Session MVP: best aggregate point differential above expectation (higher is better). */
    public static String sessionMvp(Map<String, Double> pointDifferentialAboveExpectation) {
        return pointDifferentialAboveExpectation.entrySet().stream()
                .max(Comparator.comparingDouble(Map.Entry::getValue))
                .map(Map.Entry::getKey).orElse(null);
    }

    // ---- Anti-sandbagging (§3.10) ----

    /**
     * Flags a player when their points-per-game in the last sessions sit far below their historical
     * mean while losses cluster, or when their win rate at the top of a band exceeds 85% over 10+
     * sessions. Returns a reason code, or null when nothing looks suspicious.
     */
    public static String sandbaggingFlag(double historicalPointsPerGame, double recentPointsPerGame,
                                         double recentWinRate, int recentSessions) {
        if (recentSessions >= 5 && recentPointsPerGame < historicalPointsPerGame * 0.7
                && recentWinRate < 0.35) {
            return "POINTS_DROP_WITH_LOSSES";
        }
        if (recentSessions >= 10 && recentWinRate > 0.85) {
            return "DOMINATING_BAND_TOP";
        }
        return null;
    }

    // ---- Wallet / packs / premium (§4.3, §8) ----

    /** 10-session pack at 15% off the single-seat price. */
    public static int packPrice(int singleSeatPriceMinor) {
        return (int) Math.round(singleSeatPriceMinor * 10 * 0.85);
    }

    /** Wallet balance: credits minus debits (credit_ledger amounts, minor units). */
    public static int walletBalance(List<Integer> creditLedgerAmounts) {
        return creditLedgerAmounts.stream().mapToInt(Integer::intValue).sum();
    }

    /** Premium free-cancellation: premium members cancel free regardless of the window. */
    public static boolean freeCancellation(boolean premiumActive) {
        return premiumActive;
    }

    /** Priority waitlist: premium members are offered seats before non-members (sort key). */
    public static int waitlistPriority(boolean premiumActive, Instant joinedAt) {
        return premiumActive ? 0 : 1;
    }

    /** Monthly guest pass: one free guest seat per calendar month while premium is active. */
    public static boolean guestPassAvailable(boolean premiumActive, int guestPassesUsedThisMonth) {
        return premiumActive && guestPassesUsedThisMonth < 1;
    }

    // ---- Leagues (§8) ----

    public record LeagueEntry(String playerId, int wins, int played, int pointsFor, int pointsAgainst) {
        public int pointDifference() {
            return pointsFor - pointsAgainst;
        }
    }

    /** 8-week band-league standings: wins, then point difference, then points scored. */
    public static List<LeagueEntry> leagueStandings(List<LeagueEntry> entries) {
        return entries.stream()
                .sorted(Comparator.comparingInt(LeagueEntry::wins).reversed()
                        .thenComparing(Comparator.comparingInt(LeagueEntry::pointDifference).reversed())
                        .thenComparing(Comparator.comparingInt(LeagueEntry::pointsFor).reversed()))
                .toList();
    }

    // ---- Stripe Connect / payouts (§8) ----

    /** Verified Host revenue share: host keeps shareBp basis points of the session take. */
    public static long hostPayoutMinor(long sessionRevenueMinor, int revenueShareBasisPoints) {
        return sessionRevenueMinor * revenueShareBasisPoints / 10_000;
    }

    // ---- Venue analytics (§4.9) ----

    /** Utilisation: booked seat-hours as a fraction of available court-hours (0..1). */
    public static double utilisation(int bookedSeatHours, int availableCourtHours, int seatsPerCourt) {
        if (availableCourtHours <= 0 || seatsPerCourt <= 0) return 0;
        return Math.min(1, (double) bookedSeatHours / (availableCourtHours * seatsPerCourt));
    }

    /** Off-peak fill: fraction of off-peak sessions that reached at least 4 players. */
    public static double offPeakFillRate(int offPeakSessions, int filledOffPeakSessions) {
        return offPeakSessions == 0 ? 0 : (double) filledOffPeakSessions / offPeakSessions;
    }

    // ---- Rating verification (§8 long game) ----

    /** A verification is valid while the rating is not provisional and the token has not expired. */
    public static boolean verificationValid(boolean provisional, Instant expiresAt, Instant now) {
        return !provisional && expiresAt != null && expiresAt.isAfter(now);
    }

    /** Multi-court: winners move up a court, losers move down (promotion/relegation between rounds). */
    public static int nextCourt(int courtIndex, boolean won, int courtCount) {
        return Math.min(Math.max(0, courtIndex + (won ? -1 : 1)), courtCount - 1);
    }

    /** Session duration variants (spec §2.4): rounds scale with the format. */
    public static int roundsForDuration(Duration duration) {
        if (duration.toMinutes() <= 90) return 6;
        if (duration.toMinutes() >= 180) return 14;
        return 9;
    }
}
