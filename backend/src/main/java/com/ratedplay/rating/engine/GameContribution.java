package com.ratedplay.rating.engine;

import java.util.UUID;

/**
 * One game's share of a player's session rating change; drives the animated reveal (spec §4.5).
 *
 * @param expected       win expectation under the active team-rating strategy
 * @param expectedShadow expectation under the shadow strategy, logged for the A/B in spec §3.3
 */
public record GameContribution(UUID gameId, double expected, double expectedShadow, double actual, double delta) {
}
