Rated Play — Product & Business Spec
A rating-first social badminton app built around the 6-player / 9-game session

0. Read this part first

The Elo rating is not your moat. Level-based matchmaking already exists and is proven:

Playtomic (padel/tennis, dominant in Europe) runs a 0–7 Elo-style level with a "reliability" confidence score, seeded by an onboarding questionnaire, updated only on matches flagged competitive. It's the single biggest reason padel booking consolidated onto one app.
Smashio already does Glicko-2 for badminton singles + doubles with dual-confirmation scores.
Universal Badminton Rating (UBR) is doing almost exactly your pitch: ratings, balanced mixers, head-to-head, rating charts.
RacketPal is a partner-finder across racket sports — it has levels but they're coarse, and users complain about density and a paywall.
Sportas is a UK social-sports marketplace: hosts create games, players book a seat, Stripe handles money. Strong on logistics, no rating engine.

So the landscape is: booking apps without real ratings (Sportas), ratings without booking (Smashio), and both, but not for badminton (Playtomic).

Your actual defensible idea is the session format, not the number. The 6-player / 9-game rotation is a product in itself: it guarantees court time, guarantees varied partners, produces ~6 rated results per player per session, and turns a two-hour booking into a self-contained mini-tournament with a narrative arc. Nobody has packaged that well for badminton.

And your actual hard problem is liquidity, not maths. You need 6 players, in the same city, in the same rating band, free at the same 2-hour window. With 5 bands × 5 weekly slots you need ~150 committed players to make one venue work. Everything in this doc is designed around that constraint.


1. Positioning
The WhatsApp group killer for badminton. Every city has 50 badminton WhatsApp groups where one exhausted admin chases money, manages no-shows, and referees who plays with whom. We replace that admin with a rated, self-organising session.

Three promises:

Every game is close. You only play people within your band.
You always play. 6 games in 2 hours, guaranteed, not "whoever shouts loudest gets the court."
It counts. Every game moves a number that follows you.


2. The Session Engine (your crown jewel)
2.1 The format, verified
6 players, 1 court, 2 hours, 9 rounds. Each round: 4 play, 2 rest.

9 rounds × 4 slots = 36 player-slots ÷ 6 players = 6 games each ✓
9 rounds × 2 rest-slots = 18 ÷ 6 = 3 rests each ✓

Timing reality check: 120 min ÷ 9 rounds = 13.3 min per round including changeover. Games to 21 will not fit. Use first to 15, rally scoring, no setting, hard cap 12 minutes (highest score wins at the buzzer, sudden point if tied). Build the timer into the app.
2.2 A concrete, mathematically balanced schedule
There is no perfectly balanced 9-round schedule for 6 players — 9 rounds produce 18 partnerships but there are only 15 possible pairs, so 3 pairs must repeat. The schedule below is optimal: every player partners with all 5 others, exactly one of them twice, and the three repeated pairs are disjoint.

Rd
Resting
Team A
Team B
1
1, 4
2 & 3
5 & 6
2
2, 5
1 & 3
4 & 6
3
3, 6
1 & 2
4 & 5
4
1, 5
2 & 6
3 & 4
5
2, 6
1 & 4
3 & 5
6
3, 4
1 & 6
2 & 5
7
1, 6
2 & 4
3 & 5
8
2, 4
1 & 5
3 & 6
9
3, 5
1 & 4
2 & 6


Properties: each player rests exactly 3× and never more than 4 consecutive rounds on court; repeated partnerships are (1,4), (2,6), (3,5); all 15 pairings appear.

Players 1–6 are seeded by rating within the session (1 = highest), so the schedule also controls the shape of the matchups rather than leaving it to chance.
2.3 Two session modes — ship both


Ladder (Americano)
Climb (Mexicano)
Pairings
Fixed schedule above
Recomputed each round from live standings: 1st+4th vs 2nd+3rd
Feels like
Fair, social, everyone mixes
Tense, competitive, a real race
Rating quality
High (balanced sample)
Slightly biased, still usable
Use for
Default, new players, lower bands
Advanced bands, "Season Night"


Ladder is the default. Climb is your retention weapon for stronger players.
2.4 Generalising the engine
Build the scheduler as a constraint solver, not a lookup table, so it handles:

4, 5, 6, 7, 8 players per court (5 and 7 need uneven rest handling — flag it in the UI)
Multi-court sessions with cross-court promotion/relegation between rounds ("winners move up a court")
90-min and 3-hr variants
Other sports later (padel 4-per-court, pickleball, table tennis)

Objective function: minimise variance in games played, minimise repeated partnerships, minimise repeated opponents, minimise consecutive-rest and consecutive-play runs, and (optionally) minimise predicted point-differential per game.


3. The Rating System
3.1 Use Glicko-2, display it as Elo
Plain Elo has one number. Glicko-2 gives you rating R, deviation RD (uncertainty), and volatility. That solves your three hardest problems for free: new-player calibration, inactive-player decay, and how confident to be when placing someone in a band. Playtomic's "reliability %" is exactly this, surfaced as a friendly metric.

Show users: 1523 ⚡ Confidence 74%. Never show them sigma.
3.2 Scale and bands
Start everyone in a 1000–2200 range, 400-point Elo constant.

Band
Range
Label
E
< 1200
Newcomer
D
1200–1400
Social
C
1400–1600
Intermediate
B
1600–1800
Advanced
A
1800–2000
Competitive
Open
2000+
Elite


Sessions are posted as band + adjacent overlap, e.g. "C session: 1400–1600" but eligible 1350–1650. The overlap is what makes liquidity survivable — without it you will fail to fill courts.
3.3 Team rating
Naïve: R_team = (R_a + R_b) / 2

Better for badminton doubles: opponents attack the weaker player, so team strength skews toward the weaker partner. Ship the simple average at launch, then A/B test:

R_team = 0.40 × R_stronger + 0.60 × R_weaker

This is a genuinely sport-specific insight and worth owning. Log both, compare predictive accuracy on real results after ~5,000 games, then switch.
3.4 Expected score
E = 1 / (1 + 10^((R_opp − R_team) / 400))
3.5 Actual score — use the margin
Binary win/loss throws away most of your signal, and you only get 6 games per player per session. Blend:

S = 0.75 × W  +  0.25 × (P_own / (P_own + P_opp))

where W = 1 for a win, 0 for a loss.

15–13 win → S = 0.884
15–5 win → S = 0.938
15–0 win → S = 1.000
13–15 loss → S = 0.116

Close losses to strong pairs cost almost nothing. That's the feel you want.
3.6 K-factor — critical, because 6 games per session compounds
If you use a chess K of 32 across 6 games, ratings will swing ±190 in one night and the whole system loses credibility.

State
Games played
K per game
Max session swing
Provisional
1–12
32
±192
Calibrating
13–40
20
±120
Established
41+
12
±72
Established, 2000+
41+
8
±48


Additionally: cap total session movement at ±60 for established players.
3.7 Apply once, at the end of the session
Compute all 6 deltas against the player's pre-session rating snapshot, sum them, apply once. This removes path-dependence (round 1 vs round 9 shouldn't matter) and creates a single, high-impact reveal moment at the end of the night. That reveal is your best piece of gamification — animate it.
3.8 Cold start — the make-or-break
Everyone thinks they're intermediate. Three-layer defence:

Questionnaire, not a slider. 6 behavioural questions, never "rate yourself 1–10":

How long have you played regularly?
Do you play in a league or club team? Which division?
Can you consistently hit a backhand clear to the back tribune?
In doubles, do you play rotational attack/defence formations or side-by-side?
Have you competed in a tournament in the last 2 years?
Roughly what's your win rate against your regular group?

Maps to a seed rating with high RD.

Provisional badge for the first 12 games. Visible to everyone in the session so nobody's surprised.

Host calibration. Verified hosts can nudge a provisional player ±100 after a session with a one-tap reason. This is Playtomic's "levelling class" and it works. Never allow it for non-provisional players without an appeals process.
3.9 Inactivity
Don't decay the rating. Decay the confidence (increase RD). After 60 days idle, K rises again for the next 3 sessions and the profile shows "Rating rusty — playing to re-calibrate." Protects both the player's ego and your data.
3.10 Anti-sandbagging
This will happen the moment you attach any prize to a band. Countermeasures:

Band eligibility uses 90-day peak rating, not current. You can't tank your way down quickly.
Promotion is automatic and sticky. Cross a band ceiling for 2 consecutive sessions → promoted, with a 30-day floor at the new band's base.
Anomaly detection: flag any player whose points-scored-per-game sits far below their historical mean while losses cluster suspiciously, or whose win rate at band top exceeds 85% over 10+ sessions.
Simplest fix: don't put cash prizes on band leaderboards. Status, not money.


4. Feature Map
4.1 Onboarding
Phone/Apple/Google auth
Sport → city → home venue(s) → travel radius
Level questionnaire → seed rating with confidence
Availability grid (which evenings/mornings you can play)
Notification opt-in framed as "we'll tell you when a session in your band opens"
Immediately show one bookable session. Zero-state is death.
4.2 Discovery
Default tab = "Sessions you can join" (already filtered by eligibility)
Card shows: venue, time, band, price, spots left, avatars of who's in with their ratings, host
Filters: day, time-of-day, venue, band, session mode, "friends going"
Map view secondary
"Nothing near you?" → Request a session: pick venue + time, express interest, session auto-creates at 4 committed players. This is your demand-aggregation tool and it's how you enter a new venue.
4.3 Booking & payments
Pay per seat at booking. Non-negotiable — free RSVPs mean 40% no-shows.
Waitlist with auto-promotion + 30-min confirmation window
Cancellation: >24h full refund → 6–24h credit → <6h no refund unless the seat resells, then automatic refund
Group booking: bring a friend, one payment, both rated separately
Wallet/credits, session packs (10 sessions at 15% off)
4.4 Live session (the differentiator)
QR check-in at the venue → locks the roster
Rotation screen: all 9 rounds, current round highlighted, "you're on court next" / "you rest this round"
Big score entry, one tap per point or enter final score
Dual confirmation: one player enters, any opponent confirms; unconfirmed after 10 min → host resolves
Live session standings table
Round timer with audible buzzer
Offline-first — sports halls have terrible signal. Sync on reconnect.
Late arrival / injury handling: scheduler re-solves remaining rounds for 5 players
4.5 Post-session (your dopamine moment)
Rating reveal — animated, one number at a time, showing the 6 individual game contributions
Session MVP (best aggregate point differential above expectation)
Shareable recap card: your rating change, your best game, your partners
Rate teammates: punctuality, sportsmanship, level accuracy (level-accuracy votes feed sandbagging detection)
One-tap rebook for the same slot next week — this single button will drive most of your retention
4.6 Profile & progression
Rating + confidence, band, chart over time
Distance to next band ("28 points to Advanced")
Record, form (last 10), best win, longest streak
Head-to-head vs any player you've met
Partner chemistry: win rate with each regular partner
Reliability score (attendance-based), public
Badges & seasons (see §5)
4.7 Social
Friends, follow, "played with" auto-graph
Clubs/groups: private sessions using the same engine — this is how you absorb existing WhatsApp groups
Per-session chat that auto-archives 24h after
Invite links with referral credit
4.8 Host tools
Create session: venue, court(s), time, band, mode, price, capacity
Roster management, mark no-shows, issue credits
Host payout dashboard
Verified Host programme: badge, calibration powers, revenue share
4.9 Venue tools
Court inventory calendar, block/release
Off-peak fill dashboard — your actual sales pitch to venues
Utilisation and revenue analytics
Instant payout / weekly settlement
4.10 Trust & safety
Waivers at signup, insurance disclosure
Reliability score with soft penalties (repeat no-shows lose early-booking access)
Report/block, host escalation
Score dispute queue with rating rollback capability


5. Gamification (do this carefully)
Seasons: 12 weeks. At season end, ratings pull 25% toward the mean, resetting the ladder without erasing progress. New season = new leaderboards, new badges, a reason to come back in January.

Leaderboards: by city × band, by venue, by club. Never one global list — 99% of users must be able to see themselves near the top of something.

Badges: first 50 sessions, Giant Killer (beat a pair 200+ above you), Iron Lung (played every round), Chemistry (10 wins with one partner), band promotions, streaks.

Streaks: weeks played consecutively. Cap the punishment — a broken streak should cost a badge, not your rating.

A warning: a pure rating ladder makes losing feel like punishment, and the players you most need to retain — the improving beginners — lose the most. Counterweight it with participation-based progression (sessions played, rounds completed, people met) running alongside the rating so there is always a line going up.


6. Core User Flows
New player, first session Install → auth → sport & city → 6-question level quiz → seeded at 1450 (provisional) → shown 3 eligible sessions this week → picks Thursday 7pm, £11 → pays → confirmation + calendar invite + "you're #4 of 6" → 24h reminder → 2h reminder with directions & who's playing → arrives, scans QR → rotation screen, round 1: rests → plays 6 games → rating reveal: 1450 → 1518, provisional (7/12) → prompted to rebook next Thursday → prompted to add the two people they liked as friends.

Returning player Push: "Your Thursday C session opens for booking now — 3 of your regulars are in." → 2 taps → paid → done.

Host Creates recurring Thursday 7pm C session at Riverside → app auto-holds the court → session fills → host arrives, opens host view, marks one no-show → runs session → payout lands Monday.

Venue Signs up → uploads court inventory → marks Tue/Wed/Thu 7–9pm as off-peak available at a discounted guaranteed-fill rate → sees weekly utilisation lift in the dashboard.

Session doesn't fill At T-24h with 4/6: app auto-notifies eligible players in adjacent bands with a discounted seat → if still short at T-6h, either downgrade to a 4-player format (6 rounds, each plays all) with partial refunds, or cancel with full refund + credit. Decide this policy before launch and publish it — nothing destroys trust faster than an ambiguous cancellation.


7. Data Model (sketch)
User(id, name, phone, home_venue, radius, reliability_score)

Sport(id, name, players_per_court, default_rounds)

Rating(user_id, sport_id, rating, rd, volatility, games_played, peak_90d, updated_at)

RatingEvent(id, user_id, game_id, rating_before, rating_after, k, e, s, created_at)  // append-only

Venue(id, name, geo, courts[], payout_details)

Session(id, venue_id, court_ids[], host_id, starts_at, band_min, band_max,

        mode, capacity, price, status)

Booking(id, session_id, user_id, state, paid_amount, checked_in_at)

Round(id, session_id, index, resting_user_ids[], starts_at)

Game(id, round_id, team_a[], team_b[], score_a, score_b, confirmed_by, disputed)

Rule: RatingEvent is append-only and every rating is fully recomputable from game history. You will change the algorithm. When you do, you need to replay the entire history rather than mutate live numbers. This is the single most important engineering decision in the whole product.


8. Business Model
8.1 Revenue stack (in build order)
1. Seat take-rate — core. 12–15% of each seat, or run as merchant-of-record and keep the spread between wholesale court cost and seat price.

2. Premium subscription (~£8–10/mo): 24h early booking window, free cancellations, advanced stats & rating insights, rating projection tool, priority waitlist, one guest pass a month. Target 8–12% conversion of active players. Do not paywall discovery — RacketPal's reviews show that kills a low-density network.

3. Venue software, free → take-rate. Give court management away. Monetise the bookings you send them. Venues care about one thing: filling Tuesday 7pm.

4. Leagues & tournaments. Entry fees for band-restricted 8-week leagues run on the same engine. Higher margin, higher commitment, better retention.

5. Consumables. Shuttles are a recurring cost every session — bundle them into seat price and buy in bulk. Later: stringing services, racket affiliate, kit.

6. Coaching marketplace. Rating-matched coaches; take-rate on bookings. Your rating data makes this genuinely better than a directory ("coaches who've lifted players from 1400→1600").

7. Corporate & club packages. Company badminton nights, university clubs.

8. Long game: the rating becomes the standard. If "what's your rating?" becomes the question badminton players ask each other, you license verification and API access to clubs, leagues, and federations. That is the real prize, and it's what Playtomic achieved in padel.
8.2 Worked unit economics (illustrative — substitute your local currency and court rates)
Merchant-of-record model, one session:

Line
Amount
Court, 2 hrs off-peak (guaranteed-fill rate)
−£36
Shuttles (2 tubes amortised)
−£8
Host stipend
−£10
6 seats × £11
+£66
Payment processing (~2%)
−£1.30
Contribution per session
+£10.70 (16%)


Asset-light model: host pays venue, you take 13% of £66 = £8.58 with zero inventory risk but far less control over quality.

Recommendation: merchant-of-record at your launch venue (you need to control the experience and prove fill rates), asset-light as you scale to venues you can't supervise.

Player LTV, illustrative:

Committed player: 1 session/week × 42 weeks = £462 GMV/yr
At 16% contribution ≈ £74/yr, plus ~10% subscribe at £96/yr
Annual churn ~45% → LTV ≈ £160
Target CAC < £35, payback ≈ 5 months

Density is what makes these numbers work. A venue running 12 sessions/week at 90% fill throws off ~£130/week contribution and, more importantly, creates the local network effect that drops CAC toward zero.


9. Go-To-Market: solving cold start
This is where most apps like yours die. Sequence matters more than features.

Phase 0 — Concierge, no app (weeks 1–6). Run the format yourself. Google Form + spreadsheet + Elo formulas in the sheet + a WhatsApp group. One venue, one night, 2 courts, 12 players. Prove that people love the 9-round format and come back. If they don't, no amount of code fixes it. If they do, you have your first 12 evangelists and real rating data to calibrate against.

Phase 1 — One venue, one city (months 2–5). Target: 10+ sessions per week at one venue, >85% fill. Two bands only (C and B — the fat middle of the distribution). Fixed weekly recurring slots so it becomes a habit, not a decision. Resist every urge to add a second city.

Phase 2 — Absorb the WhatsApp groups (months 4–8). Your best acquisition channel is existing badminton groups, and your pitch is to the admin, not the members: "stop chasing £8 from 14 people every week." Give them the group tool free, they bring 15–30 players each, and those players' ratings then make them eligible for public sessions. This is how you get density without paid marketing.

Phase 3 — Venue expansion within the same city (months 6–12). 3–5 venues in one city beats 1 venue in 5 cities, every time. Recruit and pay Verified Hosts — they're your real supply constraint, not courts.

Phase 4 — Second city, leagues, second sport. Only after city one is self-sustaining. Second sport should be padel or pickleball (same engine, same court-scarcity dynamics, faster-growing markets).


10. Risks & Failure Modes
Risk
Severity
Mitigation
Band × timeslot liquidity
Fatal
Band overlap, request-a-session, recurring fixed slots, city-by-city density discipline
No-shows
High
Prepay, reliability score, waitlist auto-promotion, resale refunds
Bad cold-start ratings
High
Questionnaire not slider, high provisional K, host calibration, visible provisional badge
Sandbagging
Medium
90-day peak eligibility, sticky promotion, anomaly detection, no cash prizes per band
Score cheating / disputes
Medium
Dual confirmation, host override, append-only events enabling rollback
Losing feels bad → churn
High
Parallel participation progression, margin-sensitive Elo, seasons, rating protection after breaks
Venues disintermediate you
Medium
Own the rating and the social graph, not just the calendar. A venue can take the booking; it can't take a player's rating history
You're an operations business pretending to be an app
High
Accept it. The first year is running great sessions. Build tooling for hosts relentlessly
Injury liability
Medium
Waivers, public liability insurance, venue indemnity in contracts



11. MVP Scope (target: ~12 weeks)
Build:

Auth, level questionnaire, seed rating
Session list (eligibility-filtered) + detail + Stripe seat booking + waitlist
Session runner: rotation screen, timer, score entry, dual confirmation
Glicko-2 engine + post-session rating reveal
Profile: rating, chart, history, head-to-head
Basic host console
Push notifications: booking confirmation, reminders, session-opens-for-your-band

Deliberately cut from v1: Chat, clubs, badges, seasons, leagues, coaching, multi-sport, map view, friend graph, MVP awards, subscriptions, native venue dashboard (use a spreadsheet), refunds automation (do it manually).

Stack notes: React Native or Flutter · Postgres · Stripe Connect for host/venue payouts · offline-first local store on the session runner · feature flags on every rating parameter so you can tune K, bands, and the team-rating weighting without shipping a release · sport-agnostic schema from day one, but launch badminton only.


12. Metrics that actually matter
Session fill rate (the single number — below 80% and nothing else matters)
Repeat rate: % of players who book a second session within 14 days
Sessions per active player per month
No-show rate
Rating prediction accuracy: Brier score of predicted vs actual outcomes. This is your product-quality metric. If your ratings don't predict results, your core promise is false.
% of games decided by ≤4 points (proxy for "was it a close, fun game")
Host retention
Venue utilisation lift


13. Where I'd push back on the original idea
"6 players, 9 games" is the product. Lead with it, not the Elo. "Six games in two hours, everyone at your level" is a promise a stranger understands in three seconds. "Elo-based rating" is not.
Don't launch multi-sport. Your pitch says "firstly for sports" — resist. Badminton alone, one city, or you'll have thin density everywhere and fill nothing.
Build the rating engine to be replayable from day one. You will get the algorithm wrong at first. That's fine if you can recompute; catastrophic if you can't.
Run it manually before you build it. Six weeks with a spreadsheet will teach you more than six months of development.

