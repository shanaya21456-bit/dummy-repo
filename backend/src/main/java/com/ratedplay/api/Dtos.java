package com.ratedplay.api;

import com.ratedplay.onboarding.LevelQuestionnaire;
import com.ratedplay.rating.engine.Band;
import com.ratedplay.session.SessionMode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

/** Request bodies. Response bodies are the domain view records. */
public final class Dtos {

    private Dtos() {
    }

    public record OnboardingRequest(
            @NotBlank @Size(max = 60) String displayName,
            @NotBlank @Size(max = 80) String city,
            @NotNull @Valid LevelQuestionnaire.Answers answers) {
    }

    public record CreateSessionRequest(
            @NotNull UUID venueId,
            @NotBlank @Size(max = 20) String courtLabel,
            @NotNull @Future Instant startsAt,
            @NotNull Instant endsAt,
            @NotNull Band band,
            @NotNull SessionMode mode,
            @Min(4) @Max(8) int capacity,
            @Min(1) @Max(20) int totalRounds,
            @Min(0) @Max(100_000) int priceMinor,
            @NotBlank @Pattern(regexp = "[A-Z]{3}") String currency, UUID clubId) {
    }

    public record CheckInRequest(@NotBlank String token) {
    }

    public record ScoreRequest(@Min(0) @Max(30) int scoreA, @Min(0) @Max(30) int scoreB, @NotNull UUID submissionId) {
    }

    public record ResolveRequest(@Min(0) @Max(30) int scoreA, @Min(0) @Max(30) int scoreB) {
    }

    public record CalibrationRequest(@NotNull UUID sessionId, @Min(-100) @Max(100) double delta,
                                     @NotBlank @Size(max = 200) String reason) {
    }

    public record ReplayRequest(@NotBlank @Size(max = 40) String targetVersion) {
    }

    public record BookingResponse(UUID bookingId, String state, boolean waitlisted, String paymentClientSecret,
                                  Instant holdExpiresAt) {
    }

    public record CancellationResponse(UUID bookingId, String outcome) {
    }
}
