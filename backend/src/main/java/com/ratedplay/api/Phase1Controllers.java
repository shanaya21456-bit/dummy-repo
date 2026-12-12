package com.ratedplay.api;

import com.ratedplay.auth.AuthService;
import com.ratedplay.common.CurrentUser;
import com.ratedplay.notifications.NotificationService;
import com.ratedplay.platform.PlatformService;
import com.ratedplay.platform.Views;
import com.ratedplay.rating.engine.Band;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Phase 1 controllers: auth, venues, clubs, session requests, notifications. */
public final class Phase1Controllers {

    private Phase1Controllers() {
    }

    public record OtpRequest(@NotBlank String phone) {
    }

    public record OtpVerify(@NotBlank String phone, @NotBlank String code) {
    }

    @RestController
    @RequestMapping("/v1/auth")
    public static class AuthController {
        private final AuthService auth;

        public AuthController(AuthService auth) {
            this.auth = auth;
        }

        @PostMapping("/otp")
        @ResponseStatus(HttpStatus.NO_CONTENT)
        public void requestOtp(@Valid @RequestBody OtpRequest body) {
            auth.requestOtp(body.phone());
        }

        @PostMapping("/otp/verify")
        public AuthService.AuthToken verifyOtp(@Valid @RequestBody OtpVerify body) {
            return auth.verifyOtp(body.phone(), body.code());
        }
    }

    @RestController
    @RequestMapping("/v1/venues")
    public static class VenueController {
        private final PlatformService platform;

        public VenueController(PlatformService platform) {
            this.platform = platform;
        }

        @GetMapping
        public List<Views.VenueView> venues(@RequestParam String city) {
            return platform.venues(city);
        }
    }

    public record CreateClubRequest(@NotBlank String name, @NotBlank String city) {
    }

    public record JoinClubRequest(@NotBlank String inviteCode) {
    }

    @RestController
    @RequestMapping("/v1/clubs")
    public static class ClubController {
        private final PlatformService platform;

        public ClubController(PlatformService platform) {
            this.platform = platform;
        }

        @GetMapping
        public List<Views.ClubView> clubs(@AuthenticationPrincipal Jwt jwt) {
            return platform.clubs(CurrentUser.id(jwt));
        }

        @GetMapping("/{clubId}")
        public Views.ClubDetail club(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID clubId) {
            return platform.club(clubId, CurrentUser.id(jwt));
        }

        @PostMapping
        @ResponseStatus(HttpStatus.CREATED)
        public Views.ClubView create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CreateClubRequest body) {
            return platform.createClub(CurrentUser.id(jwt), body.name(), body.city());
        }

        @PostMapping("/memberships")
        public Views.ClubView join(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody JoinClubRequest body) {
            return platform.joinClub(CurrentUser.id(jwt), body.inviteCode());
        }
    }

    public record CreateSessionRequestRequest(@NotNull UUID venueId, @NotNull Instant startsAt, @NotNull Band band) {
    }

    @RestController
    @RequestMapping("/v1/session-requests")
    public static class SessionRequestController {
        private final PlatformService platform;

        public SessionRequestController(PlatformService platform) {
            this.platform = platform;
        }

        @GetMapping
        public List<Views.SessionRequestView> list(@AuthenticationPrincipal Jwt jwt, @RequestParam String city) {
            return platform.sessionRequests(city, CurrentUser.id(jwt));
        }

        @PostMapping
        @ResponseStatus(HttpStatus.CREATED)
        public Views.SessionRequestView create(@AuthenticationPrincipal Jwt jwt,
                                               @Valid @RequestBody CreateSessionRequestRequest body) {
            return platform.createSessionRequest(CurrentUser.id(jwt), body.venueId(), body.startsAt(), body.band());
        }

        @PostMapping("/{requestId}/interest")
        public Views.SessionRequestView join(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID requestId) {
            return platform.joinSessionRequest(CurrentUser.id(jwt), requestId);
        }
    }

    @RestController
    @RequestMapping("/v1/notifications")
    public static class NotificationController {
        private final NotificationService notifications;

        public NotificationController(NotificationService notifications) {
            this.notifications = notifications;
        }

        @GetMapping
        public List<NotificationService.Notification> mine(@AuthenticationPrincipal Jwt jwt,
                                                           @RequestParam(defaultValue = "50") int limit) {
            return notifications.forPlayer(CurrentUser.id(jwt), limit);
        }
    }
}
