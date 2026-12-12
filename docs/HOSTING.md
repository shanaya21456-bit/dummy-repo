# Hosting plan — Rated Play

Prices checked 12 Dec 2026 from vendor pricing pages via secondary summaries; re-check on the vendor page before paying. All prices USD unless stated.

## What needs hosting

| Piece | What it is |
|---|---|
| Web demo | Expo static web export (`npm run export:web`), demo backend, no server |
| API | Spring Boot, Java 21 (`backend/`) — one service; the outbox relay, rating consumer and notification worker run inside the same JVM |
| Postgres | Primary store; Flyway migrations V1–V5 |
| Redis | Player ratings + discovery feed cache |
| Kafka | Outbox events: session, booking, rating topics |
| Mobile | Expo builds + store submission (iOS/Android) |

## Option A — Web demo only (try it out)

| Item | Cost |
|---|---|
| Vercel Hobby (static web) | $0 — personal, non-commercial; 100 GB transfer, 1M requests/mo included |
| Backend / databases | none — demo backend runs in the app |

Notes: Vercel Hobby is $0 for personal, non-commercial projects, and Pro is $20 per developer seat a month with $20 of usage included. Hobby is capped with no paid overage, so use Pro if this becomes a commercial launch.

Steps: push the two local commits to GitHub → connect Vercel → `npm run export:web` → deploy `app/dist/` → share the URL. Sign-in code `123456`, club code `SMASH1`.

## Option B — Full stack, small (recommended first launch)

Host the web frontend on Vercel and everything else on Render, with Kafka from Upstash.

| Item | Size | Cost / mo |
|---|---|---|
| Vercel Hobby — web frontend | static | $0 |
| Render Hobby workspace | — | $0 |
| Render web service — Spring Boot API | 0.5 CPU / 512 MB | $7 |
| Render Postgres | 0.1 CPU / 256 MB | $6 + $0.30/GB storage |
| Render Key Value (Redis) | 256 MB | $10 |
| Upstash Kafka | ~~serverless, free tier~~ — **wrong, discontinued Sep 2024; see Correction below** | — |
| **Total** | | **~$23/mo** (+ ~$1.50 for 5 GB Postgres storage) |

Render's own breakdown is the same: always-on web service from $7/mo, managed Postgres from $6/mo, Redis-compatible Key Value from $10/mo, and a web + Postgres + Key Value stack at $23/mo on Hobby. Free web services sleep after 15 minutes idle and free Postgres expires after 30 days, so use the paid tiers above for anything real.

Why Upstash Kafka: Confluent Cloud Standard starts around $385/mo, which is far too much at this stage. Aiven Kafka Developer is $35/mo if you want a fully managed Kafka instead. Running Kafka yourself on another Render service is about $7/mo plus a volume, but backups and upgrades are then yours.

Secrets needed: `JWT_SECRET`, `CHECKIN_SECRET`, Stripe test keys (`sk_test_…`, `whsec_…`), `EXPO_PUBLIC_API_URL=https://<api host>`, `EXPO_PUBLIC_STRIPE_PUBLISHABLE_KEY`. No live keys yet — use test mode until launch.

## Option C — Full stack, production-ish

| Item | Size | Cost / mo |
|---|---|---|
| Vercel Pro | 1 deploying seat | $20 |
| Render Pro workspace | unlimited seats | $25 |
| Render web service — API | 1 CPU / 2 GB | $25 |
| Render Postgres | 1 CPU / 4 GB | $55 + storage |
| Render Key Value (Redis) | 1 GB | $20 |
| Aiven Kafka Developer | managed | $35 |
| **Total** | | **~$180/mo** |

## Mobile stores (only when publishing native apps)

| Item | Cost |
|---|---|
| Expo services Free | $0 — 15 Android + 15 iOS builds/mo, updates to 1,000 MAUs |
| Expo Starter | $19/mo + usage, $45 build credit, updates to 3,000 MAUs |
| Apple Developer Program | $99/year |
| Google Play developer account | $25 once |

Apple is $99 a year and Google Play is $25 once. A domain is not included in any of the above; budget roughly $10–15/year depending on the TLD.

## Correction (12 Dec 2026)

Upstash Kafka was discontinued in September 2024, so Option B's Kafka line above is wrong — do not use it. The $0 plan below replaces it with Aiven's free Kafka tier. Confluent Cloud Standard starts around $385/mo, which is far too much at this stage; Aiven Kafka Developer is $35/mo if you want a fully managed Kafka instead.

## Option D — Full stack, $0, productionised (recommended at $0)

Two ways to get to $0. Both are real, both have a catch, and neither is a paid SLA.

### D1 — Managed free tiers (simplest, least ops)

| Item | Free tier | Cost |
|---|---|---|
| Vercel Hobby — web frontend | 100 GB transfer, 1M requests/mo; personal, non-commercial only | $0 |
| Fly.io — Spring Boot API | $5/mo usage credit on a personal org; a 512 MB shared machine is ~$3.69/mo, inside the credit | $0 |
| Neon Postgres | 1 GB storage, 100 CU-hours/mo, scales to zero after 5 min idle, wakes in a few hundred ms | $0 |
| Upstash Redis | 500,000 commands/mo, 250 MB data, 10 GB bandwidth | $0 |
| Aiven Kafka (free service) | 1 free service per type; Kafka at 250 KiB/s in/out, up to 5 topics with 2 partitions each — Rated Play needs 3 topics | $0 |
| **Total** | | **$0/mo** |

Catches: Neon cold-starts after 5 idle minutes; Fly's $5 credit needs a card on file and anything over it is charged, so set a spend alert; Vercel Hobby cannot be used for a commercial launch; Aiven free has no SLA and no connection pooling on Postgres (not used here). Backups: Neon free keeps 6 hours of restore history; take a nightly `pg_dump` to object storage as well.

### D2 — Oracle Always Free VM (one box, everything on it)

| Item | Free tier | Cost |
|---|---|---|
| Oracle Ampere A1 VM | 2 OCPUs / 12 GB RAM, 200 GB block storage, 10 TB outbound/mo | $0 |
| On it: Docker Compose — API + Postgres + Redis + Kafka + Caddy (TLS reverse proxy) | — | $0 |
| Web frontend | served from the same VM by Caddy, or Vercel Hobby | $0 |
| **Total** | | **$0/mo** |

Catches: single VM = single point of failure; Oracle may reclaim an Always Free instance if CPU, network and memory all stay under 20% (95th percentile) over 7 days, so keep a health-check ping running; Ampere capacity in popular regions is constrained and account creation needs a card for verification. This is the most "production-like" $0 option in raw power, and the most ops work.

### What "productionise" means here (the work, either route)

1. `backend/Dockerfile` — multi-stage Java 21 build, `-Xmx` sized for the host (256 MB on Fly, 1 GB on Oracle), non-root user, `/actuator/health` liveness/readiness.
2. `docker-compose.prod.yml` (Oracle route) — Postgres + Redis + Kafka + API + Caddy, named volumes, restart policies, resource limits.
3. Flyway runs on startup (already enabled); verify migrations V1–V5 apply cleanly on Neon / the VM Postgres.
4. Secrets via the host's env vars only — never in the repo: `JWT_SECRET`, `CHECKIN_SECRET`, Stripe test keys, `DB_URL`, `REDIS_HOST`, `KAFKA_BOOTSTRAP`, `EXPO_PUBLIC_API_URL`.
5. TLS + domain (free via the host's `*.fly.dev` / `*.vercel.app`, or Caddy automatic HTTPS on Oracle).
6. Backups: nightly `pg_dump` + a restore drill; Neon 6-hour restore is not a backup strategy on its own.
7. Monitoring: `/actuator/health` + Prometheus endpoint already exposed; add an uptime check (e.g. UptimeRobot free) that also keeps the Fly/Neon services warm.
8. Smoke test end to end on the hosted URL: sign-in → book → live session → reveal, against the real API (not the demo backend).
9. Rate limiting at the gateway and the booking-contention integration test (`mvn verify`, needs Docker) before calling it production-ready — both still open from the roadmap work.

## Production config — done (12 Dec 2026, local commit, not pushed)

The productionisation work that does not depend on the route choice is built and
committed locally. Either route below can now be deployed from this config:

- `backend/fly.toml` — D1: Fly.io API, 512 MB, `/actuator/health/liveness` checks,
  `KAFKA_REPLICAS=1`, Kafka partitions set to 2, `REDIS_SSL=true`, `DB_POOL_SIZE=5`.
- `docker-compose.prod.yml` + `Caddyfile` — D2: API + Postgres + Redis + Kafka +
  Caddy (automatic TLS), named volumes, health checks, restart policies, memory limits.
- `.env.example` — every secret the deploy needs, with no values in it (`.env` stays ignored).
- `scripts/backup.sh` — nightly `pg_dump` (Neon or VM Postgres), keeps 14 backups,
  with a restore-drill note. Add to cron on the VM: `0 3 * * * .../scripts/backup.sh`.
- `backend/Dockerfile` already existed (multi-stage Java 21, non-root, health probes
  exposed at `/actuator/health`, public per `SecurityConfig`).

### Free-tier catch found while building this — Aiven Kafka partitions

Aiven's free Kafka allows **2 partitions per topic**, but the app hardcoded 24/12
partitions and 3 replicas, so topic creation would have failed on D1. Fixed by making
partitions configurable (`KafkaTopicsConfig`, env `KAFKA_PARTITIONS_SESSION/BOOKING/RATING`,
defaults unchanged at 24/24/12) and setting them to 2 in both $0 configs. Same class of
fix for Upstash Redis, which needs TLS + a password: `application.yml` now reads
`REDIS_SSL` / `REDIS_PASSWORD` / `REDIS_USERNAME` (defaults keep local dev working).

### Still open before calling it production-ready

- Rate limiting at the gateway and the booking-contention integration test
  (`mvn verify`, needs Docker) — both still open from the roadmap work.
- Uptime check (e.g. UptimeRobot free) that also keeps Fly/Neon warm — not set up yet.
- End-to-end smoke test against the hosted URL — runs after deploy.

## Order of work ($0 route)

1. Push the two local commits (`75ff70f`, `ebdf7a3`) to GitHub — still awaiting your go-ahead.
2. Pick D1 or D2 below; create the accounts (Vercel, Fly, Neon, Upstash, Aiven — or Oracle).
3. ~~Add the Dockerfile / compose / Caddy production config and commit it.~~ Done — see above.
4. Deploy, set secrets, run migrations, smoke-test, then point the web app at the real API.

