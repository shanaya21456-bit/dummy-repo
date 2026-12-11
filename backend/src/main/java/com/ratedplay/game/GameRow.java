package com.ratedplay.game;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record GameRow(UUID id, UUID sessionId, int roundIndex, UUID a1, UUID a2, UUID b1, UUID b2,
                      Integer scoreA, Integer scoreB, GameStatus status, UUID submissionId, UUID submittedBy,
                      Instant submittedAt, UUID confirmedBy, long version) {

    public List<UUID> teamA() {
        return List.of(a1, a2);
    }

    public List<UUID> teamB() {
        return List.of(b1, b2);
    }

    public boolean onTeamA(UUID player) {
        return a1.equals(player) || a2.equals(player);
    }

    public boolean involves(UUID player) {
        return onTeamA(player) || b1.equals(player) || b2.equals(player);
    }
}
