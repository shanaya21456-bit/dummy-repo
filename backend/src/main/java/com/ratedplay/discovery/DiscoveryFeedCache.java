package com.ratedplay.discovery;

import com.ratedplay.booking.BookingRepository;
import com.ratedplay.config.CacheConfig;
import com.ratedplay.rating.app.RatingQueryService;
import com.ratedplay.rating.app.RatingView;
import com.ratedplay.rating.engine.Band;
import com.ratedplay.session.SessionRepository;
import com.ratedplay.session.SessionRow;
import com.ratedplay.venue.VenueRepository;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The per-city, per-day feed is identical for every user, so it is built once (3 queries for the whole page,
 * no N+1), cached in Redis for 15 s and personalised in memory. App-open traffic therefore costs one Redis GET
 * per day shown instead of hitting Postgres. Reads go to the replica when one is configured.
 */
@Component
public class DiscoveryFeedCache {

    private static final int MAX_SESSIONS_PER_DAY = 500;

    private final SessionRepository sessions;
    private final BookingRepository bookings;
    private final RatingQueryService ratings;
    private final VenueRepository venues;

    public DiscoveryFeedCache(SessionRepository sessions, BookingRepository bookings, RatingQueryService ratings,
                              VenueRepository venues) {
        this.sessions = sessions;
        this.bookings = bookings;
        this.ratings = ratings;
        this.venues = venues;
    }

    @Cacheable(cacheNames = CacheConfig.DISCOVERY, key = "#city.toLowerCase() + ':' + #sport + ':' + #day")
    @Transactional(readOnly = true)
    public List<SessionCard> feed(String city, String sport, LocalDate day) {
        List<SessionRow> rows = sessions.openInCity(city, sport, day.atStartOfDay().toInstant(ZoneOffset.UTC),
                day.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC), MAX_SESSIONS_PER_DAY);
        Map<UUID, List<UUID>> rosters = bookings.rosters(rows.stream().map(SessionRow::id).toList());
        Set<UUID> everyone = new HashSet<>();
        rosters.values().forEach(everyone::addAll);
        Map<UUID, RatingView> byPlayer = everyone.isEmpty() ? Map.of()
                : ratings.getAll(everyone, sport).stream().collect(Collectors.toMap(RatingView::playerId, Function.identity()));

        return rows.stream().map(s -> {
            VenueRepository.Venue venue = venues.get(s.venueId());
            List<SessionCard.RosterEntry> roster = rosters.getOrDefault(s.id(), List.of()).stream()
                    .map(byPlayer::get)
                    .filter(java.util.Objects::nonNull)
                    .map(v -> new SessionCard.RosterEntry(v.playerId(), v.rating(), v.provisional()))
                    .collect(Collectors.toCollection(ArrayList::new));
            return new SessionCard(s.id(), s.venueId(), venue == null ? null : venue.name(), s.courtLabel(),
                    s.startsAt(), s.endsAt(), Band.of(s.bandMin()).name(), s.bandMin(), s.bandMax(), s.mode().name(),
                    s.priceMinor(), s.currency(), s.capacity(), s.spotsLeft(), s.hostId(), roster, false);
        }).collect(Collectors.toCollection(ArrayList::new)); // JDK immutable lists cannot round-trip through typed JSON
    }
}
