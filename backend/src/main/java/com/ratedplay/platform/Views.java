package com.ratedplay.platform;

import com.ratedplay.discovery.SessionCard;
import com.ratedplay.rating.app.RatingView;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Response views for the Phase 1 endpoints the app expects (see app/README.md). */
public final class Views {

    private Views() {
    }

    public record Me(UUID playerId, String displayName, String city, boolean onboarded, boolean verifiedHost) {
    }

    public record PlayerProfile(UUID playerId, String displayName, RatingView rating, int reliability) {
    }

    public record Record3(int played, int won) {
    }

    public record HeadToHead(UUID opponentId, String displayName, Record3 against, Record3 with) {
    }

    public record MyBooking(UUID bookingId, String state, Instant holdExpiresAt) {
    }

    public record SessionDetail(UUID sessionId, UUID venueId, String venueName, String courtLabel, Instant startsAt,
                                Instant endsAt, String band, double bandMin, double bandMax, String mode,
                                int priceMinor, String currency, int capacity, int spotsLeft, UUID hostId,
                                List<SessionCard.RosterEntry> roster, boolean eligible, String status, UUID clubId,
                                String clubName, boolean isHost, MyBooking myBooking, boolean waitlisted) {
        static SessionDetail of(SessionCard c, boolean isHost, MyBooking mine, boolean waitlisted) {
            return new SessionDetail(c.sessionId(), c.venueId(), c.venueName(), c.courtLabel(), c.startsAt(),
                    c.endsAt(), c.band(), c.bandMin(), c.bandMax(), c.mode(), c.priceMinor(), c.currency(),
                    c.capacity(), c.spotsLeft(), c.hostId(), c.roster(), c.eligible(), c.status(), c.clubId(),
                    c.clubName(), isHost, mine, waitlisted);
        }
    }

    public record MyGame(MyBooking booking, SessionCard session, String role) {
    }

    public record VenueView(UUID id, String name, String city) {
    }

    public record ClubView(UUID id, String name, String city, int memberCount, String inviteCode, boolean isAdmin) {
    }

    public record ClubDetail(UUID id, String name, String city, int memberCount, String inviteCode, boolean isAdmin,
                             List<SessionCard.RosterEntry> members, List<SessionCard> sessions) {
    }

    public record SessionRequestView(UUID id, UUID venueId, String venueName, Instant startsAt, String band,
                                     int interested, int threshold, boolean joined, UUID sessionId) {
    }
}
