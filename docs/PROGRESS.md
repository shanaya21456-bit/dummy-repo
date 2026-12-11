# Progress

Status as of 11 Dec 2026.

## Built and verified

| Piece | What | Verified by |
|---|---|---|
| Session engine (`backend/.../schedule`) | Optimal 6-player / 9-round table, constraint solver for 4–8 players with re-solve from history, Climb (Mexicano) pairing | 28 JUnit tests: schedule properties proven, games within 1 for every size, 8p/14r in ~0.6 s |
| Rating engine (`backend/.../rating/engine`) | Glicko-2 shown Elo-style, margin-aware score (75/25), team strategies (active + shadow for the A/B), ±60 cap for established players, inactivity raises uncertainty, bands, eligibility on the 90-day peak, sticky two-session promotion | Matches Glickman's published example (1464.06 / 151.52 / 0.05999) |
| App (`app/`) | Expo Router app: phone sign-in, level quiz, discovery, booking and waitlist, Stripe PaymentSheet, check-in, live session (12-min timer, score entry, confirm/dispute, offline queue), rating reveal, profile with head-to-head, clubs, request-a-session, host console | `tsc` strict clean, 22 Jest tests, full browser click-through, loads in the hosted viewer |
| Demo backend (`app/src/mock`) | In-app implementation of the whole API so the app runs with no server | End-to-end tests of every flow |
| TypeScript engine port (`app/src/engine`) | Same scheduler and rating maths | Matches the Java engine to 1 decimal place |
| Prototype (`prototype/index.html`) | Single-page playable session and rating loop | Headless click-through |

## Written but not yet compiled or run

| Piece | What | Blocker |
|---|---|---|
| Spring Boot layer (`backend/`) | Flyway schema, atomic seat claims, idempotency keys, Stripe REST adapter and webhook, dual-confirmation scoring, transactional outbox → Kafka, async rating application, replay into a new algorithm version, Redis + Caffeine caches, read-replica routing, JWT security | Maven Central was blocked in the build session. Syntax-checked only. Run `mvn verify` first. |

## Known gaps in what exists

- App endpoints the Java API doesn't have yet: phone one-time codes, `/players/me` and `/players/me/games`, head-to-head, venues, clubs, session requests, push tokens (full list in `app/README.md`).
- Mid-session player removal endpoint (the solver already supports it).
- Refund when a <6 h cancellation's seat is resold.
- Discovery day buckets use UTC; venues need a timezone.
