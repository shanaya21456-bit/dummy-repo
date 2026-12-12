package com.ratedplay.auth;

import com.ratedplay.notifications.NotificationService;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AuthServiceTest {

    @Test
    void normalizesPhoneAndRejectsGarbage() {
        assertEquals("+44 7852906405".replace(" ", ""), AuthService.normalize("+44 7852 906405"));
        assertThrows(Exception.class, () -> AuthService.normalize("not-a-phone"));
    }

    @Test
    void otpHashIsDeterministicAndCodeSensitive() {
        String a = AuthService.hash("+447852906405", "123456");
        assertEquals(a, AuthService.hash("+447852906405", "123456"));
        assertNotEquals(a, AuthService.hash("+447852906405", "654321"));
        assertNotEquals(a, AuthService.hash("+447852906406", "123456"));
    }

    @Test
    void expoPayloadCarriesTitleBodyAndData() {
        var payload = NotificationService.expoPayload(List.of("ExponentPushToken[abc]"),
                "You're in!", "Seat confirmed", Map.of("type", "BOOKING_CONFIRMED"));
        assertEquals(1, payload.size());
        assertEquals("ExponentPushToken[abc]", payload.get(0).get("to"));
        assertEquals("You're in!", payload.get(0).get("title"));
        assertEquals("Seat confirmed", payload.get(0).get("body"));
    }
}
