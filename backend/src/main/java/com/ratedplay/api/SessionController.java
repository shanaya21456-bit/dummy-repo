package com.ratedplay.api;

import com.ratedplay.booking.BookingService;
import com.ratedplay.booking.CheckInTokens;
import com.ratedplay.common.ApiException;
import com.ratedplay.common.CurrentUser;
import com.ratedplay.common.Sport;
import com.ratedplay.discovery.DiscoveryService;
import com.ratedplay.discovery.SessionCard;
import com.ratedplay.rating.app.RatingQueryService;
import com.ratedplay.platform.PlatformService;
import com.ratedplay.platform.Views;
import com.ratedplay.rating.app.RatingRepository;
import com.ratedplay.session.RotationView;
import com.ratedplay.session.SessionRow;
import com.ratedplay.session.SessionService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Validated
@RestController
@RequestMapping("/v1/sessions")
public class SessionController {

    private final SessionService sessions;
    private final BookingService bookings;
    private final DiscoveryService discovery;
    private final RatingQueryService ratings;
    private final CheckInTokens checkInTokens;
    private final PlatformService platform;

    public SessionController(SessionService sessions, BookingService bookings, DiscoveryService discovery,
                             RatingQueryService ratings, CheckInTokens checkInTokens, PlatformService platform) {
        this.sessions = sessions;
        this.bookings = bookings;
        this.discovery = discovery;
        this.ratings = ratings;
        this.checkInTokens = checkInTokens;
        this.platform = platform;
    }

    @GetMapping
    public List<SessionCard> discover(@AuthenticationPrincipal Jwt jwt,
                                      @RequestParam @NotBlank @Size(max = 80) String city,
                                      @RequestParam(defaultValue = "BADMINTON") Sport sport,
                                      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                      @RequestParam(defaultValue = "7") int days,
                                      @RequestParam(defaultValue = "true") boolean eligibleOnly) {
        return discovery.sessionsFor(CurrentUser.id(jwt), city, sport.name(), from, days, eligibleOnly);
    }

    @PostMapping
    public ResponseEntity<Views.SessionDetail> create(@AuthenticationPrincipal Jwt jwt,
                                             @RequestParam(defaultValue = "BADMINTON") Sport sport,
                                             @Valid @RequestBody Dtos.CreateSessionRequest body) {
        SessionRow created = sessions.create(CurrentUser.id(jwt), new SessionService.CreateSession(sport.name(),
                body.venueId(), body.courtLabel(), body.startsAt(), body.endsAt(), body.band(), body.mode(),
                body.capacity(), body.totalRounds(), body.priceMinor(), body.currency(), body.clubId()));
        return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}")
                .buildAndExpand(created.id()).toUri()).body(platform.sessionDetail(created.id(), CurrentUser.id(jwt)));
    }

    @GetMapping("/{sessionId}")
    public Views.SessionDetail get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID sessionId) {
        return platform.sessionDetail(sessionId, CurrentUser.id(jwt));
    }

    /** Host removes a player mid-session (injury): remaining rounds are re-solved. */
    @PostMapping("/{sessionId}/players/{playerId}/removal")
    public RotationView removePlayer(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID sessionId,
                                     @PathVariable UUID playerId) {
        return sessions.removePlayer(sessionId, CurrentUser.id(jwt), playerId);
    }

    /** Host adds a late arrival mid-session: remaining rounds are re-solved including them. */
    @PostMapping("/{sessionId}/players/{playerId}/late-arrival")
    public RotationView lateArrival(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID sessionId,
                                    @PathVariable UUID playerId) {
        return sessions.addLateArrival(sessionId, CurrentUser.id(jwt), playerId);
    }

    /**
     * Books a seat. {@code Idempotency-Key} is required so mobile retries never double-book.
     * 201 = seat held (pay with the client secret); 202 = session full, added to waitlist.
     */
    @PostMapping("/{sessionId}/bookings")
    public ResponseEntity<Dtos.BookingResponse> book(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID sessionId,
                                                     @RequestHeader("Idempotency-Key")
                                                     @Pattern(regexp = "[A-Za-z0-9_-]{8,64}") String idempotencyKey) {
        BookingService.BookingResult result = bookings.book(sessionId, CurrentUser.id(jwt), idempotencyKey);
        if (result.waitlisted()) {
            return ResponseEntity.status(HttpStatus.ACCEPTED)
                    .body(new Dtos.BookingResponse(null, "WAITLISTED", true, null, null));
        }
        var b = result.booking();
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new Dtos.BookingResponse(b.id(), b.state().name(), false, result.paymentClientSecret(),
                        b.holdExpiresAt()));
    }

    /** Host screen QR payload. */
    @GetMapping("/{sessionId}/check-in-code")
    public Map<String, String> checkInCode(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID sessionId) {
        if (!sessions.get(sessionId).hostId().equals(CurrentUser.id(jwt))) {
            throw ApiException.forbidden("Only the host can display the check-in code");
        }
        return Map.of("token", checkInTokens.issue(sessionId));
    }

    @PostMapping("/{sessionId}/check-ins")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void checkIn(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID sessionId,
                        @Valid @RequestBody Dtos.CheckInRequest body) {
        bookings.checkIn(sessionId, CurrentUser.id(jwt), body.token());
    }

    @PostMapping("/{sessionId}/start")
    public RotationView start(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID sessionId) {
        return sessions.start(sessionId, CurrentUser.id(jwt));
    }

    @GetMapping("/{sessionId}/rotation")
    public RotationView rotation(@PathVariable UUID sessionId) {
        return sessions.rotation(sessionId);
    }

    @PostMapping("/{sessionId}/completion")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void complete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID sessionId) {
        sessions.forceComplete(sessionId, CurrentUser.id(jwt));
    }

    @PostMapping("/{sessionId}/cancellation")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancel(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID sessionId) {
        sessions.cancel(sessionId, CurrentUser.id(jwt));
    }

    /** Post-session reveal; 404 until the asynchronous rating job has run (clients poll or wait for a push). */
    @GetMapping("/{sessionId}/rating-reveal")
    public RatingRepository.RatingReveal reveal(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID sessionId) {
        return ratings.reveal(sessionId, CurrentUser.id(jwt));
    }
}
