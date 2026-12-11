package com.ratedplay.rating.engine;

import com.ratedplay.booking.CancellationPolicy;
import com.ratedplay.onboarding.LevelQuestionnaire;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PoliciesTest {

    @Test
    void bandsAndDistanceToNext() {
        assertEquals(Band.C, Band.of(1400));
        assertEquals(Band.B, Band.of(1600));
        assertEquals(Band.E, Band.of(900));
        assertEquals(28, Band.pointsToNextBand(1572));
        assertEquals(0, Band.pointsToNextBand(2300));
    }

    @Test
    void eligibilityUsesPeakForUpperBoundAndOverlap() {
        EligibilityPolicy policy = new EligibilityPolicy(50);
        assertTrue(policy.isEligible(1640, 1640, null, 1400, 1600), "within upper overlap");
        assertTrue(!policy.isEligible(1520, 1700, null, 1400, 1600), "90-day peak blocks sandbagging");
        assertTrue(policy.isEligible(1520, 1520, 1600.0, 1400, 1600), "floor 1600 is inside the 1650 overlap");
        assertTrue(!policy.isEligible(1340, 1340, null, 1400, 1600), "below lower overlap");
    }

    @Test
    void cancellationWindows() {
        CancellationPolicy p = CancellationPolicy.standard();
        Instant start = Instant.parse("2026-12-20T19:00:00Z");
        assertEquals(CancellationPolicy.Outcome.FULL_REFUND, p.evaluate(start.minus(25, ChronoUnit.HOURS), start));
        assertEquals(CancellationPolicy.Outcome.CREDIT, p.evaluate(start.minus(10, ChronoUnit.HOURS), start));
        assertEquals(CancellationPolicy.Outcome.NO_REFUND, p.evaluate(start.minus(2, ChronoUnit.HOURS), start));
    }

    @Test
    void questionnaireSeedsWithinRange() {
        LevelQuestionnaire q = new LevelQuestionnaire();
        LevelQuestionnaire.Seed beginner = q.seed(new LevelQuestionnaire.Answers(
                LevelQuestionnaire.YearsPlaying.UNDER_1, LevelQuestionnaire.LeagueLevel.NONE, false,
                LevelQuestionnaire.Formation.SIDE_BY_SIDE, false, LevelQuestionnaire.WinRate.UNDER_30));
        LevelQuestionnaire.Seed strong = q.seed(new LevelQuestionnaire.Answers(
                LevelQuestionnaire.YearsPlaying.OVER_10, LevelQuestionnaire.LeagueLevel.NATIONAL, true,
                LevelQuestionnaire.Formation.ROTATIONAL, true, LevelQuestionnaire.WinRate.OVER_70));
        assertEquals(1040.0, beginner.rating(), 0.0);
        assertEquals(2000.0, strong.rating(), 0.0);
        assertEquals(300.0, beginner.deviation(), 0.0);
    }
}
