package com.ratedplay.booking;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ratedplay.outbox.EventHeaders;
import com.ratedplay.outbox.Events;
import com.ratedplay.outbox.Topics;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** Issues refunds asynchronously; the provider idempotency key makes redelivery safe. */
@Component
public class RefundListener {

    private final PaymentGateway payments;
    private final ObjectMapper mapper;

    public RefundListener(PaymentGateway payments, ObjectMapper mapper) {
        this.payments = payments;
        this.mapper = mapper;
    }

    @KafkaListener(topics = Topics.BOOKING_EVENTS, groupId = "payments-refunds")
    public void onMessage(ConsumerRecord<String, String> record) throws Exception {
        if (!Events.BOOKING_CANCELLED.equals(EventHeaders.eventType(record))) {
            return;
        }
        Events.BookingCancelled e = mapper.readValue(record.value(), Events.BookingCancelled.class);
        if (CancellationPolicy.Outcome.FULL_REFUND.name().equals(e.outcome()) && e.paymentIntentId() != null) {
            payments.refund(e.paymentIntentId(), e.amountMinor(), "refund-" + e.bookingId());
        }
    }
}
