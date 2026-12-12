package com.ratedplay.api;

import com.ratedplay.common.CurrentUser;
import com.ratedplay.common.Sport;
import com.ratedplay.onboarding.OnboardingService;
import com.ratedplay.rating.app.RatingApplicationService;
import com.ratedplay.rating.app.RatingQueryService;
import com.ratedplay.rating.app.RatingRepository;
import com.ratedplay.platform.PlatformService;
import com.ratedplay.platform.Views;
import com.ratedplay.rating.app.RatingView;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/v1/players")
public class PlayerController {

    private final OnboardingService onboarding;
    private final RatingQueryService ratings;
    private final RatingApplicationService ratingWrites;
    private final PlatformService platform;

    public PlayerController(OnboardingService onboarding, RatingQueryService ratings,
                            RatingApplicationService ratingWrites, PlatformService platform) {
        this.onboarding = onboarding;
        this.ratings = ratings;
        this.ratingWrites = ratingWrites;
        this.platform = platform;
    }

    @GetMapping("/me")
    public Views.Me me(@AuthenticationPrincipal Jwt jwt) {
        return platform.me(CurrentUser.id(jwt));
    }

    @GetMapping("/me/games")
    public java.util.List<Views.MyGame> myGames(@AuthenticationPrincipal Jwt jwt) {
        return platform.myGames(CurrentUser.id(jwt));
    }

    public record DeviceRequest(@jakarta.validation.constraints.NotBlank String token,
                                @jakarta.validation.constraints.NotBlank String platform) {
    }

    @PutMapping("/me/devices")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void registerDevice(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody DeviceRequest body) {
        platform.registerDevice(CurrentUser.id(jwt), body.token(), body.platform());
    }

    @GetMapping("/{playerId}")
    public Views.PlayerProfile player(@PathVariable UUID playerId,
                                      @RequestParam(defaultValue = "BADMINTON") Sport sport) {
        return platform.player(playerId, sport.name());
    }

    @GetMapping("/{playerId}/head-to-head")
    public java.util.List<Views.HeadToHead> headToHead(@PathVariable UUID playerId) {
        return platform.headToHead(playerId);
    }

    /** Idempotent per player and sport: a second call returns 409 ALREADY_ONBOARDED. */
    @PutMapping("/me/onboarding")
    @ResponseStatus(HttpStatus.CREATED)
    public RatingView onboard(@AuthenticationPrincipal Jwt jwt,
                              @RequestParam(defaultValue = "BADMINTON") Sport sport,
                              @Valid @RequestBody Dtos.OnboardingRequest body) {
        return onboarding.onboard(CurrentUser.id(jwt), body.displayName(), body.city(), sport.name(), body.answers());
    }

    @GetMapping("/{playerId}/rating")
    public RatingView rating(@PathVariable UUID playerId, @RequestParam(defaultValue = "BADMINTON") Sport sport) {
        return ratings.get(playerId, sport.name());
    }

    @GetMapping("/{playerId}/rating-history")
    public List<RatingRepository.RatingHistoryPoint> history(@PathVariable UUID playerId,
                                                             @RequestParam(defaultValue = "BADMINTON") Sport sport,
                                                             @RequestParam(defaultValue = "50") int limit) {
        return ratings.history(playerId, sport.name(), limit);
    }

    @PostMapping("/{playerId}/calibrations")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void calibrate(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID playerId,
                          @Valid @RequestBody Dtos.CalibrationRequest body) {
        ratingWrites.calibrate(CurrentUser.id(jwt), playerId, body.sessionId(), body.delta(), body.reason());
    }
}
