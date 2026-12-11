package com.ratedplay.common;

import org.springframework.security.oauth2.jwt.Jwt;

import java.util.UUID;

/** The authenticated player id is the JWT subject (issued by the auth service after phone/Apple/Google sign-in). */
public final class CurrentUser {

    private CurrentUser() {
    }

    public static UUID id(Jwt jwt) {
        try {
            return UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException ex) {
            throw ApiException.forbidden("Token subject is not a player id");
        }
    }
}
