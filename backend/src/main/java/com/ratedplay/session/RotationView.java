package com.ratedplay.session;

import java.util.List;
import java.util.UUID;

/** The live session screen (spec §4.4): every round, who rests, current round and standings. */
public record RotationView(UUID sessionId, String status, String mode, int totalRounds, Integer currentRound,
                           List<UUID> seats, List<RoundView> rounds, List<Standing> standings,
                         java.util.Map<UUID, String> names, UUID hostId) {

    public record RoundView(int round, UUID gameId, List<UUID> teamA, List<UUID> teamB, List<UUID> resting,
                            String status, Integer scoreA, Integer scoreB, UUID submittedBy) {
    }

    public record Standing(UUID playerId, int wins, int played, int pointsFor, int pointDifference) {
    }
}
