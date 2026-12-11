package com.ratedplay.api;

import com.ratedplay.booking.BookingService;
import com.ratedplay.common.CurrentUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/v1/bookings")
public class BookingController {

    private final BookingService bookings;

    public BookingController(BookingService bookings) {
        this.bookings = bookings;
    }

    @PostMapping("/{bookingId}/payment-intent")
    public Dtos.BookingResponse resumePayment(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID bookingId) {
        var result = bookings.resumePayment(bookingId, CurrentUser.id(jwt));
        return new Dtos.BookingResponse(result.booking().id(), result.booking().state().name(), false,
                result.paymentClientSecret(), result.booking().holdExpiresAt());
    }

    @PostMapping("/{bookingId}/cancellation")
    public Dtos.CancellationResponse cancel(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID bookingId) {
        return new Dtos.CancellationResponse(bookingId, bookings.cancel(bookingId, CurrentUser.id(jwt)).name());
    }
}
