package com.ratedplay.booking;

import java.time.Instant;
import java.util.UUID;

public record BookingRow(UUID id, UUID sessionId, UUID playerId, BookingState state, String idempotencyKey,
                         String paymentIntentId, int amountMinor, Instant holdExpiresAt, Instant checkedInAt) {
}
