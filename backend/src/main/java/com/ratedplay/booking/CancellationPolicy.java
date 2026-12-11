package com.ratedplay.booking;

import java.time.Duration;
import java.time.Instant;

/** Spec §4.3: >24h full refund, 6-24h credit, <6h nothing unless the seat resells. */
public final class CancellationPolicy {

    public enum Outcome { FULL_REFUND, CREDIT, NO_REFUND }

    private final Duration fullRefundBefore;
    private final Duration creditBefore;

    public CancellationPolicy(Duration fullRefundBefore, Duration creditBefore) {
        if (creditBefore.compareTo(fullRefundBefore) > 0) {
            throw new IllegalArgumentException("credit window must not exceed full-refund window");
        }
        this.fullRefundBefore = fullRefundBefore;
        this.creditBefore = creditBefore;
    }

    public static CancellationPolicy standard() {
        return new CancellationPolicy(Duration.ofHours(24), Duration.ofHours(6));
    }

    public Outcome evaluate(Instant now, Instant sessionStartsAt) {
        Duration remaining = Duration.between(now, sessionStartsAt);
        if (remaining.compareTo(fullRefundBefore) > 0) {
            return Outcome.FULL_REFUND;
        }
        if (remaining.compareTo(creditBefore) > 0) {
            return Outcome.CREDIT;
        }
        return Outcome.NO_REFUND;
    }
}
