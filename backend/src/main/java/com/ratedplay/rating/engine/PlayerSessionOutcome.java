package com.ratedplay.rating.engine;

import java.util.List;
import java.util.UUID;

public record PlayerSessionOutcome(
        UUID playerId,
        RatingState before,
        RatingState after,
        List<GameContribution> games,
        boolean capped) {

    public double delta() {
        return after.rating() - before.rating();
    }
}
