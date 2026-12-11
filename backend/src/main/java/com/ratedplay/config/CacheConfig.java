package com.ratedplay.config;

import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.jsontype.BasicPolymorphicTypeValidator;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.GenericJackson2JsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext;

import java.time.Duration;

/**
 * Two cache tiers:
 * <ul>
 *   <li><b>Redis (L2, shared)</b> — data that must be consistent across pods and is evicted on write:
 *       player ratings ({@value #PLAYER_RATING}), and the per-city discovery feed ({@value #DISCOVERY})
 *       which is read on every app open and tolerates a few seconds of staleness.</li>
 *   <li><b>Caffeine (L1, in-process)</b> — immutable or near-immutable reference data
 *       ({@value #VENUES}), where per-pod staleness is harmless and network hops are not.</li>
 * </ul>
 * Booking, seat counts and scores are never served from cache: they are read from the primary.
 */
@Configuration
@EnableCaching
public class CacheConfig {

    public static final String PLAYER_RATING = "playerRating";
    public static final String DISCOVERY = "discovery";
    public static final String VENUES = "venues";

    @Bean
    @Primary
    RedisCacheManager redisCacheManager(RedisConnectionFactory factory) {
        RedisCacheConfiguration base = RedisCacheConfiguration.defaultCacheConfig()
                .disableCachingNullValues()
                .prefixCacheNameWith("rp:v1:")
                .serializeValuesWith(RedisSerializationContext.SerializationPair
                        .fromSerializer(new GenericJackson2JsonRedisSerializer(cacheMapper())));
        return RedisCacheManager.builder(factory)
                .cacheDefaults(base.entryTtl(Duration.ofMinutes(5)))
                .withCacheConfiguration(PLAYER_RATING, base.entryTtl(Duration.ofMinutes(30)))
                .withCacheConfiguration(DISCOVERY, base.entryTtl(Duration.ofSeconds(15)))
                .build();
    }

    /**
     * Type info is required to round-trip records and lists; the validator restricts deserialisable types
     * to our own packages and JDK value types (no gadget-chain exposure even if Redis were tampered with).
     */
    private static ObjectMapper cacheMapper() {
        ObjectMapper mapper = JsonMapper.builder()
                .addModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .build();
        mapper.activateDefaultTyping(BasicPolymorphicTypeValidator.builder()
                        .allowIfSubType("com.ratedplay.")
                        .allowIfSubType("java.util.")
                        .allowIfSubType("java.time.")
                        .allowIfSubType("java.lang.")
                        .build(),
                ObjectMapper.DefaultTyping.EVERYTHING, JsonTypeInfo.As.PROPERTY);
        return mapper;
    }

    @Bean
    CacheManager localCacheManager() {
        CaffeineCacheManager manager = new CaffeineCacheManager(VENUES);
        manager.setCaffeine(Caffeine.newBuilder().maximumSize(10_000).expireAfterWrite(Duration.ofMinutes(10)));
        return manager;
    }
}
