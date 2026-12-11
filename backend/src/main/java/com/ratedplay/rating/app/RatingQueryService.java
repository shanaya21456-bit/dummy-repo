package com.ratedplay.rating.app;

import com.ratedplay.common.ApiException;
import com.ratedplay.config.CacheConfig;
import com.ratedplay.config.RatedPlayProperties;
import com.ratedplay.rating.engine.Band;
import com.ratedplay.rating.engine.SessionRatingCalculator;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
public class RatingQueryService {

    private final RatingRepository repository;
    private final SessionRatingCalculator calculator;
    private final RatedPlayProperties props;
    private final CacheManager cacheManager;
    private final Clock clock;

    public RatingQueryService(RatingRepository repository, SessionRatingCalculator calculator,
                              RatedPlayProperties props, CacheManager cacheManager, Clock clock) {
        this.repository = repository;
        this.calculator = calculator;
        this.props = props;
        this.cacheManager = cacheManager;
        this.clock = clock;
    }

    /** Cached in Redis; evicted after every rating write. Key includes the algorithm version. */
    @Cacheable(cacheNames = CacheConfig.PLAYER_RATING,
            key = "#root.target.cacheKey(#playerId, #sport)")
    @Transactional(readOnly = true)
    public RatingView get(UUID playerId, String sport) {
        return repository.find(playerId, sport, version())
                .map(r -> toView(r, sport, clock.instant()))
                .orElseThrow(() -> ApiException.notFound("Rating for player", playerId));
    }

    /** Uncached read inside the caller's transaction (used right after writes). */
    public RatingView toPublicView(UUID playerId, String sport) {
        return repository.find(playerId, sport, version())
                .map(r -> toView(r, sport, clock.instant()))
                .orElseThrow(() -> ApiException.notFound("Rating for player", playerId));
    }

    @Transactional(readOnly = true)
    public List<RatingView> getAll(Collection<UUID> playerIds, String sport) {
        Instant now = clock.instant();
        return repository.findAll(playerIds, sport, version()).values().stream()
                .map(r -> toView(r, sport, now))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<RatingRepository.RatingHistoryPoint> history(UUID playerId, String sport, int limit) {
        return repository.history(playerId, sport, version(), Math.min(Math.max(limit, 1), 200));
    }

    @Transactional(readOnly = true)
    public RatingRepository.RatingReveal reveal(UUID sessionId, UUID playerId) {
        return repository.reveal(sessionId, playerId, version())
                .orElseThrow(() -> ApiException.notFound("Rating reveal for session", sessionId));
    }

    public void evict(Collection<UUID> playerIds, String sport) {
        var cache = Objects.requireNonNull(cacheManager.getCache(CacheConfig.PLAYER_RATING));
        playerIds.forEach(id -> cache.evict(cacheKey(id, sport)));
    }

    /** Public so the {@code @Cacheable} SpEL can reach it; includes the algorithm version so a switch never serves stale ratings. */
    public String cacheKey(UUID playerId, String sport) {
        return playerId + ":" + sport + ":" + version();
    }

    RatingView toView(StoredRating r, String sport, Instant now) {
        Band band = r.officialBand();
        return new RatingView(r.playerId(), sport, (int) Math.round(r.rating()),
                calculator.confidencePercent(r.deviation()), r.gamesPlayed(), calculator.isProvisional(r.toState()),
                calculator.isRusty(r.toState(), now), band.name(), band.label(), Band.pointsToNextBand(r.rating()),
                r.rating(), r.peak90d(), r.activeFloor(now));
    }

    private String version() {
        return props.rating().algorithmVersion();
    }
}
