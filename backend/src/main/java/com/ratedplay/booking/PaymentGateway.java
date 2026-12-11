package com.ratedplay.booking;

import java.util.Optional;
import java.util.UUID;

/** Port to the payment provider. Every call is idempotent on the key it is given. */
public interface PaymentGateway {

    record PaymentIntent(String id, String clientSecret) {
    }

    record WebhookEvent(String id, String type, String paymentIntentId) {
    }

    PaymentIntent createIntent(UUID bookingId, long amountMinor, String currency);

    void refund(String paymentIntentId, long amountMinor, String idempotencyKey);

    /** Verifies the provider signature and parses the event; empty if the signature is invalid. */
    Optional<WebhookEvent> verifyAndParse(String payload, String signatureHeader);
}
