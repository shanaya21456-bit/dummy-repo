package com.ratedplay.outbox;

import java.time.Instant;
import java.util.UUID;

/** Integration event payloads. Additive changes only; consumers must ignore unknown fields. */
public final class Events {

    private Events() {
    }

    public record SessionStarted(UUID sessionId, Instant at) {
    }

    public record SessionCompleted(UUID sessionId, String sport, Instant completedAt) {
    }

    public record BookingConfirmed(UUID bookingId, UUID sessionId, UUID playerId) {
    }

    public record BookingCancelled(UUID bookingId, UUID sessionId, UUID playerId, String outcome,
                                   String paymentIntentId, long amountMinor) {
    }

    public record WaitlistSeatOffered(UUID bookingId, UUID sessionId, UUID playerId, Instant offerExpiresAt) {
    }

    public record RatingsUpdated(UUID sessionId, String sport, String algorithmVersion) {
    }

    public record PlayerPromoted(UUID playerId, String sport, String band) {
    }

    public static final String SESSION_STARTED = "SessionStarted";
    public static final String SESSION_COMPLETED = "SessionCompleted";
    public static final String BOOKING_CONFIRMED = "BookingConfirmed";
    public static final String BOOKING_CANCELLED = "BookingCancelled";
    public static final String WAITLIST_SEAT_OFFERED = "WaitlistSeatOffered";
    public static final String RATINGS_UPDATED = "RatingsUpdated";
    public static final String PLAYER_PROMOTED = "PlayerPromoted";
}
