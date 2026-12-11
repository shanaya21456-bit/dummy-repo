/**
 * TypeScript port of the backend rating engine (com.ratedplay.rating.engine).
 * Used by the offline demo backend and for client-side previews; the server stays authoritative.
 */
export const RATING = { tau: 0.5, minRd: 30, maxRd: 350, vol: 0.06, winWeight: 0.75, provisionalGames: 12, establishedGames: 41, sessionCap: 60 } as const;
const SCALE = 173.7178;
const CENTRE = 1500;

export interface RatingState { r: number; rd: number; sig: number; n: number }
export interface Opponent { r: number; rd: number; s: number }
export interface GlickoResult { r: number; rd: number; sig: number; contributions: number[]; expected: number[] }

const g = (phi: number) => 1 / Math.sqrt(1 + (3 * phi * phi) / (Math.PI * Math.PI));
const e = (mu: number, muJ: number, gj: number) => 1 / (1 + Math.exp(-gj * (mu - muJ)));

export function glicko2(r: number, rd: number, sig: number, opps: Opponent[]): GlickoResult {
  const mu = (r - CENTRE) / SCALE;
  const phi = rd / SCALE;
  if (opps.length === 0) {
    return { r, rd: Math.sqrt(phi * phi + sig * sig) * SCALE, sig, contributions: [], expected: [] };
  }
  const G: number[] = [];
  const Ex: number[] = [];
  let vInv = 0;
  let sum = 0;
  opps.forEach((o, i) => {
    G[i] = g(o.rd / SCALE);
    Ex[i] = e(mu, (o.r - CENTRE) / SCALE, G[i]);
    vInv += G[i] * G[i] * Ex[i] * (1 - Ex[i]);
    sum += G[i] * (o.s - Ex[i]);
  });
  const v = 1 / vInv;
  const delta = v * sum;
  const a = Math.log(sig * sig);
  const p2 = phi * phi;
  const d2 = delta * delta;
  const tau = RATING.tau;
  const f = (x: number) => {
    const ex = Math.exp(x);
    const den = p2 + v + ex;
    return (ex * (d2 - p2 - v - ex)) / (2 * den * den) - (x - a) / (tau * tau);
  };
  let A = a;
  let B: number;
  if (d2 > p2 + v) {
    B = Math.log(d2 - p2 - v);
  } else {
    let k = 1;
    while (f(a - k * tau) < 0) k++;
    B = a - k * tau;
  }
  let fA = f(A);
  let fB = f(B);
  for (let guard = 0; Math.abs(B - A) > 1e-6 && guard < 100; guard++) {
    const C = A + ((A - B) * fA) / (fB - fA);
    const fC = f(C);
    if (fC * fB <= 0) {
      A = B;
      fA = fB;
    } else {
      fA /= 2;
    }
    B = C;
    fB = fC;
  }
  const newSig = Math.exp(A / 2);
  const phiStar = Math.sqrt(p2 + newSig * newSig);
  const newPhi = 1 / Math.sqrt(1 / (phiStar * phiStar) + 1 / v);
  const contributions = opps.map((o, i) => newPhi * newPhi * G[i] * (o.s - Ex[i]) * SCALE);
  return { r: r + contributions.reduce((x, y) => x + y, 0), rd: newPhi * SCALE, sig: newSig, contributions, expected: Ex };
}

/** Spec §3.5: 75% win/loss, 25% share of points. */
export function actualScore(own: number, opp: number): number {
  if (own === opp || own < 0 || opp < 0) throw new Error(`Invalid score ${own}-${opp}`);
  return RATING.winWeight * (own > opp ? 1 : 0) + (1 - RATING.winWeight) * (own / (own + opp));
}

export type TeamStrategy = 'AVERAGE' | 'WEAKER_WEIGHTED';
export const teamRating = (s: TeamStrategy, a: number, b: number) =>
  s === 'WEAKER_WEIGHTED' ? 0.6 * Math.min(a, b) + 0.4 * Math.max(a, b) : (a + b) / 2;

export interface RatedGame { id: string; round: number; teamA: [string, string]; teamB: [string, string]; scoreA: number; scoreB: number }
export interface GameContribution { gameId: string; round: number; expected: number; actual: number; delta: number }
export interface PlayerOutcome { before: RatingState; after: RatingState; games: GameContribution[]; capped: boolean }

/** One Glicko-2 rating period per session against the pre-session snapshot (spec §3.7). */
export function rateSession(pre: Record<string, RatingState>, games: RatedGame[], strategy: TeamStrategy = 'AVERAGE'): Record<string, PlayerOutcome> {
  const out: Record<string, PlayerOutcome> = {};
  const ids = new Set<string>();
  games.forEach((x) => [...x.teamA, ...x.teamB].forEach((id) => ids.add(id)));
  ids.forEach((id) => {
    const me = pre[id];
    if (!me) throw new Error(`No pre-session rating for ${id}`);
    const mine = games.filter((x) => x.teamA.includes(id) || x.teamB.includes(id));
    const opps: Opponent[] = mine.map((x) => {
      const onA = x.teamA.includes(id);
      const own = onA ? x.teamA : x.teamB;
      const opp = onA ? x.teamB : x.teamA;
      const rd = Math.sqrt((pre[opp[0]].rd ** 2 + pre[opp[1]].rd ** 2) / 2);
      const r = me.r + teamRating(strategy, pre[opp[0]].r, pre[opp[1]].r) - teamRating(strategy, pre[own[0]].r, pre[own[1]].r);
      return { r, rd, s: onA ? actualScore(x.scoreA, x.scoreB) : actualScore(x.scoreB, x.scoreA) };
    });
    const res = glicko2(me.r, me.rd, me.sig, opps);
    const raw = res.r - me.r;
    const capped = me.n >= RATING.establishedGames && Math.abs(raw) > RATING.sessionCap;
    const k = capped ? RATING.sessionCap / Math.abs(raw) : 1;
    out[id] = {
      before: me,
      after: { r: me.r + raw * k, rd: clamp(res.rd, RATING.minRd, RATING.maxRd), sig: res.sig, n: me.n + opps.length },
      capped,
      games: mine.map((x, i) => ({ gameId: x.id, round: x.round, expected: res.expected[i], actual: opps[i].s, delta: res.contributions[i] * k })),
    };
  });
  return out;
}

/** Inactivity raises uncertainty, never lowers the rating (spec §3.9). One period = one week. */
export function idle(state: RatingState, weeks: number): RatingState {
  const phi = state.rd / SCALE;
  return { ...state, rd: Math.min(RATING.maxRd, Math.sqrt(phi * phi + weeks * state.sig * state.sig) * SCALE) };
}

export const confidencePercent = (rd: number) =>
  Math.round(((RATING.maxRd - clamp(rd, RATING.minRd, RATING.maxRd)) / (RATING.maxRd - RATING.minRd)) * 100);

export const isProvisional = (gamesPlayed: number) => gamesPlayed < RATING.provisionalGames;

const clamp = (x: number, lo: number, hi: number) => Math.max(lo, Math.min(hi, x));
