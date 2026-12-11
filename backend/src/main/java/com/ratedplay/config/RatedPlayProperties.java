package com.ratedplay.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Every product tunable (spec §11: "feature flags on every rating parameter"). Bound at startup and
 * validated fail-fast; wire to a config server / flag service to change without a release.
 */
@Validated
@ConfigurationProperties(prefix = "ratedplay")
public record RatedPlayProperties(@Valid @NotNull Rating rating,
                                  @Valid @NotNull Schedule schedule,
                                  @Valid @NotNull Booking booking,
                                  @Valid @NotNull Scoring scoring) {

    public record Rating(
            @NotBlank String algorithmVersion,
            @DecimalMin("0.2") @DecimalMax("1.2") double tau,
            @DecimalMin("0.0") @DecimalMax("1.0") double winWeight,
            @NotNull TeamStrategy activeTeamStrategy,
            @DecimalMin("0.5") @DecimalMax("1.0") double weakerPartnerWeight,
            @Min(1) int provisionalGames,
            @Min(1) int establishedGames,
            @DecimalMin("1") double establishedSessionCap,
            @DecimalMin("0") double bandOverlap,
            @Min(1) int rustyAfterDays,
            @Min(1) int promotionFloorDays,
            @Min(1) int promotionStreakSessions) {
    }

    public enum TeamStrategy { AVERAGE, WEAKER_WEIGHTED }

    public record Schedule(@Min(1) int restarts) {
    }

    public record Booking(@NotNull Duration paymentHold, @NotNull Duration waitlistOffer,
                          @NotNull Duration fullRefundBefore, @NotNull Duration creditBefore) {
    }

    public record Scoring(@NotNull Duration confirmTimeout, @Min(1) int maxPoints) {
    }
}
