package com.ratedplay.session;

import java.time.Instant;
import java.util.UUID;

public record SessionRow(UUID id, String sport, UUID venueId, String courtLabel, UUID hostId, String city,
                         Instant startsAt, Instant endsAt, double bandMin, double bandMax, SessionMode mode,
                         int capacity, int totalRounds, int priceMinor, String currency, int bookedCount,
                         SessionStatus status, long version, Instant completedAt, UUID clubId) {

    public int spotsLeft() {
        return capacity - bookedCount;
    }
}
