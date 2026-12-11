package com.ratedplay.rating.app;

import com.ratedplay.rating.engine.Band;
import com.ratedplay.rating.engine.RatingState;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RatingProgressionTest {

    private static final Instant T0 = Instant.parse("2026-12-01T21:00:00Z");
    private final RatingProgression progression = new RatingProgression(2, Duration.ofDays(30));
    private final UUID id = UUID.randomUUID();

    @Test
    void promotesAfterTwoConsecutiveSessionsAboveCeilingWithThirtyDayFloor() {
        StoredRating start = new StoredRating(id, 1590, 80, 0.06, 50, 1590, 1400.0, null, 0, T0);

        RatingProgression.Next first = progression.next(start, state(1605, T0), null, T0);
        assertEquals(1, first.rating().ceilingStreak());
        assertTrue(first.promotedTo() == null, "one session is not enough");

        Instant t1 = T0.plus(7, ChronoUnit.DAYS);
        RatingProgression.Next second = progression.next(first.rating(), state(1612, t1), 1605.0, t1);
        assertEquals(Band.B, second.promotedTo());
        assertEquals(1600.0, second.rating().promotionFloor(), 0.0);
        assertEquals(t1.plus(30, ChronoUnit.DAYS), second.rating().promotionFloorUntil());
        assertEquals(0, second.rating().ceilingStreak());
        assertEquals(1612.0, second.rating().peak90d(), 0.0);
    }

    @Test
    void streakResetsWhenPlayerDropsBack() {
        StoredRating start = new StoredRating(id, 1590, 80, 0.06, 50, 1590, 1400.0, null, 1, T0);
        RatingProgression.Next next = progression.next(start, state(1580, T0), null, T0);
        assertEquals(0, next.rating().ceilingStreak());
    }

    @Test
    void stickyFloorBlocksRelegationUntilItLapses() {
        Instant until = T0.plus(30, ChronoUnit.DAYS);
        StoredRating promoted = new StoredRating(id, 1610, 80, 0.06, 50, 1612, 1600.0, until, 0, T0);
        RatingProgression.Next during = progression.next(promoted, state(1560, T0.plus(5, ChronoUnit.DAYS)), null,
                T0.plus(5, ChronoUnit.DAYS));
        assertEquals(1600.0, during.rating().promotionFloor(), 0.0);
        assertEquals(until, during.rating().promotionFloorUntil());

        Instant later = until.plus(1, ChronoUnit.DAYS);
        RatingProgression.Next after = progression.next(during.rating(), state(1550, later), null, later);
        assertEquals(1400.0, after.rating().promotionFloor(), 0.0);
        assertTrue(after.rating().promotionFloorUntil() == null, "sticky window cleared");
    }

    @Test
    void peakKeepsHistoricalHighWithinWindow() {
        StoredRating start = new StoredRating(id, 1700, 80, 0.06, 50, 1700, null, null, 0, T0);
        RatingProgression.Next next = progression.next(start, state(1650, T0), 1720.0, T0);
        assertEquals(1720.0, next.rating().peak90d(), 0.0);
    }

    private static RatingState state(double rating, Instant at) {
        return new RatingState(rating, 75, 0.06, 56, at);
    }
}
