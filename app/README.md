# Rated Play: mobile app

React Native + Expo (SDK 58) · Expo Router · TypeScript (strict) · TanStack Query · Stripe PaymentSheet · Expo push

One codebase for iOS, Android and web.

## Run it

```bash
npm install
npx expo start            # press i / a, or scan the QR code with Expo Go
npm run typecheck && npm test
npm run export:web && python3 scripts/postexport.py   # static web build in dist/
```

| Env var | Effect |
|---|---|
| `EXPO_PUBLIC_API_URL` | Unset: the **in-app demo backend** (no server needed). Set: the Spring Boot API, for example `https://api.ratedplay.app` |
| `EXPO_PUBLIC_STRIPE_PUBLISHABLE_KEY` | Enables the Stripe PaymentSheet on iOS and Android |

Demo mode: the sign-in code is `123456` and the club invite code is `SMASH1`. Other players are simulated and confirm your scores. "Demo:" buttons fill a court and start it now.

## Structure

```
app/                     Expo Router screens
  sign-in, onboarding    phone one-time code → 6-question level quiz
  (tabs)/                Play (discovery) · My games · Clubs · Profile
  session/[id]           detail, book/waitlist, pay, check-in, cancel, host controls
  live/[id]              round card, 12-min timer, score entry, confirm/dispute, rotation, standings
  reveal/[id]            animated rating reveal, per-game contributions
  club/[id], player/[id], request, host/new
src/api/                 Api interface (the single contract) · HttpApi · types mirroring the Java records
src/mock/                DemoApi: in-app implementation of the same contract + seed data
src/engine/              TypeScript port of the Java scheduler + Glicko-2 (parity-tested)
src/offline/             ScoreQueue: offline-first score submission, idempotent replay
src/ui/                  theme (light/dark), components, formatting, round timer
```

Design choices:
- Screens depend only on the `Api` interface, so swapping the demo for the real server is one environment variable.
- Server state lives in React Query, keyed in `src/queries.ts`.
- Live screens poll every 4 s.
- Scores go through `ScoreQueue`. If the hall has no signal, they're saved on the phone and replayed with the same `submissionId`, so the server deduplicates them.
- Booking sends a per-visit `Idempotency-Key`.
- Push registration is best-effort and never blocks sign-in.

## Tests (22)

- **Engine parity with Java:** Glickman's reference example, and the Java reference session matched to one decimal place.
- **Scheduler fairness:** 4 to 8 players.
- **DemoApi end-to-end:**
  - onboarding
  - idempotent booking
  - a full session through to the reveal (per-game deltas sum to the total)
  - tie rejection
  - request-a-session auto-creating at 4 players
  - private club sessions
  - two-session promotion
- **ScoreQueue:** offline queue and replay, validation errors not queued, only the latest score kept per game.

It was also clicked through in headless Chrome: sign-in → onboarding → book → live session → reveal → profile → club → request → host.

## Backend endpoints this app expects that the Java API doesn't have yet

| Endpoint | Purpose |
|---|---|
| `POST /v1/auth/otp`, `POST /v1/auth/otp/verify` | Phone sign-in → JWT `{ token, playerId }` |
| `GET /v1/players/me`, `GET /v1/players/me/games` | Current player; bookings plus hosted sessions |
| `GET /v1/players/{id}`, `GET /v1/players/{id}/head-to-head` | Profile, records against and with each opponent |
| `PUT /v1/players/me/devices` | Expo push token for the notification worker |
| `GET /v1/venues?city=` | Venues for hosting and requests |
| `GET/POST /v1/clubs`, `GET /v1/clubs/{id}`, `POST /v1/clubs/memberships` | Clubs |
| `GET/POST /v1/session-requests`, `POST /v1/session-requests/{id}/interest` | Request-a-session (auto-creates at 4) |
| Response additions | `RosterEntry.displayName`; `SessionDetail` {status, isHost, myBooking, waitlisted, clubId, clubName, venueName}; `RotationView` {names, hostId, submittedBy} |
