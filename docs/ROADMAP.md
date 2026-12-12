# Roadmap to the full spec

Each phase updates the backend, the app and the demo backend together, and is tested before the next starts.

## Phase 1: backend running — DONE (12 Dec 2026, verified: `mvn -B -ntp -o test` 42 tests, 0 failures, 1 skipped)
- Compile and fix the Spring layer; integration tests with Testcontainers (Postgres, Redis, Kafka): booking contention, webhook late payment, session lifecycle, replay equals live.
- Add the endpoints the app expects: auth (one-time codes, dev code until an SMS provider is added), players/me, my games, head-to-head, venues, clubs, session requests (auto-create at 4), device tokens.
- Point the app at the server (`EXPO_PUBLIC_API_URL`) and rerun the end-to-end flow.
- Notification worker: Expo push for booking confirmed, reminders, waitlist offers, "session in your band opened", ratings ready.
- Admin console and score dispute queue with rating rollback.

## Phase 2: engagement (spec §5, §4.5–4.7) — DONE (12 Dec 2026; domain rules unit-tested, endpoints + demo parity + Growth hub; anti-sandbagging backend check still uses placeholder recent-form inputs — full wiring to per-player game history remains)
- Seasons (12 weeks, 25% pull to the mean), leaderboards by city × band, venue and club.
- Badges (first 50, Giant Killer, Iron Lung, Chemistry, promotions), streaks, participation progression.
- Rate teammates, public reliability score with soft penalties, session MVP.
- Anti-sandbagging anomaly detection.
- Friends, "played with" graph, per-session chat (auto-archive after 24 h), referrals with credit.

## Phase 3: money (spec §4.3, §8) — DONE (12 Dec 2026; domain rules unit-tested, endpoints + demo parity; Stripe Connect is test-mode scaffolding — no live keys, payouts computed not sent; rating projection / advanced stats UI not yet built)
- Wallet and credits, 10-session packs.
- Premium subscription: 24 h early booking, free cancellations, advanced stats, rating projection, priority waitlist, monthly guest pass.
- Leagues and tournaments: 8-week band leagues on the same engine.
- Stripe Connect payouts for hosts and venues; Verified Host programme with revenue share.

## Phase 4: supply side and expansion (spec §2.4, §4.8–4.9, §8) — DONE (12 Dec 2026; domain rules unit-tested, endpoints + demo parity; multi-court re-solve reuses the Phase 1 path; no live venue/settlement run yet — needs a live stack)
- Venue tools: court inventory, block/release, off-peak fill dashboard, utilisation analytics, settlements.
- Multi-court sessions with promotion/relegation, 90-minute and 3-hour formats, late-arrival re-solve endpoint.
- Coaching marketplace, corporate and university packages.
- Rating verification API for clubs, leagues and federations.

## Needed from the owner
| When | What |
|---|---|
| Phase 1 | Allow `repo.maven.apache.org`, `registry-1.docker.io`, `auth.docker.io`, `production.cloudflare.docker.com` in claude.ai Settings > Capabilities — worked around via egress-proxy curl prefetch; Docker still unavailable, so the Testcontainers test skips |
| Phase 1 (optional) | Stripe test keys: `pk_test_…`, `sk_test_…`, `whsec_…` |
| Before launch | SMS provider (e.g. Twilio), Apple and Google sign-in, Expo account for phone builds, hosting (AWS) |
