package com.ratedplay.platform;

import com.ratedplay.auth.AuthService;
import com.ratedplay.booking.BookingService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Booking contention (roadmap Phase 1): 10 concurrent bookings for a 6-seat session must
 * produce exactly 6 holds and 4 waitlist entries. Needs Docker; skipped cleanly without it
 * ({@code @Testcontainers(disabledWithoutDocker = true)}).
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "ratedplay.auth.dev-otp=123456",
        "ratedplay.auth.jwt-secret=test-secret-that-is-at-least-32-chars-long",
        "spring.flyway.enabled=true"
})
class BookingContentionIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("ratedplay").withUsername("ratedplay").withPassword("ratedplay");

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    @Container
    static final GenericContainer<?> KAFKA = new GenericContainer<>("apache/kafka:3.8.0")
            .withExposedPorts(9092)
            .withEnv("KAFKA_PROCESS_ROLES", "broker,controller")
            .withEnv("KAFKA_NODE_ID", "1")
            .withEnv("KAFKA_CONTROLLER_QUORUM_VOTERS", "1@localhost:9093")
            .withEnv("KAFKA_LISTENERS", "PLAINTEXT://:9092,CONTROLLER://:9093")
            .withEnv("KAFKA_ADVERTISED_LISTENERS", "PLAINTEXT://localhost:9092")
            .withEnv("KAFKA_CONTROLLER_LISTENER_NAMES", "CONTROLLER");

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("spring.kafka.bootstrap-servers", () -> REDIS.getHost() + ":" + KAFKA.getMappedPort(9092));
    }

    @Autowired
    BookingService bookings;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    AuthService auth;

    @Test
    void tenConcurrentBookingsForSixSeats() throws Exception {
        UUID venueId = UUID.randomUUID();
        jdbc.update("INSERT INTO venues (id, name, city) VALUES (?, 'Riverside', 'London')", venueId);
        UUID hostId = UUID.randomUUID();
        jdbc.update("INSERT INTO players (id, display_name, city, verified_host) VALUES (?, 'Host', 'London', true)",
                hostId);
        UUID sessionId = UUID.randomUUID();
        Instant start = Instant.now().plus(2, ChronoUnit.DAYS);
        jdbc.update("""
                        INSERT INTO sessions (id, sport, venue_id, court_label, host_id, city, starts_at, ends_at,
                                              band_min, band_max, mode, capacity, total_rounds, price_minor,
                                              currency, status)
                        VALUES (?, 'BADMINTON', ?, 'Court 1', ?, 'London', ?, ?, 1200, 1400, 'LADDER', 6, 9, 0,
                                'GBP', 'OPEN')
                        """, sessionId, venueId, hostId, start, start.plus(2, ChronoUnit.HOURS));
        List<UUID> players = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            UUID id = UUID.randomUUID();
            players.add(id);
            jdbc.update("INSERT INTO players (id, display_name, city) VALUES (?, ?, 'London')", id, "P" + i);
            jdbc.update("INSERT INTO player_rating_seeds (player_id, sport, rating, deviation) VALUES (?, 'BADMINTON', 1300, 100)",
                    id);
            jdbc.update("""
                            INSERT INTO player_ratings (player_id, sport, algorithm_version, rating, deviation,
                                                        volatility, games_played, peak_90d)
                            VALUES (?, 'BADMINTON', 'glicko2-v1', 1300, 100, 0.06, 0, 1300)
                            """, id);
        }

        ExecutorService pool = Executors.newFixedThreadPool(10);
        CountDownLatch ready = new CountDownLatch(10);
        List<Future<BookingService.BookingResult>> futures = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            final int idx = i;
            futures.add(pool.submit(() -> {
                ready.countDown();
                ready.await();
                return bookings.book(sessionId, players.get(idx), "key-" + idx);
            }));
        }
        int held = 0, waitlisted = 0;
        for (Future<BookingService.BookingResult> f : futures) {
            if (f.get().waitlisted()) waitlisted++; else held++;
        }
        pool.shutdown();
        assertEquals(6, held, "exactly six seats must be held");
        assertEquals(4, waitlisted, "the other four must waitlist");
        Integer booked = jdbc.queryForObject(
                "SELECT booked_count FROM sessions WHERE id = ?", Integer.class, sessionId);
        assertEquals(6, booked);
    }
}
