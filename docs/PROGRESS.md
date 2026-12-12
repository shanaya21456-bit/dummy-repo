# Progress

Status as of 12 Dec 2026.

## Built and verified

| Piece | What | Verified by |
|---|---|---|
| Session engine (`backend/.../schedule`) | Optimal 6-player / 9-round table, constraint solver for 4–8 players with re-solve from history, Climb (Mexicano) pairing | 28 JUnit tests: schedule properties proven, games within 1 for every size, 8p/14r in ~0.6 s |
| Rating engine (`backend/.../rating/engine`) | Glicko-2 shown Elo-style, margin-aware score (75/25), team strategies (active + shadow for the A/B), ±60 cap for established players, inactivity raises uncertainty, bands, eligibility on the 90-day peak, sticky two-session promotion | Matches Glickman's published example (1464.06 / 151.52 / 0.05999) |
| App (`app/`) | Expo Router app: phone sign-in, level quiz, discovery, booking and waitlist, Stripe PaymentSheet, check-in, live session (12-min timer, score entry, confirm/dispute, offline queue), rating reveal, profile with head-to-head, clubs, request-a-session, host console | `tsc` strict clean, 22 Jest tests, full browser click-through, loads in the hosted viewer |
| Demo backend (`app/src/mock`) | In-app implementation of the whole API so the app runs with no server | End-to-end tests of every flow |
| TypeScript engine port (`app/src/engine`) | Same scheduler and rating maths | Matches the Java engine to 1 decimal place |
| Prototype (`prototype/index.html`) | Single-page playable session and rating loop | Headless click-through |
| Phase 1 — Spring Boot layer (`backend/`) | Flyway schema V1–V2, atomic seat claims, idempotency keys, Stripe REST adapter and webhook, dual-confirmation scoring, transactional outbox → Kafka, async rating application, replay into a new algorithm version, Redis + Caffeine caches, read-replica routing, JWT security; **plus** phone OTP sign-in (dev code via `DEV_OTP`, hashed codes, HS256 JWTs), `/players/me`, `/players/me/games`, head-to-head, venues, clubs, session requests with auto-create at 4, push-device registration, mid-session player removal and late-arrival re-solve, refund on resale after a <6 h cancellation, venue-local discovery day buckets, notification worker (Expo push), admin console with dispute queue and single-session rating rollback | `mvn -B -ntp -o test`: 42 tests, 0 failures, 1 skipped (booking-contention Testcontainers test, no Docker). Baseline was 28 tests. |
| Phase 2 — engagement (`backend/.../growth`, `app/src/growth`) | Seasons (12-week windows, 25% pull to the mean at season end), leaderboards by city × band / venue / club, badges (First 50, Giant Killer, Iron Lung, Chemistry), week streaks, teammate ratings + reliability, session MVP rule, anti-sandbagging flags, friends, played-with graph, session chat with 24 h auto-archive, referrals with £5 credit | 10 `GrowthDomainTest` JUnit tests + 11 Jest tests in `app/src/growth/__tests__/growth.test.ts`; growth endpoints compile and are exercised through the demo backend. No live DB run (no Docker/Postgres in this environment). |
| Phase 3 — money (`backend/.../growth`, `app/src/growth`) | Wallet (credit ledger), 10-session packs at 15% off, premium (24 h early booking, free cancellations, advanced stats, monthly guest pass), 8-week band leagues with standings, Stripe Connect account linking + host payout computation, Verified Host programme | Same test suites as Phase 2; Connect is test-mode scaffolding — no live Stripe keys used or faked. |
| Phase 4 — venue & scale (`backend/.../growth`, `app/src/growth`) | Venue courts + block/release, venue dashboard (utilisation, off-peak fill, revenue), multi-court promotion/relegation, 90-min (6 rounds) and 3-hour (14 rounds) formats, late-arrival re-solve endpoint (Phase 1), coaching marketplace, corporate/university packages, public rating-verification API (HMAC-signed token, 7-day expiry) | Same test suites as Phase 2; multi-court re-solve reuses the Phase 1 `resolveRemaining` path. |
| App growth UI (`app/app/growth.tsx`) | Growth hub: current season, badges & streak, wallet & Premium, coaches; linked from Profile | `npx tsc --noEmit` clean; `npm test`: 31 Jest tests passing (was 22). |

## Written but not run end-to-end (no live services in this environment)

| Piece | What | Blocker |
|---|---|---|
| Booking-contention integration test | 10 concurrent bookings for 6 seats must yield exactly 6 holds + 4 waitlist entries | No Docker, so the Testcontainers test compiles and skips cleanly. Run `mvn verify` where Docker is available. |
| Live backend boot | Full Spring Boot app with Postgres + Redis + Kafka (Flyway V1–V5, OTP, notifications, admin) | No Docker/Postgres/Redis/Kafka here. The app compiles and all unit tests pass; a boot smoke test still needs a live stack. |
| Stripe / Twilio / Apple / Google / hosting | Live payments, SMS OTP delivery, social sign-in, deployment | No keys or accounts provided. Code paths exist behind config/dev-mode (`DEV_OTP`, `JWT_SECRET`, `STRIPE_*`); nothing is faked. |

## Known gaps in what exists

- `expo lint` reports 31 problems (28 errors, 3 warnings) — pre-existing on the base commit (verified by stashing); none are in the new growth code.
- The Phase 2 anti-sandbagging backend check uses placeholder recent-form inputs; full wiring to per-player game history is still to do.
- Teammate ratings, chat and referrals are implemented server-side and in the demo backend; the app UI for them is the Growth hub plus existing session screens, not dedicated screens yet.
- Maven Central is reachable only via the egress proxy with curl (Java's direct TCP is blocked); see `~/workspace/tools` for the local JDK/Maven and `/tmp/env.sh` (recreated after a VM restart wiped `/tmp`).
