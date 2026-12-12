package com.ratedplay.auth;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.ratedplay.common.ApiException;
import com.ratedplay.common.Jdbc;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/**
 * Phone one-time-code sign-in (spec §4.1). Until an SMS provider is wired in, set
 * {@code DEV_OTP=123456} locally: that code is accepted for any phone and no SMS is sent.
 * In production leave DEV_OTP unset; codes are random, hashed at rest, expire in 10 minutes
 * and allow 5 attempts. Tokens are HS256 JWTs signed with {@code JWT_SECRET} (subject = player id);
 * set the same secret and the resource server validates them (see SecurityConfig). With no secret,
 * an ephemeral one is generated per boot so local dev works, and tokens die on restart.
 */
@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);
    private static final Duration CODE_TTL = Duration.ofMinutes(10);
    private static final Duration TOKEN_TTL = Duration.ofDays(30);
    private static final int MAX_ATTEMPTS = 5;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final JdbcClient jdbc;
    private final Clock clock;
    private final String devOtp;
    private final SecretKey signingKey;
    private final List<String> adminPhones;

    public AuthService(JdbcClient jdbc, Clock clock,
                       @Value("${ratedplay.auth.dev-otp:}") String devOtp,
                       @Value("${ratedplay.auth.jwt-secret:}") String jwtSecret,
                       @Value("${ratedplay.auth.admin-phones:}") String adminPhones) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.devOtp = devOtp == null ? "" : devOtp.trim();
        String secret = jwtSecret == null || jwtSecret.isBlank() ? ephemeralSecret() : jwtSecret;
        if (jwtSecret == null || jwtSecret.isBlank()) {
            log.warn("JWT_SECRET not set: using an ephemeral signing key; tokens will not survive a restart");
        }
        this.signingKey = new SecretKeySpec(sha256(secret), "HmacSHA256");
        this.adminPhones = adminPhones == null || adminPhones.isBlank() ? List.of()
                : List.of(adminPhones.split("\\s*,\\s*"));
    }

    public SecretKey signingKey() {
        return signingKey;
    }

    public record AuthToken(String token, UUID playerId) {
    }

    @Transactional
    public void requestOtp(String phone) {
        String normalized = normalize(phone);
        String code = devOtp.isEmpty() ? String.format("%06d", RANDOM.nextInt(1_000_000)) : devOtp;
        jdbc.sql("""
                        INSERT INTO otp_codes (phone, code_hash, expires_at, attempts, consumed_at, created_at)
                        VALUES (:phone, :hash, :expires, 0, NULL, :now)
                        ON CONFLICT (phone) DO UPDATE SET code_hash = EXCLUDED.code_hash,
                            expires_at = EXCLUDED.expires_at, attempts = 0, consumed_at = NULL,
                            created_at = EXCLUDED.created_at
                        """).param("phone", normalized).param("hash", hash(normalized, code))
                .param("expires", Jdbc.ts(clock.instant().plus(CODE_TTL)))
                .param("now", Jdbc.ts(clock.instant())).update();
        if (devOtp.isEmpty()) {
            // TODO(owner): send via SMS provider (Twilio etc.). Never log the code itself.
            log.info("OTP issued for phone ending {}", normalized.substring(Math.max(0, normalized.length() - 4)));
        }
    }

    @Transactional
    public AuthToken verifyOtp(String phone, String code) {
        String normalized = normalize(phone);
        var row = jdbc.sql("SELECT code_hash, expires_at, attempts, consumed_at FROM otp_codes WHERE phone = :p FOR UPDATE")
                .param("p", normalized)
                .query((rs, i) -> new Object[]{rs.getString("code_hash"), Jdbc.instant(rs, "expires_at"),
                        rs.getInt("attempts"), Jdbc.instant(rs, "consumed_at")})
                .optional().orElseThrow(() -> invalidCode());
        Instant expires = (Instant) row[1];
        int attempts = (Integer) row[2];
        if (row[3] != null || expires.isBefore(clock.instant()) || attempts >= MAX_ATTEMPTS) {
            throw invalidCode();
        }
        boolean ok = MessageDigest.isEqual(((String) row[0]).getBytes(StandardCharsets.UTF_8),
                hash(normalized, code == null ? "" : code.trim()).getBytes(StandardCharsets.UTF_8));
        if (!ok) {
            jdbc.sql("UPDATE otp_codes SET attempts = attempts + 1 WHERE phone = :p").param("p", normalized).update();
            throw invalidCode();
        }
        jdbc.sql("UPDATE otp_codes SET consumed_at = :now WHERE phone = :p")
                .param("now", Jdbc.ts(clock.instant())).param("p", normalized).update();

        UUID playerId = jdbc.sql("SELECT id FROM players WHERE phone = :p").param("p", normalized)
                .query(UUID.class).optional().orElseGet(() -> {
                    UUID id = UUID.randomUUID();
                    jdbc.sql("INSERT INTO players (id, phone) VALUES (:id, :p)")
                            .param("id", id).param("p", normalized).update();
                    return id;
                });
        return new AuthToken(issueToken(playerId, adminPhones.contains(normalized)), playerId);
    }

    private String issueToken(UUID playerId, boolean admin) {
        Instant now = clock.instant();
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                .subject(playerId.toString())
                .issuer("ratedplay")
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plus(TOKEN_TTL)));
        if (admin) {
            claims.claim("scope", "admin");
        }
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims.build());
        try {
            jwt.sign(new MACSigner(signingKey));
        } catch (JOSEException e) {
            throw new IllegalStateException("Could not sign token", e);
        }
        return jwt.serialize();
    }

    static String normalize(String phone) {
        String normalized = phone == null ? "" : phone.replaceAll("[\\s-]", "");
        if (!normalized.matches("\\+?[0-9]{7,16}")) {
            throw ApiException.unprocessable("INVALID_PHONE", "Enter a valid phone number");
        }
        return normalized;
    }

    static String hash(String phone, String code) {
        return HexFormat.of().formatHex(sha256(phone + ":" + code));
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String ephemeralSecret() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    private static ApiException invalidCode() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CODE", "That code is not right or has expired");
    }
}
