package com.ratedplay.booking;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.UUID;

/**
 * Venue QR codes (spec §4.4): the host screen shows a token that proves physical presence.
 * Stateless HMAC, so check-in needs no extra table or cache lookup.
 */
@Component
public class CheckInTokens {

    private final byte[] secret;

    public CheckInTokens(@Value("${ratedplay.checkin.secret}") String secret) {
        if (secret.length() < 32) {
            throw new IllegalStateException("ratedplay.checkin.secret must be at least 32 characters");
        }
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
    }

    public String issue(UUID sessionId) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(mac.doFinal(sessionId.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("HMAC unavailable", e);
        }
    }

    public boolean verify(UUID sessionId, String token) {
        return token != null && MessageDigest.isEqual(issue(sessionId).getBytes(StandardCharsets.UTF_8),
                token.getBytes(StandardCharsets.UTF_8));
    }
}
