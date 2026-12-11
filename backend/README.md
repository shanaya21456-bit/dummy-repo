# Rated Play API

Backend for the rating-first 6-player / 9-game badminton session app. It covers the MVP scope in §11 of the spec.

Java 21 · Spring Boot 3.4 · Postgres · Redis · Kafka · Stripe (via REST, no SDK)

## Module map

| Package | Responsibility | Spec |
|---|---|---|
| `schedule` | **Pure.** Optimal 6p/9r table, constraint solver for 4–8 players (handles re-solving with history), Climb/Mexicano pairing | §2 |
| `rating.engine` | **Pure.** Glicko-2, margin-aware score, team-rating strategies (active + shadow for the A/B), session cap, inactivity/rust, bands, eligibility | §3 |
| `rating.app` | Idempotent rating application, sticky promotion, 90-day peak, host calibration, **full history replay into a new algorithm version** | §3.7–3.10, §7 |
| `session` | Lifecycle: create → start (seat by rating, generate rotation) → live → complete | §4.4 |
| `game` | Score submit / opponent confirm / dispute / host resolve, auto-escalation after 10 min | §4.4 |
| `booking` | Atomic seat claims, idempotency keys, payment holds, waitlist auto-promotion, cancellation policy, credits, QR check-in, refunds | §4.3 |
| `discovery` | Eligibility-filtered session feed with a shared Redis cache | §4.2 |
| `outbox` | Transactional outbox → Kafka relay | — |

The `schedule` and `rating.engine` packages don't depend on Spring. They're the parts you'll tune most, and they test in milliseconds.

## Request and event flow

```
 Mobile app ──JWT──► REST (/v1) ──► Services ──► Postgres (primary)
                                       │            ▲  read-only tx → replica (optional)
                                       │            │
                                       ├──► Redis: player ratings (evict on write), discovery feed (15 s TTL)
                                       │
                                       └──► outbox_events (same tx)
                                                 │  OutboxRelay (every pod, SKIP LOCKED)
                                                 ▼
                                               Kafka
                       ┌─────────────────────────┼──────────────────────────┐
             session-events                booking-events               rating-events
         RatingApplication (async)        RefundListener → Stripe      notifications / analytics
```

## Decisions made for scale

- **No oversell, no distributed locks.** A seat is one conditional `UPDATE … WHERE booked_count < capacity`, so Postgres serialises contention on the row. A partial unique index stops a player holding two live seats in one session.
- **Payment stays out of transactions.** The Stripe call happens between two short transactions. A slow or failed call never holds a row lock; the hold simply expires and the seat is released.
- **Idempotent everywhere it matters.**
  - The `Idempotency-Key` header on booking handles mobile retries.
  - A client `submissionId` on scores lets the offline-first app replay its queue.
  - Stripe idempotency keys protect intents and refunds.
  - `processed_webhooks` deduplicates webhooks.
  - The rating application is keyed on (session, algorithm version).
- **Async rating.** The session-runner request path never waits on rating maths. Kafka partitions by session id. Failures retry with backoff, then go to a DLT.
- **Replayable ratings (§7).** Seeds, confirmed games and calibrations are the source of truth. `POST /v1/admin/rating-replays` rebuilds everything into a *new* `algorithm_version` beside the live one. You compare Brier scores, then flip `ratedplay.rating.algorithm-version`. Live numbers are never mutated.
- **Multi-pod safe jobs.** Hold expiry, score escalation and the outbox relay all claim rows with `FOR UPDATE SKIP LOCKED`, so no leader election or ShedLock is needed.
- **Deadlock-free lock order.** The session row is always locked before game rows, and rating rows are locked in primary-key order.
- **Caching tiers.**
  - Redis (L2) holds player ratings, evicted after commit and keyed by algorithm version. It also holds the per-city/day discovery feed: three queries per page, no N+1, and a 15 s TTL.
  - Caffeine (L1) holds venues.
  - Seats, bookings and scores are never cached.
- **Read replica routing.** Set `ratedplay.datasource.replica.jdbc-url` and every `@Transactional(readOnly = true)` read goes to the replica.
- **Every rating parameter is config**, validated at startup: K-equivalents, cap, overlap, team weighting, streaks and windows.
- **Virtual threads, graceful shutdown, Prometheus metrics, health probes.**

## API (all under `/v1`, JWT subject = player id)

| Method | Path | Notes |
|---|---|---|
| PUT | `/players/me/onboarding` | Questionnaire → seed rating (409 if already done) |
| GET | `/players/{id}/rating` | `1523 ⚡ 74%`, band, provisional, rusty, points to next band |
| GET | `/players/{id}/rating-history` | Chart data |
| POST | `/players/{id}/calibrations` | Verified host, provisional player, ±100 |
| GET | `/sessions?city=&from=&days=&eligibleOnly=` | Discovery |
| POST | `/sessions` | Verified hosts |
| POST | `/sessions/{id}/bookings` | `Idempotency-Key` required; 201 held, 202 waitlisted |
| GET | `/sessions/{id}/check-in-code` | Host QR token |
| POST | `/sessions/{id}/check-ins` | Player scans QR |
| POST | `/sessions/{id}/start` | Locks roster, seats by rating, generates rotation, marks no-shows |
| GET | `/sessions/{id}/rotation` | Rounds, resting, current round, live standings |
| PUT | `/games/{id}/score` | Idempotent on `submissionId` |
| POST | `/games/{id}/confirmation` / `/dispute` | Opponent of the submitter only |
| PUT | `/games/{id}/resolution` | Host |
| POST | `/sessions/{id}/completion` / `/cancellation` | Host |
| GET | `/sessions/{id}/rating-reveal` | Per-game contributions for the animated reveal (404 until rated) |
| POST | `/bookings/{id}/payment-intent` / `/cancellation` | Resume checkout / cancel under policy |
| POST | `/payments/webhook` | Stripe-signed |
| POST | `/admin/rating-replays` | `admin` scope |

Errors are RFC 9457 `problem+json` with a stable `code` (for example `NOT_ELIGIBLE`, `ALREADY_BOOKED` or `SESSION_NOT_LIVE`).

## Run locally

```bash
docker compose up -d
export CHECKIN_SECRET=$(openssl rand -hex 32) STRIPE_API_KEY=sk_test_... STRIPE_WEBHOOK_SECRET=whsec_... \
       JWT_ISSUER=https://your-auth-issuer KAFKA_REPLICAS=1
mvn spring-boot:run
mvn test
```

## Verification status

- **Domain core (scheduler, Glicko-2, session rating, promotion, policies): 28 tests pass.** This includes a match against Glickman's published Glicko-2 reference example (1464.06 / 151.52 / 0.05999) and proofs of the 6-player schedule's properties. The 8-player / 14-round solver runs in about 0.6 s at 2,000 restarts.
- **Spring layer: syntax-checked only.** It has not been compiled against its dependencies or run against Postgres, Redis or Kafka. Run `mvn verify` before anything else.

## Not built yet (deliberately or next)

1. **Mid-session player removal endpoint.** The solver already re-solves the remaining rounds with history (tested). What's missing is the endpoint that remaps seats and replaces unplayed games.
2. **Testcontainers integration tests.** Priorities: booking concurrency (N threads, 6 seats → exactly 6 holds), the webhook late-payment path, and replay equals live.
3. **Refund on resale for <6 h cancellations** (§4.3). This needs a "resold seat" link when a waitlist offer confirms.
4. **Notification service.** It should consume `BookingConfirmed`, `WaitlistSeatOffered`, `RatingsUpdated` and `PlayerPromoted`.
5. **City timezones for discovery day buckets.** Currently UTC. Add `venues.timezone`.
6. **Rate limiting** at the API gateway, and `rating_events` monthly partitioning once volume warrants it.
7. **Multi-court sessions, leagues, subscriptions.** These are out of MVP scope per §11.
