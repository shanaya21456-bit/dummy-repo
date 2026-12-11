package com.ratedplay.rating.engine;

import java.util.List;
import java.util.UUID;

/** A confirmed doubles game. Order of games is irrelevant to the result (spec §3.7). */
public record GameResult(UUID gameId, List<UUID> teamA, List<UUID> teamB, int scoreA, int scoreB) {

    public GameResult {
        teamA = List.copyOf(teamA);
        teamB = List.copyOf(teamB);
        if (teamA.size() != 2 || teamB.size() != 2) {
            throw new IllegalArgumentException("Doubles games need exactly two players per team");
        }
    }

    public boolean involves(UUID playerId) {
        return teamA.contains(playerId) || teamB.contains(playerId);
    }
}
