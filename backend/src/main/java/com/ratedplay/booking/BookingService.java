package com.ratedplay.booking;

import com.ratedplay.common.ApiException;
import com.ratedplay.config.RatedPlayProperties;
import com.ratedplay.outbox.Events;
import com.ratedplay.outbox.OutboxWriter;
import com.ratedplay.outbox.Topics;
import com.ratedplay.rating.app.RatingQueryService;
import com.ratedplay.rating.app.RatingView;
import com.ratedplay.rating.engine.EligibilityPolicy;
import com.ratedplay.session.SessionRepository;
import com.ratedplay.session.SessionRow;
import com.ratedplay.session.SessionStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Seat booking (spec §4.3). Design for contention at scale:
 * <ul>
 *   <li>Seats are claimed with one conditional UPDATE: no distributed lock, no oversell.</li>
 *   <li>Client {@code Idempotency-Key} makes retries from flaky mobile networks safe.</li>
 *   <li>The payment provider is called <b>outside</b> any DB transaction, so a slow provider never
 *       holds a row lock; if the call fails the hold simply expires and the seat is released.</li>
 * </ul>
 */
@Service
public class BookingService {

    private static final Logger log = LoggerFactory.getLogger(BookingService.class);
    private static final int EXPIRY_BATCH = 200;

    private final BookingRepository bookings;
    private final SessionRepository sessions;
    private final RatingQueryService ratings;
    private final EligibilityPolicy eligibility;
    private final CancellationPolicy cancellationPolicy;
    private final PaymentGateway payments;
    private final CheckInTokens checkInTokens;
    private final OutboxWriter outbox;
    private final RatedPlayProperties props;
    private final TransactionTemplate tx;
    private final Clock clock;

    public BookingService(BookingRepository bookings, SessionRepository sessions, RatingQueryService ratings,
                          EligibilityPolicy eligibility, CancellationPolicy cancellationPolicy,
                          PaymentGateway payments, CheckInTokens checkInTokens, OutboxWriter outbox,
                          RatedPlayProperties props, TransactionTemplate tx, Clock clock) {
        this.bookings = bookings;
        this.sessions = sessions;
        this.ratings = ratings;
        this.eligibility = eligibility;
        this.cancellationPolicy = cancellationPolicy;
        this.payments = payments;
        this.checkInTokens = checkInTokens;
        this.outbox = outbox;
        this.props = props;
        this.tx = tx;
        this.clock = clock;
    }

    public record BookingResult(BookingRow booking, boolean waitlisted, String paymentClientSecret) {
    }

    private record Reservation(BookingRow booking, String currency) {
    }

    public BookingResult book(UUID sessionId, UUID playerId, String idempotencyKey) {
        Reservation reservation = tx.execute(status -> reserve(sessionId, playerId, idempotencyKey));
        if (reservation == null) {
            return new BookingResult(null, true, null);
        }
        BookingRow booking = reservation.booking();
        if (booking.state() != BookingState.PENDING_PAYMENT) {
            return new BookingResult(booking, false, null);
        }
        return new BookingResult(booking, false, startPayment(booking, reservation.currency()));
    }

    /** Re-issues the payment client secret, e.g. for a waitlist offer or an app restart mid-checkout. */
    public BookingResult resumePayment(UUID bookingId, UUID playerId) {
        BookingRow booking = bookings.find(bookingId).orElseThrow(() -> ApiException.notFound("Booking", bookingId));
        if (!booking.playerId().equals(playerId)) {
            throw ApiException.notFound("Booking", bookingId);
        }
        if (booking.state() != BookingState.PENDING_PAYMENT) {
            throw ApiException.conflict("NOT_AWAITING_PAYMENT", "Booking is " + booking.state());
        }
        SessionRow session = sessions.find(booking.sessionId()).orElseThrow();
        return new BookingResult(booking, false, startPayment(booking, session.currency()));
    }

    private String startPayment(BookingRow booking, String currency) {
        // Idempotent on booking id: retries return the same intent and client secret.
        PaymentGateway.PaymentIntent intent = payments.createIntent(booking.id(), booking.amountMinor(), currency);
        tx.executeWithoutResult(s -> bookings.attachPaymentIntent(booking.id(), intent.id()));
        return intent.clientSecret();
    }

    private Reservation reserve(UUID sessionId, UUID playerId, String idempotencyKey) {
        var existing = bookings.findByIdempotencyKey(playerId, idempotencyKey);
        SessionRow session = sessions.find(sessionId).orElseThrow(() -> ApiException.notFound("Session", sessionId));
        if (existing.isPresent()) {
            if (!existing.get().sessionId().equals(sessionId)) {
                throw ApiException.unprocessable("IDEMPOTENCY_KEY_REUSED", "Idempotency-Key was used for another session");
            }
            return new Reservation(existing.get(), session.currency());
        }
        if (session.status() != SessionStatus.OPEN && session.status() != SessionStatus.FULL) {
            throw ApiException.conflict("SESSION_CLOSED", "Session is " + session.status());
        }
        if (!session.startsAt().isAfter(clock.instant())) {
            throw ApiException.conflict("SESSION_STARTED", "Session has already started");
        }
        assertEligible(playerId, session);

        if (!sessions.claimSeat(sessionId)) {
            bookings.joinWaitlist(sessionId, playerId);
            return null;
        }
        boolean free = session.priceMinor() == 0;
        BookingRow booking = new BookingRow(UUID.randomUUID(), sessionId, playerId,
                free ? BookingState.CONFIRMED : BookingState.PENDING_PAYMENT, idempotencyKey, null,
                session.priceMinor(), free ? null : clock.instant().plus(props.booking().paymentHold()), null);
        try {
            bookings.insert(booking);
        } catch (DuplicateKeyException e) {
            // Rolls back the seat claim with the rest of the transaction.
            throw ApiException.conflict("ALREADY_BOOKED", "You already have a seat in this session");
        }
        if (free) {
            refundResoldSeat(booking);
            outbox.write(Topics.BOOKING_EVENTS, "Booking", booking.id(), Events.BOOKING_CONFIRMED,
                    new Events.BookingConfirmed(booking.id(), sessionId, playerId));
        }
        return new Reservation(booking, session.currency());
    }

    private void assertEligible(UUID playerId, SessionRow session) {
        RatingView view;
        try {
            view = ratings.get(playerId, session.sport());
        } catch (ApiException e) {
            throw ApiException.unprocessable("ONBOARDING_REQUIRED", "Complete the level questionnaire first");
        }
        if (!eligibility.isEligible(view.currentRaw(), view.peak90d(), view.activeFloor(),
                session.bandMin(), session.bandMax())) {
            throw ApiException.unprocessable("NOT_ELIGIBLE", "Your rating is outside this session's band");
        }
    }

    /** Payment webhook. Deduplicated by provider event id; late payments for expired holds are refunded. */
    @Transactional
    public void onPaymentSucceeded(String eventId, String paymentIntentId) {
        if (!bookings.markWebhookProcessed(eventId)) {
            return;
        }
        BookingRow booking = bookings.lockByPaymentIntent(paymentIntentId).orElse(null);
        if (booking == null) {
            log.warn("Payment {} has no booking", paymentIntentId);
            return;
        }
        switch (booking.state()) {
            case PENDING_PAYMENT -> confirm(booking);
            case EXPIRED -> {
                if (sessions.claimSeat(booking.sessionId())) {
                    confirm(booking);
                } else {
                    bookings.updateState(booking.id(), BookingState.CANCELLED, CancellationPolicy.Outcome.FULL_REFUND.name());
                    emitCancelled(booking, CancellationPolicy.Outcome.FULL_REFUND);
                }
            }
            default -> log.debug("Booking {} already {}", booking.id(), booking.state());
        }
    }

    private void confirm(BookingRow booking) {
        bookings.updateState(booking.id(), BookingState.CONFIRMED, null);
        refundResoldSeat(booking);
        outbox.write(Topics.BOOKING_EVENTS, "Booking", booking.id(), Events.BOOKING_CONFIRMED,
                new Events.BookingConfirmed(booking.id(), booking.sessionId(), booking.playerId()));
    }

    @Transactional
    public CancellationPolicy.Outcome cancel(UUID bookingId, UUID playerId) {
        BookingRow booking = bookings.lock(bookingId).orElseThrow(() -> ApiException.notFound("Booking", bookingId));
        if (!booking.playerId().equals(playerId)) {
            throw ApiException.notFound("Booking", bookingId);
        }
        if (booking.state() != BookingState.PENDING_PAYMENT && booking.state() != BookingState.CONFIRMED) {
            throw ApiException.conflict("NOT_CANCELLABLE", "Booking is " + booking.state());
        }
        SessionRow session = sessions.lock(booking.sessionId()).orElseThrow();
        if (session.status() != SessionStatus.OPEN && session.status() != SessionStatus.FULL) {
            throw ApiException.conflict("SESSION_STARTED", "Session is " + session.status());
        }
        CancellationPolicy.Outcome outcome = booking.state() == BookingState.PENDING_PAYMENT
                ? CancellationPolicy.Outcome.NO_REFUND // nothing was charged
                : cancellationPolicy.evaluate(clock.instant(), session.startsAt());

        bookings.updateState(bookingId, BookingState.CANCELLED, outcome.name());
        sessions.releaseSeat(session.id());
        if (outcome == CancellationPolicy.Outcome.CREDIT) {
            bookings.addCredit(playerId, booking.amountMinor(), session.currency(), "LATE_CANCELLATION", bookingId);
        }
        if (booking.state() == BookingState.CONFIRMED) {
            emitCancelled(booking, outcome);
        }
        promoteWaitlist(session.id());
        return outcome;
    }

    /** Host cancelled before start: everyone gets a full refund (spec §6, "decide this policy before launch"). */
    @Transactional
    public void refundAllForCancelledSession(SessionRow session) {
        for (BookingRow b : bookings.lockActiveForSession(session.id())) {
            bookings.updateState(b.id(), BookingState.CANCELLED, CancellationPolicy.Outcome.FULL_REFUND.name());
            if (b.state() != BookingState.PENDING_PAYMENT) {
                emitCancelled(b, CancellationPolicy.Outcome.FULL_REFUND);
            }
        }
    }

    @Transactional
    public void checkIn(UUID sessionId, UUID playerId, String token) {
        if (!checkInTokens.verify(sessionId, token)) {
            throw ApiException.forbidden("Invalid check-in code");
        }
        if (!bookings.checkIn(sessionId, playerId, clock.instant())) {
            throw ApiException.conflict("NO_CONFIRMED_BOOKING", "No confirmed booking to check in");
        }
    }

    /** Releases unpaid holds and offers the seats to the waitlist. Runs on every pod (SKIP LOCKED). */
    @Transactional
    public int expireHolds() {
        Instant now = clock.instant();
        List<BookingRow> expired = bookings.lockExpiredHolds(now, EXPIRY_BATCH);
        for (BookingRow b : expired) {
            bookings.updateState(b.id(), BookingState.EXPIRED, null);
            sessions.releaseSeat(b.sessionId());
            promoteWaitlist(b.sessionId());
        }
        return expired.size();
    }

    private void promoteWaitlist(UUID sessionId) {
        var next = bookings.lockNextWaiting(sessionId);
        if (next.isEmpty() || !sessions.claimSeat(sessionId)) {
            return;
        }
        UUID entryId = next.get()[0];
        UUID playerId = next.get()[1];
        SessionRow session = sessions.find(sessionId).orElseThrow();
        Instant offerExpires = clock.instant().plus(props.booking().waitlistOffer());
        BookingRow offer = new BookingRow(UUID.randomUUID(), sessionId, playerId, BookingState.PENDING_PAYMENT,
                "waitlist:" + entryId, null, session.priceMinor(), offerExpires, null);
        try {
            bookings.insert(offer);
        } catch (DuplicateKeyException e) {
            // Player already holds a seat (booked directly meanwhile): drop the entry, give the seat back.
            bookings.markWaitlistEntry(entryId, "SKIPPED");
            sessions.releaseSeat(sessionId);
            return;
        }
        bookings.markWaitlistEntry(entryId, "OFFERED");
        outbox.write(Topics.BOOKING_EVENTS, "Booking", offer.id(), Events.WAITLIST_SEAT_OFFERED,
                new Events.WaitlistSeatOffered(offer.id(), sessionId, playerId, offerExpires));
    }

    /**
     * Spec §4.3: a <6 h cancellation is not refunded unless the seat resells. When a new booking
     * confirms for a session that has an unrefunded NO_REFUND cancellation, link them and emit a
     * full-refund cancellation event for the original booking (RefundListener pays it via Stripe).
     */
    private void refundResoldSeat(BookingRow resale) {
        var original = bookings.findResaleCandidate(resale.sessionId(), resale.id());
        original.ifPresent(orig -> {
            bookings.markResaleRefund(orig.id(), resale.id());
            emitCancelled(orig, CancellationPolicy.Outcome.FULL_REFUND);
            log.info("Seat resold: refunding booking {} via resale {}", orig.id(), resale.id());
        });
    }

    private void emitCancelled(BookingRow b, CancellationPolicy.Outcome outcome) {
        outbox.write(Topics.BOOKING_EVENTS, "Booking", b.id(), Events.BOOKING_CANCELLED,
                new Events.BookingCancelled(b.id(), b.sessionId(), b.playerId(), outcome.name(),
                        b.paymentIntentId(), b.amountMinor()));
    }
}
