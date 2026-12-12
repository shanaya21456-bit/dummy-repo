package com.ratedplay.discovery;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Discovery card (spec §4.2). */
public record SessionCard(UUID sessionId, UUID venueId, String venueName, String courtLabel, Instant startsAt,
                          Instant endsAt, String band, double bandMin, double bandMax, String mode, int priceMinor,
                          String currency, int capacity, int spotsLeft, UUID hostId, List<RosterEntry> roster,
                          boolean eligible, String status, UUID clubId, String clubName) {

    public record RosterEntry(UUID playerId, String displayName, int rating, boolean provisional) {
    }

    public SessionCard withEligible(boolean value) {
        return new SessionCard(sessionId, venueId, venueName, courtLabel, startsAt, endsAt, band, bandMin, bandMax,
                mode, priceMinor, currency, capacity, spotsLeft, hostId, roster, value, status, clubId, clubName);
    }
}
