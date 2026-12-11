package com.ratedplay.booking;

import java.util.List;

public enum BookingState {
    PENDING_PAYMENT, CONFIRMED, CHECKED_IN, EXPIRED, CANCELLED, NO_SHOW;

    public static final List<BookingState> HOLDS_SEAT = List.of(PENDING_PAYMENT, CONFIRMED, CHECKED_IN);
}
