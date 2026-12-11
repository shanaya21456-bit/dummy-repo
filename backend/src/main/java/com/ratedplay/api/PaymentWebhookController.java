package com.ratedplay.api;

import com.ratedplay.booking.BookingService;
import com.ratedplay.booking.PaymentGateway;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1/payments")
public class PaymentWebhookController {

    private final PaymentGateway gateway;
    private final BookingService bookings;

    public PaymentWebhookController(PaymentGateway gateway, BookingService bookings) {
        this.gateway = gateway;
        this.bookings = bookings;
    }

    /** Raw body is required for signature verification. 400 on bad signature so the provider alerts. */
    @PostMapping("/webhook")
    public ResponseEntity<Void> webhook(@RequestBody String payload,
                                        @RequestHeader(value = "Stripe-Signature", required = false) String signature) {
        return gateway.verifyAndParse(payload, signature)
                .map(event -> {
                    if ("payment_intent.succeeded".equals(event.type())) {
                        bookings.onPaymentSucceeded(event.id(), event.paymentIntentId());
                    }
                    return ResponseEntity.ok().<Void>build();
                })
                .orElseGet(() -> ResponseEntity.badRequest().build());
    }
}
