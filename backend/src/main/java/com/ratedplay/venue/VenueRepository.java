package com.ratedplay.venue;

import com.ratedplay.common.Jdbc;
import com.ratedplay.config.CacheConfig;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public class VenueRepository {

    public record Venue(UUID id, String name, String city, String timezone) {
    }

    private final JdbcClient jdbc;

    public VenueRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Venues are near-static reference data: in-process L1 cache, no network hop. */
    @Cacheable(cacheNames = CacheConfig.VENUES, cacheManager = "localCacheManager", unless = "#result == null")
    public Venue get(UUID id) {
        return find(id).orElse(null);
    }

    public java.util.List<Venue> byCity(String city) {
        return jdbc.sql("SELECT id, name, city, timezone FROM venues WHERE lower(city) = lower(:city) ORDER BY name")
                .param("city", city)
                .query((rs, i) -> new Venue(Jdbc.uuid(rs, "id"), rs.getString("name"), rs.getString("city"),
                        rs.getString("timezone")))
                .list();
    }

    private Optional<Venue> find(UUID id) {
        return jdbc.sql("SELECT id, name, city, timezone FROM venues WHERE id = :id").param("id", id)
                .query((rs, i) -> new Venue(Jdbc.uuid(rs, "id"), rs.getString("name"), rs.getString("city"), rs.getString("timezone")))
                .optional();
    }
}
