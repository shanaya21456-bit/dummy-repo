package com.ratedplay.growth;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class GrowthDomainTest {

    @Test
    void seasonPullsRating25PercentTowardMean() {
        assertEquals(1425, GrowthDomain.seasonEndRating(1400), 0.001);
        assertEquals(1575, GrowthDomain.seasonEndRating(1600), 0.001);
        assertEquals(1500, GrowthDomain.seasonEndRating(1500), 0.001);
    }

    @Test
    void seasonWindowIsTwelveWeeks() {
        Instant[] w = GrowthDomain.seasonWindow(Instant.parse("2026-03-02T10:00:00Z"));
        assertEquals(84, Duration.between(w[0], w[1]).toDays());
        assertTrue(!w[0].isAfter(Instant.parse("2026-03-02T10:00:00Z")));
    }

    @Test
    void badgesAwardedFromStats() {
        var stats = new GrowthDomain.PlayerStats(50, 9, 9, 10, 1, 20, 0);
        assertEquals(List.of("FIRST_50", "GIANT_KILLER", "IRON_LUNG", "CHEMISTRY"),
                GrowthDomain.badges(stats));
    }

    @Test
    void streakCountsConsecutiveWeeksOnly() {
        assertEquals(3, GrowthDomain.streakWeeks(List.of(
                LocalDate.of(2026, 1, 5), LocalDate.of(2026, 1, 12), LocalDate.of(2026, 1, 19),
                LocalDate.of(2026, 2, 2))));
        assertEquals(1, GrowthDomain.streakWeeks(List.of(LocalDate.of(2026, 1, 5))));
    }

    @Test
    void reliabilityPenalisesNoShowsAndLateCancellations() {
        assertEquals(100, GrowthDomain.reliability(0, 0));
        assertEquals(75, GrowthDomain.reliability(2, 1));
        assertTrue(GrowthDomain.losesEarlyBooking(3));
        assertFalse(GrowthDomain.losesEarlyBooking(2));
    }

    @Test
    void sandbaggingFlagsPointsDropAndBandDomination() {
        assertEquals("POINTS_DROP_WITH_LOSSES", GrowthDomain.sandbaggingFlag(21, 12, 0.2, 6));
        assertEquals("DOMINATING_BAND_TOP", GrowthDomain.sandbaggingFlag(21, 21, 0.9, 12));
        assertNull(GrowthDomain.sandbaggingFlag(21, 20, 0.5, 12));
    }

    @Test
    void packIsFifteenPercentOffAndWalletSumsLedger() {
        assertEquals(9350, GrowthDomain.packPrice(1100));
        assertEquals(500, GrowthDomain.walletBalance(List.of(1000, -500)));
        assertTrue(GrowthDomain.freeCancellation(true));
        assertTrue(GrowthDomain.guestPassAvailable(true, 0));
        assertFalse(GrowthDomain.guestPassAvailable(true, 1));
    }

    @Test
    void leagueStandingsSortByWinsThenPointDifference() {
        var entries = List.of(
                new GrowthDomain.LeagueEntry("a", 2, 3, 100, 90),
                new GrowthDomain.LeagueEntry("b", 2, 3, 100, 80),
                new GrowthDomain.LeagueEntry("c", 3, 3, 80, 90));
        assertEquals(List.of("c", "b", "a"),
                GrowthDomain.leagueStandings(entries).stream().map(GrowthDomain.LeagueEntry::playerId).toList());
    }

    @Test
    void payoutShareAndUtilisation() {
        assertEquals(1000, GrowthDomain.hostPayoutMinor(10000, 1000));
        assertEquals(0.5, GrowthDomain.utilisation(6, 2, 6), 0.001);
        assertEquals(0.5, GrowthDomain.offPeakFillRate(4, 2), 0.001);
    }

    @Test
    void verificationValidityAndFormats() {
        assertTrue(GrowthDomain.verificationValid(false, Instant.parse("2026-12-31T00:00:00Z"),
                Instant.parse("2026-12-01T00:00:00Z")));
        assertFalse(GrowthDomain.verificationValid(true, Instant.parse("2026-12-31T00:00:00Z"),
                Instant.parse("2026-12-01T00:00:00Z")));
        assertEquals(6, GrowthDomain.roundsForDuration(Duration.ofMinutes(90)));
        assertEquals(9, GrowthDomain.roundsForDuration(Duration.ofMinutes(120)));
        assertEquals(14, GrowthDomain.roundsForDuration(Duration.ofMinutes(180)));
        assertEquals(0, GrowthDomain.nextCourt(0, true, 2));
        assertEquals(1, GrowthDomain.nextCourt(0, false, 2));
        assertEquals("mvp", GrowthDomain.sessionMvp(Map.of("a", 1.0, "mvp", 5.0)));
    }
}
