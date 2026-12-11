package com.ratedplay.discovery;

import com.ratedplay.common.ApiException;
import com.ratedplay.rating.app.RatingQueryService;
import com.ratedplay.rating.app.RatingView;
import com.ratedplay.rating.engine.EligibilityPolicy;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class DiscoveryService {

    private static final int MAX_DAYS = 14;

    private final DiscoveryFeedCache feed;
    private final RatingQueryService ratings;
    private final EligibilityPolicy eligibility;
    private final Clock clock;

    public DiscoveryService(DiscoveryFeedCache feed, RatingQueryService ratings, EligibilityPolicy eligibility,
                            Clock clock) {
        this.feed = feed;
        this.ratings = ratings;
        this.eligibility = eligibility;
        this.clock = clock;
    }

    /** Default tab = "Sessions you can join" (spec §4.2): eligibility-filtered unless the client asks otherwise. */
    public List<SessionCard> sessionsFor(UUID playerId, String city, String sport, LocalDate from, int days,
                                         boolean eligibleOnly) {
        if (days < 1 || days > MAX_DAYS) {
            throw ApiException.unprocessable("INVALID_RANGE", "days must be between 1 and " + MAX_DAYS);
        }
        RatingView me = ratings.get(playerId, sport);
        var now = clock.instant();
        List<SessionCard> out = new ArrayList<>();
        LocalDate start = from == null ? LocalDate.now(clock.withZone(ZoneOffset.UTC)) : from;
        for (int d = 0; d < days; d++) {
            for (SessionCard card : feed.feed(city, sport, start.plusDays(d))) {
                if (!card.startsAt().isAfter(now)) {
                    continue;
                }
                boolean ok = eligibility.isEligible(me.currentRaw(), me.peak90d(), me.activeFloor(),
                        card.bandMin(), card.bandMax());
                if (ok || !eligibleOnly) {
                    out.add(card.withEligible(ok));
                }
            }
        }
        return out;
    }
}
