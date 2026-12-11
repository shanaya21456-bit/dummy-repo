package com.ratedplay.api;

import com.ratedplay.common.CurrentUser;
import com.ratedplay.common.Sport;
import com.ratedplay.onboarding.OnboardingService;
import com.ratedplay.rating.app.RatingApplicationService;
import com.ratedplay.rating.app.RatingQueryService;
import com.ratedplay.rating.app.RatingRepository;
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

    public PlayerController(OnboardingService onboarding, RatingQueryService ratings,
                            RatingApplicationService ratingWrites) {
        this.onboarding = onboarding;
        this.ratings = ratings;
        this.ratingWrites = ratingWrites;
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
