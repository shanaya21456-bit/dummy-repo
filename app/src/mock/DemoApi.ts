import type { Api } from '@/api/Api';
import { ApiError } from '@/api/Api';
import type * as T from '@/api/types';
import { rateSession, confidencePercent, isProvisional, RatedGame, RatingState } from '@/engine/rating';
import { bandOf, bandByCode, isEligible, pointsToNextBand, storedBounds, BandCode } from '@/engine/bands';
import { ladderSchedule, climbNextRound } from '@/engine/schedule';
import { seedRating } from '@/engine/questionnaire';
import { seedDatabase, Db, DbPlayer, DbSession, DbGame } from './seed';
import { seasonEndRating, seasonWindow, badges, streakWeeks, reliability, packPrice, walletBalance,
  leagueStandings, hostPayoutMinor, utilisation } from '@/growth';

/** Key-value persistence (AsyncStorage in the app, a Map in tests). */
export interface KV {
  get(key: string): Promise<string | null>;
  set(key: string, value: string): Promise<void>;
}

const KEY = 'ratedplay.demo.v1';
const DEMO_OTP = '123456';
const REQUEST_THRESHOLD = 4;
const SEAT_STATES = ['PENDING_PAYMENT', 'CONFIRMED', 'CHECKED_IN'];
const ROSTER_STATES = ['CONFIRMED', 'CHECKED_IN'];

const id = () => Math.random().toString(36).slice(2, 10) + Date.now().toString(36).slice(-4);
const fail = (status: number, code: string, msg: string): never => {
  throw new ApiError(status, code, msg);
};

/**
 * In-app implementation of the Rated Play API for demos and offline development.
 * Business rules mirror the Spring Boot services; ratings use the same engine. The server stays authoritative.
 */
export class DemoApi implements Api {
  readonly kind = 'demo' as const;
  private db: Db | null = null;
  private loading: Promise<void> | null = null;
  // Growth state (Phases 2-4 demo parity; in-memory, reset with the demo).
  private friends = new Map<string, string[]>();
  private messages = new Map<string, T.SessionMessage[]>();
  private walletCredits = new Map<string, number>();
  private packs = new Map<string, number>();
  private premiumMembers = new Set<string>();
  private leagues = new Map<string, { id: string; name: string; city: string; band: string; entries: T.LeagueEntry[] }>();
  private coachMap = new Map<string, T.Coach>();
  private connect = new Map<string, { stripeAccountId: string; revenueShareBasisPoints: number }>();

  constructor(private readonly kv: KV, private readonly now: () => Date = () => new Date(), private readonly latencyMs = 60) {}

  // ---------- plumbing ----------

  private async load(): Promise<Db> {
    if (!this.loading) {
      this.loading = (async () => {
        const raw = await this.kv.get(KEY).catch(() => null);
        this.db = raw ? (JSON.parse(raw) as Db) : seedDatabase(this.now());
      })();
    }
    await this.loading;
    return this.db!;
  }

  private async run<R>(fn: (db: Db) => R, write = false): Promise<R> {
    const db = await this.load();
    if (this.latencyMs) await new Promise((r) => setTimeout(r, this.latencyMs));
    const result = fn(db);
    if (write) await this.kv.set(KEY, JSON.stringify(db)).catch(() => undefined);
    return result === undefined ? result : (JSON.parse(JSON.stringify(result)) as R);
  }

  private meId(db: Db): string {
    return db.me ?? fail(401, 'UNAUTHENTICATED', 'Sign in first');
  }

  private playerRow(db: Db, pid: string): DbPlayer {
    return db.players[pid] ?? fail(404, 'NOT_FOUND', `Player ${pid} not found`);
  }

  private sessionRow(db: Db, sid: string): DbSession {
    return db.sessions[sid] ?? fail(404, 'NOT_FOUND', `Session ${sid} not found`);
  }

  // ---------- views ----------

  private ratingView(p: DbPlayer): T.RatingView {
    const band = bandOf(p.floor ?? p.r);
    return {
      playerId: p.id, sport: 'BADMINTON', rating: Math.round(p.r), confidencePercent: confidencePercent(p.rd),
      gamesPlayed: p.n, provisional: isProvisional(p.n), rusty: false, band: band.code, bandLabel: band.label,
      pointsToNextBand: pointsToNextBand(p.r), currentRaw: p.r, peak90d: p.peak, activeFloor: null,
    };
  }

  private roster(db: Db, s: DbSession): T.RosterEntry[] {
    return Object.values(db.bookings)
      .filter((b) => b.sessionId === s.id && ROSTER_STATES.includes(b.state))
      .map((b) => db.players[b.playerId])
      .map((p) => ({ playerId: p.id, displayName: p.name, rating: Math.round(p.r), provisional: isProvisional(p.n) }));
  }

  private card(db: Db, s: DbSession): T.SessionCard {
    const venue = db.venues.find((v) => v.id === s.venueId)!;
    const booked = Object.values(db.bookings).filter((b) => b.sessionId === s.id && SEAT_STATES.includes(b.state)).length;
    const me = db.me ? db.players[db.me] : null;
    return {
      sessionId: s.id, venueId: s.venueId, venueName: venue.name, courtLabel: s.court, startsAt: s.startsAt, endsAt: s.endsAt,
      band: s.band, bandMin: s.bandMin, bandMax: s.bandMax, mode: s.mode, priceMinor: s.priceMinor, currency: s.currency,
      capacity: s.capacity, spotsLeft: s.capacity - booked, hostId: s.hostId, roster: this.roster(db, s),
      eligible: me ? isEligible(me.r, me.peak, null, s.bandMin, s.bandMax) : false,
      status: s.status, clubId: s.clubId, clubName: s.clubId ? db.clubs[s.clubId]?.name ?? null : null,
    };
  }

  private myBooking(db: Db, sid: string, pid: string): T.MyBooking | null {
    const b = Object.values(db.bookings).find((x) => x.sessionId === sid && x.playerId === pid && SEAT_STATES.includes(x.state));
    return b ? { bookingId: b.id, state: b.state as T.BookingState, holdExpiresAt: null } : null;
  }

  private detail(db: Db, s: DbSession): T.SessionDetail {
    const me = this.meId(db);
    return {
      ...this.card(db, s), isHost: s.hostId === me, myBooking: this.myBooking(db, s.id, me),
      waitlisted: db.waitlist.some((w) => w.sessionId === s.id && w.playerId === me),
    };
  }

  private rotationView(db: Db, s: DbSession): T.RotationView {
    const games = this.gamesOf(db, s.id);
    const names: Record<string, string> = {};
    s.seats.forEach((pid) => (names[pid] = db.players[pid].name));
    const current = games.find((g) => g.status !== 'CONFIRMED' && g.status !== 'VOID');
    return {
      sessionId: s.id, status: s.status, mode: s.mode, totalRounds: s.totalRounds, currentRound: current?.round ?? null,
      seats: s.seats, names, hostId: s.hostId, standings: this.standings(games, s.seats),
      rounds: games.map((g) => ({
        round: g.round, gameId: g.id, teamA: g.a, teamB: g.b, resting: s.seats.filter((p) => !g.a.includes(p) && !g.b.includes(p)),
        status: g.status, scoreA: g.sa, scoreB: g.sb, submittedBy: g.submittedBy,
      })),
    };
  }

  private standings(games: DbGame[], seats: string[]): T.Standing[] {
    const acc: Record<string, T.Standing> = {};
    seats.forEach((p) => (acc[p] = { playerId: p, wins: 0, played: 0, pointsFor: 0, pointDifference: 0 }));
    games.filter((g) => g.status === 'CONFIRMED').forEach((g) => {
      const tally = (p: string, own: number, opp: number) => {
        const a = acc[p];
        if (!a) return;
        a.wins += own > opp ? 1 : 0; a.played++; a.pointsFor += own; a.pointDifference += own - opp;
      };
      g.a.forEach((p) => tally(p, g.sa!, g.sb!));
      g.b.forEach((p) => tally(p, g.sb!, g.sa!));
    });
    return Object.values(acc).sort((x, y) => y.wins - x.wins || y.pointDifference - x.pointDifference || y.pointsFor - x.pointsFor
      || seats.indexOf(x.playerId) - seats.indexOf(y.playerId));
  }

  private gamesOf(db: Db, sid: string): DbGame[] {
    return Object.values(db.games).filter((g) => g.sessionId === sid).sort((a, b) => a.round - b.round);
  }

  // ---------- auth & profile ----------

  requestOtp = (phone: string) => this.run(() => {
    if (!/^\+?[0-9 ]{7,16}$/.test(phone.trim())) fail(422, 'INVALID_PHONE', 'Enter a valid phone number');
  });

  verifyOtp = (phone: string, code: string) => this.run((db) => {
    if (code !== DEMO_OTP) fail(401, 'INVALID_CODE', 'That code is not right. In the demo it is 123456.');
    const existing = Object.values(db.players).find((p) => p.phone === phone.trim());
    const p = existing ?? { id: `me_${id()}`, phone: phone.trim(), name: '', city: '', r: 1500, rd: 350, sig: 0.06, n: 0, peak: 1500, floor: null, hist: [], onboarded: false, sim: false, reliability: 100 };
    db.players[p.id] = p;
    db.me = p.id;
    return { token: `demo.${p.id}`, playerId: p.id };
  }, true);

  me = () => this.run((db) => {
    const p = this.playerRow(db, this.meId(db));
    return { playerId: p.id, displayName: p.name || null, city: p.city || null, onboarded: p.onboarded, verifiedHost: true };
  });

  onboard = (displayName: string, city: string, answers: T.Answers) => this.run((db) => {
    const p = this.playerRow(db, this.meId(db));
    if (p.onboarded) fail(409, 'ALREADY_ONBOARDED', 'You already completed the level questionnaire');
    const seed = seedRating(answers);
    Object.assign(p, { name: displayName.trim(), city: city.trim(), r: seed.rating, rd: seed.rd, peak: seed.rating, floor: bandOf(seed.rating).min > 0 ? bandOf(seed.rating).min : 0, onboarded: true });
    return this.ratingView(p);
  }, true);

  rating = (pid: string) => this.run((db) => this.ratingView(this.playerRow(db, pid)));
  history = (pid: string) => this.run((db) => this.playerRow(db, pid).hist);
  player = (pid: string) => this.run((db) => {
    const p = this.playerRow(db, pid);
    return { playerId: p.id, displayName: p.name, rating: this.ratingView(p), reliability: p.reliability };
  });

  headToHead = (pid: string) => this.run((db) => {
    const map: Record<string, T.HeadToHead> = {};
    const row = (other: string) => (map[other] ??= { opponentId: other, displayName: db.players[other].name, against: { played: 0, won: 0 }, with: { played: 0, won: 0 } });
    Object.values(db.games).filter((g) => g.status === 'CONFIRMED' && (g.a.includes(pid) || g.b.includes(pid))).forEach((g) => {
      const onA = g.a.includes(pid);
      const won = onA ? g.sa! > g.sb! : g.sb! > g.sa!;
      const partner = (onA ? g.a : g.b).find((x) => x !== pid)!;
      (onA ? g.b : g.a).forEach((o) => { const r = row(o); r.against.played++; if (won) r.against.won++; });
      const r = row(partner); r.with.played++; if (won) r.with.won++;
    });
    return Object.values(map).sort((x, y) => y.against.played + y.with.played - (x.against.played + x.with.played));
  });

  // ---------- discovery & booking ----------

  discover = (city: string, days: number, eligibleOnly: boolean) => this.run((db) => {
    this.meId(db);
    const now = this.now().getTime();
    const until = now + days * 86_400_000;
    return Object.values(db.sessions)
      .filter((s) => !s.clubId && s.city.toLowerCase() === city.trim().toLowerCase() && ['OPEN', 'FULL'].includes(s.status))
      .filter((s) => { const t = Date.parse(s.startsAt); return t > now && t < until; })
      .sort((a, b) => a.startsAt.localeCompare(b.startsAt))
      .map((s) => this.card(db, s))
      .filter((c) => c.eligible || !eligibleOnly);
  });

  session = (sid: string) => this.run((db) => this.detail(db, this.sessionRow(db, sid)));

  myGames = () => this.run((db) => {
    const me = this.meId(db);
    const out: T.MyGame[] = [];
    Object.values(db.sessions).forEach((s) => {
      const booking = this.myBooking(db, s.id, me);
      const played = s.seats.includes(me);
      if (booking || played) out.push({ booking, session: this.card(db, s), role: 'PLAYER' });
      else if (s.hostId === me && s.status !== 'CANCELLED') out.push({ booking: null, session: this.card(db, s), role: 'HOST' });
    });
    return out.sort((a, b) => b.session.startsAt.localeCompare(a.session.startsAt));
  });

  book = (sid: string, key: string) => this.run((db) => {
    const me = this.meId(db);
    const prior = db.idempotency[`${me}:${key}`];
    if (prior) return prior;
    const s = this.sessionRow(db, sid);
    const p = this.playerRow(db, me);
    if (!['OPEN', 'FULL'].includes(s.status)) fail(409, 'SESSION_CLOSED', `Session is ${s.status.toLowerCase()}`);
    if (!isEligible(p.r, p.peak, null, s.bandMin, s.bandMax)) fail(422, 'NOT_ELIGIBLE', "Your rating is outside this session's band");
    if (this.myBooking(db, sid, me)) fail(409, 'ALREADY_BOOKED', 'You already have a seat in this session');
    if (s.clubId && !db.clubs[s.clubId]?.members.includes(me)) fail(403, 'CLUB_ONLY', 'This session is for club members');
    let res: T.BookingResponse;
    if (this.card(db, s).spotsLeft <= 0) {
      if (!db.waitlist.some((w) => w.sessionId === sid && w.playerId === me)) db.waitlist.push({ sessionId: sid, playerId: me, at: this.now().toISOString() });
      res = { bookingId: null, state: 'WAITLISTED', waitlisted: true, paymentClientSecret: null, holdExpiresAt: null };
    } else {
      const bid = `b_${id()}`;
      db.bookings[bid] = { id: bid, sessionId: sid, playerId: me, state: 'CONFIRMED', createdAt: this.now().toISOString() };
      this.refreshFull(db, s);
      res = { bookingId: bid, state: 'CONFIRMED', waitlisted: false, paymentClientSecret: null, holdExpiresAt: null };
    }
    db.idempotency[`${me}:${key}`] = res;
    return res;
  }, true);

  resumePayment = (bookingId: string) => this.run((db) => {
    const b = db.bookings[bookingId] ?? fail(404, 'NOT_FOUND', 'Booking not found');
    return { bookingId: b.id, state: b.state, waitlisted: false, paymentClientSecret: null, holdExpiresAt: null };
  });

  cancelBooking = (bookingId: string) => this.run((db) => {
    const me = this.meId(db);
    const b = db.bookings[bookingId];
    if (!b || b.playerId !== me) return fail(404, 'NOT_FOUND', 'Booking not found');
    const s = this.sessionRow(db, b.sessionId);
    if (!['OPEN', 'FULL'].includes(s.status)) fail(409, 'SESSION_STARTED', 'The session has already started');
    const hours = (Date.parse(s.startsAt) - this.now().getTime()) / 3_600_000;
    const outcome = hours > 24 ? 'FULL_REFUND' : hours > 6 ? 'CREDIT' : 'NO_REFUND';
    b.state = 'CANCELLED';
    this.promoteWaitlist(db, s);
    this.refreshFull(db, s);
    return { outcome };
  }, true);

  private promoteWaitlist(db: Db, s: DbSession) {
    const next = db.waitlist.findIndex((w) => w.sessionId === s.id);
    if (next < 0) return;
    const [w] = db.waitlist.splice(next, 1);
    const bid = `b_${id()}`;
    db.bookings[bid] = { id: bid, sessionId: s.id, playerId: w.playerId, state: 'CONFIRMED', createdAt: this.now().toISOString() };
  }

  private refreshFull(db: Db, s: DbSession) {
    if (s.status !== 'OPEN' && s.status !== 'FULL') return;
    s.status = this.card(db, s).spotsLeft <= 0 ? 'FULL' : 'OPEN';
  }

  // ---------- hosting & live session ----------

  venues = (city: string) => this.run((db) => db.venues.filter((v) => v.city.toLowerCase() === city.trim().toLowerCase()));

  createSession = (req: T.CreateSession) => this.run((db) => {
    const me = this.meId(db);
    if (Date.parse(req.startsAt) <= this.now().getTime()) fail(422, 'START_IN_PAST', 'Pick a time in the future');
    if (req.capacity < 4 || req.capacity > 8) fail(422, 'INVALID_CAPACITY', 'A court takes 4 to 8 players');
    const venue = db.venues.find((v) => v.id === req.venueId) ?? fail(404, 'NOT_FOUND', 'Venue not found');
    if (req.clubId && !db.clubs[req.clubId]?.members.includes(me)) fail(403, 'CLUB_ONLY', 'You are not in this club');
    const bounds = storedBounds(bandByCode(req.band));
    const s: DbSession = {
      id: `s_${id()}`, venueId: venue.id, city: venue.city, court: req.courtLabel, hostId: me, startsAt: req.startsAt, endsAt: req.endsAt,
      band: req.band, bandMin: bounds.min, bandMax: bounds.max, mode: req.mode, capacity: req.capacity, totalRounds: req.totalRounds,
      priceMinor: req.priceMinor, currency: req.currency, status: 'OPEN', clubId: req.clubId, seats: [], completedAt: null,
    };
    db.sessions[s.id] = s;
    return this.detail(db, s);
  }, true);

  checkInCode = (sid: string) => this.run((db) => {
    const s = this.sessionRow(db, sid);
    if (s.hostId !== this.meId(db)) fail(403, 'FORBIDDEN', 'Only the host can show the check-in code');
    return { token: this.token(sid) };
  });

  private token = (sid: string) => `RP-${sid.slice(2, 8).toUpperCase()}`;

  checkIn = (sid: string, token: string) => this.run((db) => {
    const me = this.meId(db);
    if (token.trim().toUpperCase() !== this.token(sid)) fail(403, 'FORBIDDEN', 'Invalid check-in code');
    const b = Object.values(db.bookings).find((x) => x.sessionId === sid && x.playerId === me && x.state === 'CONFIRMED');
    if (!b) fail(409, 'NO_CONFIRMED_BOOKING', 'No confirmed booking to check in');
    b!.state = 'CHECKED_IN';
  }, true);

  start = (sid: string) => this.run((db) => {
    const s = this.sessionRow(db, sid);
    if (s.hostId !== this.meId(db)) fail(403, 'FORBIDDEN', 'Only the host can start the session');
    this.startInternal(db, s);
    return this.rotationView(db, s);
  }, true);

  private startInternal(db: Db, s: DbSession) {
    if (!['OPEN', 'FULL'].includes(s.status)) fail(409, 'INVALID_STATE', `Session is ${s.status.toLowerCase()}`);
    const present = Object.values(db.bookings).filter((b) => b.sessionId === s.id && b.state === 'CHECKED_IN').map((b) => b.playerId);
    if (present.length < 4) fail(409, 'NOT_ENOUGH_PLAYERS', 'At least 4 checked-in players are needed');
    Object.values(db.bookings).filter((b) => b.sessionId === s.id && b.state === 'CONFIRMED').forEach((b) => {
      b.state = 'NO_SHOW';
      db.players[b.playerId].reliability = Math.max(0, db.players[b.playerId].reliability - 10);
    });
    s.seats = [...present].sort((a, b) => db.players[b].r - db.players[a].r);
    const rounds = s.mode === 'LADDER'
      ? ladderSchedule(s.seats.length, s.totalRounds)
      : [climbNextRound(1, s.seats.length, [], s.seats.map((_, i) => i + 1))];
    rounds.forEach((r) => this.addGame(db, s, r));
    s.status = 'IN_PROGRESS';
  }

  private addGame(db: Db, s: DbSession, r: { round: number; a: [number, number]; b: [number, number] }) {
    const gid = `g_${id()}`;
    db.games[gid] = {
      id: gid, sessionId: s.id, round: r.round, a: [s.seats[r.a[0] - 1], s.seats[r.a[1] - 1]], b: [s.seats[r.b[0] - 1], s.seats[r.b[1] - 1]],
      sa: null, sb: null, status: 'SCHEDULED', submittedBy: null, submissionId: null,
    };
  }

  rotation = (sid: string) => this.run((db) => this.rotationView(db, this.sessionRow(db, sid)));

  private liveGame(db: Db, gameId: string): { s: DbSession; g: DbGame } {
    const g = db.games[gameId] ?? fail(404, 'NOT_FOUND', 'Game not found');
    const s = this.sessionRow(db, g.sessionId);
    if (s.status !== 'IN_PROGRESS') fail(409, 'SESSION_NOT_LIVE', 'This session is not live');
    return { s, g };
  }

  submitScore = (gameId: string, a: number, b: number, submissionId: string) => this.run((db) => {
    const me = this.meId(db);
    const { s, g } = this.liveGame(db, gameId);
    if (g.submissionId === submissionId) return;
    if (![...g.a, ...g.b].includes(me)) fail(403, 'FORBIDDEN', 'Only players in this game can submit its score');
    if (g.status === 'CONFIRMED' || g.status === 'VOID') fail(409, 'GAME_CLOSED', 'This game is already settled');
    this.validate(a, b);
    Object.assign(g, { sa: a, sb: b, status: 'SUBMITTED', submittedBy: me, submissionId });
    // Demo: a simulated opponent confirms straight away (the real app waits for a person).
    this.confirmInternal(db, s, g);
  }, true);

  confirmScore = (gameId: string) => this.run((db) => {
    const me = this.meId(db);
    const { s, g } = this.liveGame(db, gameId);
    if (g.status !== 'SUBMITTED') fail(409, 'NOTHING_TO_CONFIRM', 'There is no score waiting for confirmation');
    if (g.a.includes(me) === g.a.includes(g.submittedBy!)) fail(403, 'FORBIDDEN', 'Only an opponent can confirm');
    this.confirmInternal(db, s, g);
  }, true);

  disputeScore = (gameId: string) => this.run((db) => {
    const { g } = this.liveGame(db, gameId);
    if (g.status !== 'SUBMITTED') fail(409, 'NOTHING_TO_DISPUTE', 'There is no score to dispute');
    g.status = 'DISPUTED';
  }, true);

  resolveScore = (gameId: string, a: number, b: number) => this.run((db) => {
    const { s, g } = this.liveGame(db, gameId);
    if (s.hostId !== this.meId(db)) fail(403, 'FORBIDDEN', 'Only the host can resolve scores');
    this.validate(a, b);
    Object.assign(g, { sa: a, sb: b });
    this.confirmInternal(db, s, g);
  }, true);

  private validate(a: number, b: number) {
    if (![a, b].every((x) => Number.isInteger(x) && x >= 0 && x <= 15)) fail(422, 'INVALID_SCORE', 'Scores run from 0 to 15');
    if (a === b) fail(422, 'INVALID_SCORE', "Games can't end tied. Play a sudden point.");
  }

  private confirmInternal(db: Db, s: DbSession, g: DbGame) {
    g.status = 'CONFIRMED';
    const games = this.gamesOf(db, s.id);
    if (!games.every((x) => x.status === 'CONFIRMED' || x.status === 'VOID')) return;
    if (s.mode === 'CLIMB' && games.length < s.totalRounds) {
      const history = games.map((x) => ({ rest: s.seats.map((p, i) => (x.a.includes(p) || x.b.includes(p) ? 0 : i + 1)).filter(Boolean) }));
      const standings = this.standings(games, s.seats).map((st) => s.seats.indexOf(st.playerId) + 1);
      this.addGame(db, s, climbNextRound(games.length + 1, s.seats.length, history, standings));
      return;
    }
    this.complete(db, s);
  }

  private complete(db: Db, s: DbSession) {
    s.status = 'COMPLETED';
    s.completedAt = this.now().toISOString();
    const played = this.gamesOf(db, s.id).filter((g) => g.status === 'CONFIRMED');
    if (!played.length) return;
    const pre: Record<string, RatingState> = {};
    s.seats.forEach((p) => { const x = db.players[p]; pre[p] = { r: x.r, rd: x.rd, sig: x.sig, n: x.n }; });
    const rated: RatedGame[] = played.map((g) => ({ id: g.id, round: g.round, teamA: g.a as [string, string], teamB: g.b as [string, string], scoreA: g.sa!, scoreB: g.sb! }));
    const out = rateSession(pre, rated);
    db.reveals[s.id] = {};
    Object.entries(out).forEach(([pid, o]) => {
      const p = db.players[pid];
      Object.assign(p, { r: o.after.r, rd: o.after.rd, sig: o.after.sig, n: o.after.n, peak: Math.max(p.peak, o.after.r) });
      this.progress(p);
      p.hist.push({ sessionId: s.id, before: o.before.r, after: o.after.r, at: s.completedAt! });
      db.reveals[s.id][pid] = { sessionId: s.id, ratingBefore: o.before.r, ratingAfter: o.after.r, capped: o.capped, games: o.games.map((x) => ({ ...x })) };
    });
  }

  /** Mirrors RatingProgression: promotion after 2 consecutive sessions above the band ceiling. */
  private progress(p: DbPlayer) {
    const official = bandOf(p.floor ?? p.r);
    const reached = bandOf(p.r);
    if (reached.min > official.min) {
      p.streak = (p.streak ?? 0) + 1;
      if (p.streak >= 2) { p.floor = reached.min; p.streak = 0; }
    } else {
      p.streak = 0;
      if (reached.min < official.min) p.floor = Number.isFinite(reached.min) ? reached.min : 0;
    }
  }

  completeSession = (sid: string) => this.run((db) => {
    const s = this.sessionRow(db, sid);
    if (s.hostId !== this.meId(db)) fail(403, 'FORBIDDEN', 'Only the host can end the session');
    if (s.status !== 'IN_PROGRESS') fail(409, 'INVALID_STATE', 'The session is not live');
    this.gamesOf(db, sid).filter((g) => g.status !== 'CONFIRMED').forEach((g) => (g.status = 'VOID'));
    this.complete(db, s);
  }, true);

  cancelSession = (sid: string) => this.run((db) => {
    const s = this.sessionRow(db, sid);
    if (s.hostId !== this.meId(db)) fail(403, 'FORBIDDEN', 'Only the host can cancel');
    if (!['OPEN', 'FULL'].includes(s.status)) fail(409, 'INVALID_STATE', 'Only sessions that have not started can be cancelled');
    s.status = 'CANCELLED';
    Object.values(db.bookings).filter((b) => b.sessionId === sid && SEAT_STATES.includes(b.state)).forEach((b) => (b.state = 'CANCELLED'));
  }, true);

  reveal = (sid: string) => this.run((db) => db.reveals[sid]?.[this.meId(db)] ?? fail(404, 'NOT_RATED_YET', 'Ratings for this session are not ready yet'));

  // ---------- clubs ----------

  private clubView(db: Db, c: Db['clubs'][string]): T.Club {
    return { id: c.id, name: c.name, city: c.city, memberCount: c.members.length, inviteCode: c.inviteCode, isAdmin: c.adminId === db.me };
  }

  clubs = () => this.run((db) => { const me = this.meId(db); return Object.values(db.clubs).filter((c) => c.members.includes(me)).map((c) => this.clubView(db, c)); });

  club = (cid: string) => this.run((db) => {
    const me = this.meId(db);
    const c = db.clubs[cid] ?? fail(404, 'NOT_FOUND', 'Club not found');
    if (!c.members.includes(me)) fail(403, 'CLUB_ONLY', 'Join the club to see it');
    return {
      ...this.clubView(db, c),
      members: c.members.map((p) => db.players[p]).sort((a, b) => b.r - a.r).map((p) => ({ playerId: p.id, displayName: p.name, rating: Math.round(p.r), provisional: isProvisional(p.n) })),
      sessions: Object.values(db.sessions).filter((s) => s.clubId === cid && ['OPEN', 'FULL', 'IN_PROGRESS'].includes(s.status))
        .sort((a, b) => a.startsAt.localeCompare(b.startsAt)).map((s) => this.card(db, s)),
    };
  });

  createClub = (name: string, city: string) => this.run((db) => {
    const me = this.meId(db);
    if (name.trim().length < 3) fail(422, 'INVALID_NAME', 'Give the club a name of at least 3 characters');
    const c = { id: `c_${id()}`, name: name.trim(), city: city.trim(), adminId: me, members: [me], inviteCode: id().slice(0, 6).toUpperCase() };
    db.clubs[c.id] = c;
    return this.clubView(db, c);
  }, true);

  joinClub = (code: string) => this.run((db) => {
    const me = this.meId(db);
    const c = Object.values(db.clubs).find((x) => x.inviteCode === code.trim().toUpperCase()) ?? fail(404, 'INVALID_CODE', 'No club has that invite code');
    if (!c.members.includes(me)) c.members.push(me);
    return this.clubView(db, c);
  }, true);

  // ---------- request a session ----------

  private requestView(db: Db, r: Db['requests'][string]): T.SessionRequest {
    const venue = db.venues.find((v) => v.id === r.venueId)!;
    return { id: r.id, venueId: r.venueId, venueName: venue.name, startsAt: r.startsAt, band: r.band, interested: r.interested.length,
      threshold: REQUEST_THRESHOLD, joined: r.interested.includes(db.me ?? ''), sessionId: r.sessionId };
  }

  sessionRequests = (city: string) => this.run((db) => Object.values(db.requests)
    .filter((r) => db.venues.find((v) => v.id === r.venueId)?.city.toLowerCase() === city.trim().toLowerCase())
    .filter((r) => Date.parse(r.startsAt) > this.now().getTime())
    .sort((a, b) => a.startsAt.localeCompare(b.startsAt)).map((r) => this.requestView(db, r)));

  createSessionRequest = (venueId: string, startsAt: string, band: BandCode) => this.run((db) => {
    const me = this.meId(db);
    if (Date.parse(startsAt) <= this.now().getTime()) fail(422, 'START_IN_PAST', 'Pick a time in the future');
    const r = { id: `r_${id()}`, venueId, startsAt, band, interested: [me], sessionId: null as string | null };
    db.requests[r.id] = r;
    return this.requestView(db, r);
  }, true);

  joinSessionRequest = (rid: string) => this.run((db) => {
    const me = this.meId(db);
    const r = db.requests[rid] ?? fail(404, 'NOT_FOUND', 'Request not found');
    if (!r.interested.includes(me)) r.interested.push(me);
    if (!r.sessionId && r.interested.length >= REQUEST_THRESHOLD) {
      // Spec §4.2: the session auto-creates once 4 players commit, and they are all booked in.
      const venue = db.venues.find((v) => v.id === r.venueId)!;
      const bounds = storedBounds(bandByCode(r.band));
      const s: DbSession = {
        id: `s_${id()}`, venueId: venue.id, city: venue.city, court: 'Court 1', hostId: db.houseHostId,
        startsAt: r.startsAt, endsAt: new Date(Date.parse(r.startsAt) + 7_200_000).toISOString(), band: r.band,
        bandMin: bounds.min, bandMax: bounds.max, mode: 'LADDER', capacity: 6, totalRounds: 9, priceMinor: 1100, currency: 'GBP',
        status: 'OPEN', clubId: null, seats: [], completedAt: null,
      };
      db.sessions[s.id] = s;
      r.interested.forEach((pid) => { const bid = `b_${id()}`; db.bookings[bid] = { id: bid, sessionId: s.id, playerId: pid, state: 'CONFIRMED', createdAt: this.now().toISOString() }; });
      r.sessionId = s.id;
    }
    return this.requestView(db, r);
  }, true);

  registerPushToken = async () => undefined;

  // ---------- growth (Phases 2-4) ----------

  currentSeason = async () => {
    const [start, end] = seasonWindow(this.now());
    return { name: `Season ${start.toISOString().slice(0, 10)}`, startsAt: start.toISOString(), endsAt: end.toISOString(), status: 'ACTIVE' };
  };

  seasonRating = () => this.run((db) => ({ seasonEndRating: seasonEndRating(this.playerRow(db, this.meId(db)).r) }));

  leaderboard = (city: string | null, bandMin: number) => this.run((db) => Object.values(db.players)
    .filter((p) => p.r >= bandMin && p.r < bandMin + 100 && (!city || p.city === city))
    .sort((a, b) => b.r - a.r).slice(0, 50)
    .map((p): T.LeaderboardEntry => ({ playerId: p.id, displayName: p.name, rating: Math.round(p.r), gamesPlayed: p.n })));

  myBadges = () => this.run((db) => {
    const me = this.meId(db);
    const sessions = Object.values(db.sessions).filter((s) => s.status === 'COMPLETED'
      && Object.values(db.bookings).some((b) => b.sessionId === s.id && b.playerId === me)).length;
    return badges({ sessionsPlayed: sessions, roundsPlayed: 0, roundsAvailable: 0, winsWithTopPartner: 0, giantKillerWins: 0, sessionsWon: 0, weeksPlayed: 0 });
  });

  myStreak = () => this.run((db) => {
    const me = this.meId(db);
    const weeks = Object.values(db.sessions)
      .filter((s) => s.status === 'COMPLETED' && Object.values(db.bookings).some((b) => b.sessionId === s.id && b.playerId === me))
      .map((s) => { const d = new Date(s.startsAt); d.setHours(0, 0, 0, 0); d.setDate(d.getDate() - ((d.getDay() + 6) % 7)); return d; });
    return { weeks: streakWeeks(weeks) };
  });

  rateTeammate = async () => undefined;

  teammateSummary = () => this.run((db) => {
    const p = this.playerRow(db, this.meId(db));
    return { punctuality: 4.5, sportsmanship: 4.7, levelAccuracy: 4.4, reliability: reliability(0, 0) || p.reliability };
  });

  sandbagging = async () => ({ flag: null, reason: null });

  addFriend = (friendId: string) => this.run((db) => {
    const me = this.meId(db);
    const list = this.friends.get(me) ?? [];
    if (!list.includes(friendId)) list.push(friendId);
    this.friends.set(me, list);
  }, true);

  myFriends = () => this.run((db) => [...(this.friends.get(this.meId(db)) ?? [])]);

  playedWith = () => this.run((db) => {
    const me = this.meId(db);
    const others = new Set<string>();
    Object.values(db.games).filter((g) => [...g.a, ...g.b].includes(me))
      .forEach((g) => [...g.a, ...g.b].forEach((pid) => { if (pid !== me) others.add(pid); }));
    return [...others];
  });

  postMessage = (sessionId: string, body: string) => this.run((db) => {
    const me = this.meId(db);
    const m: T.SessionMessage = { id: `m_${id()}`, authorId: me, body, createdAt: this.now().toISOString() };
    this.messages.set(sessionId, [...(this.messages.get(sessionId) ?? []), m]);
    return { id: m.id };
  }, true);

  sessionMessages = (sessionId: string) => this.run(() => [...(this.messages.get(sessionId) ?? [])]);

  referralCode = () => this.run((db) => ({ code: `RP-${this.meId(db).slice(-6).toUpperCase()}` }));

  applyReferral = async () => undefined;

  wallet = () => this.run((db) => ({ balanceMinor: walletBalance([this.walletCredits.get(this.meId(db)) ?? 0]) }));

  buyPack = (singleSeatPriceMinor: number) => this.run((db) => {
    const me = this.meId(db);
    const price = packPrice(singleSeatPriceMinor);
    this.packs.set(me, (this.packs.get(me) ?? 0) + 10);
    this.walletCredits.set(me, (this.walletCredits.get(me) ?? 0) - price);
    return { id: `pack_${id()}` };
  }, true);

  consumePackCredit = () => this.run((db) => {
    const me = this.meId(db);
    const left = this.packs.get(me) ?? 0;
    if (left <= 0) return { consumed: false };
    this.packs.set(me, left - 1);
    return { consumed: true };
  }, true);

  premium = () => this.run((db) => {
    const active = this.premiumMembers.has(this.meId(db));
    return { active, freeCancellations: active, guestPassAvailable: active, guestPassesUsedThisMonth: 0 };
  });

  subscribePremium = () => this.run((db) => { this.premiumMembers.add(this.meId(db)); }, true);

  createLeague = (name: string, city: string, band: string) => this.run(() => {
    const l = { id: `l_${id()}`, name, city, band, entries: [] as T.LeagueEntry[] };
    this.leagues.set(l.id, l);
    return { id: l.id };
  }, true);

  leagueStandings = (leagueId: string) => this.run(() => leagueStandings(this.leagues.get(leagueId)?.entries ?? []));

  linkConnectAccount = (stripeAccountId: string, revenueShareBasisPoints: number) => this.run((db) => {
    this.connect.set(this.meId(db), { stripeAccountId, revenueShareBasisPoints });
  }, true);

  hostPayout = (sessionRevenueMinor: number) => this.run((db) => {
    const bp = this.connect.get(this.meId(db))?.revenueShareBasisPoints ?? 0;
    return { payoutMinor: hostPayoutMinor(sessionRevenueMinor, bp) };
  });

  enrollVerifiedHost = async () => undefined;

  venueDashboard = (venueId: string) => this.run((db) => {
    const sessions = Object.values(db.sessions).filter((s) => s.venueId === venueId);
    const booked = sessions.reduce((n, s) => n + Object.values(db.bookings)
      .filter((b) => b.sessionId === s.id && b.state === 'CONFIRMED').length, 0);
    return { utilisation: utilisation(booked * 2, Math.max(1, sessions.length * 2), 6), offPeakFillRate: 0, revenueMinor: 0 };
  });

  blockCourt = async () => ({ id: `cb_${id()}` });

  createCoachProfile = (bio: string, priceMinor: number) => this.run((db) => {
    const me = this.meId(db);
    const c: T.Coach = { id: `coach_${id()}`, playerId: me, displayName: db.players[me].name, bio, priceMinor };
    this.coachMap.set(c.id, c);
    return { id: c.id };
  }, true);

  coaches = () => this.run(() => [...this.coachMap.values()]);

  bookCoaching = async () => ({ id: `cbk_${id()}` });

  createPackage = async () => ({ id: `pkg_${id()}` });

  verifyRating = (playerId: string) => this.run((db) => {
    const p = this.playerRow(db, playerId);
    return { playerId, rating: Math.round(p.r), band: this.ratingView(p).band, provisional: p.n < 12,
      token: `demo-${playerId}-${Date.now()}`, expiresAt: new Date(this.now().getTime() + 7 * 86_400_000).toISOString() };
  });

  checkVerification = async () => ({ valid: true });

  // ---------- demo controls ----------

  demo = {
    /** Fills empty seats with nearby-rated simulated players, checks everyone in and starts now. */
    fillAndStartNow: (sid: string) => this.run((db) => {
      const me = this.meId(db);
      const s = this.sessionRow(db, sid);
      const seated = Object.values(db.bookings).filter((b) => b.sessionId === sid && SEAT_STATES.includes(b.state));
      const taken = new Set(seated.map((b) => b.playerId));
      const centre = (s.bandMin + Math.min(s.bandMax, 2400)) / 2;
      const pool = Object.values(db.players).filter((p) => p.sim && !taken.has(p.id)).sort((a, b) => Math.abs(a.r - centre) - Math.abs(b.r - centre));
      for (let i = seated.length; i < s.capacity && pool.length; i++) {
        const p = pool.shift()!;
        const bid = `b_${id()}`;
        db.bookings[bid] = { id: bid, sessionId: sid, playerId: p.id, state: 'CONFIRMED', createdAt: this.now().toISOString() };
      }
      Object.values(db.bookings).filter((b) => b.sessionId === sid && b.state === 'CONFIRMED').forEach((b) => (b.state = 'CHECKED_IN'));
      if (!Object.values(db.bookings).some((b) => b.sessionId === sid && b.playerId === me && b.state === 'CHECKED_IN') && s.hostId !== me) {
        fail(409, 'NOT_BOOKED', 'Book a seat first');
      }
      s.startsAt = this.now().toISOString();
      this.startInternal(db, s);
    }, true),

    /** Plays every game up to your next one with realistic simulated scores. */
    playOtherGames: (sid: string) => this.run((db) => {
      const me = this.meId(db);
      const s = this.sessionRow(db, sid);
      for (let guard = 0; guard < 40 && s.status === 'IN_PROGRESS'; guard++) {
        const g = this.gamesOf(db, sid).find((x) => x.status !== 'CONFIRMED' && x.status !== 'VOID');
        if (!g || [...g.a, ...g.b].includes(me)) break;
        const [a, b] = simulatedScore(db.players[g.a[0]].r + db.players[g.a[1]].r, db.players[g.b[0]].r + db.players[g.b[1]].r);
        Object.assign(g, { sa: a, sb: b });
        this.confirmInternal(db, s, g);
      }
    }, true),

    reset: async () => {
      this.db = seedDatabase(this.now());
      this.loading = Promise.resolve();
      await this.kv.set(KEY, JSON.stringify(this.db)).catch(() => undefined);
    },
  };
}

/** Winner reaches 15; closer team ratings give closer scores. */
export function simulatedScore(sumA: number, sumB: number, rnd: () => number = Math.random): [number, number] {
  const pA = 1 / (1 + 10 ** ((sumB / 2 - sumA / 2) / 400));
  const aWins = rnd() < pA;
  const gap = Math.abs(pA - 0.5);
  const loser = Math.max(3, Math.min(13, Math.round(12 - gap * 16 + (rnd() * 5 - 2.5))));
  return aWins ? [15, loser] : [loser, 15];
}
