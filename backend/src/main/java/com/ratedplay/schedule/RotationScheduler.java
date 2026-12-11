package com.ratedplay.schedule;

/** Produces the full rotation for a single court. Implementations must be deterministic for a given request. */
public interface RotationScheduler {

    /** Returns history followed by the newly planned rounds, so {@code result.rounds().size() == totalRounds}. */
    RotationSchedule schedule(ScheduleRequest request);
}
