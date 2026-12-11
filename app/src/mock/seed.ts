import type * as T from '@/api/types';
import type { BandCode } from '@/engine/bands';
import { bandByCode, storedBounds } from '@/engine/bands';

export interface DbPlayer {
  id: string; phone: string | null; name: string; city: string; r: number; rd: number; sig: number; n: number;
  peak: number; floor: number | null; streak?: number; hist: T.HistoryPoint[]; onboarded: boolean; sim: boolean; reliability: number;
}
export interface DbSession {
  id: string; venueId: string; city: string; court: string; hostId: string; startsAt: string; endsAt: string;
  band: BandCode; bandMin: number; bandMax: number; mode: T.SessionMode; capacity: number; totalRounds: number;
  priceMinor: number; currency: string; status: T.SessionStatus; clubId: string | null; seats: string[]; completedAt: string | null;
}
export interface DbGame {
  id: string; sessionId: string; round: number; a: string[]; b: string[]; sa: number | null; sb: number | null;
  status: T.GameStatus; submittedBy: string | null; submissionId: string | null;
}
export interface Db {
  me: string | null;
  houseHostId: string;
  players: Record<string, DbPlayer>;
  venues: T.Venue[];
  sessions: Record<string, DbSession>;
  bookings: Record<string, { id: string; sessionId: string; playerId: string; state: string; createdAt: string }>;
  waitlist: { sessionId: string; playerId: string; at: string }[];
  games: Record<string, DbGame>;
  reveals: Record<string, Record<string, T.RatingReveal>>;
  clubs: Record<string, { id: string; name: string; city: string; adminId: string; members: string[]; inviteCode: string }>;
  requests: Record<string, { id: string; venueId: string; startsAt: string; band: BandCode; interested: string[]; sessionId: string | null }>;
  idempotency: Record<string, T.BookingResponse>;
}

const NAMES = ['Aisha', 'Ben', 'Chloe', 'Dev', 'Emma', 'Farid', 'Grace', 'Hiro', 'Isla', 'Jamal', 'Kate', 'Leo', 'Maya', 'Nikhil', 'Olivia',
  'Pavel', 'Quinn', 'Rosa', 'Sam', 'Tara', 'Umar', 'Vera', 'Will', 'Xin', 'Yusuf', 'Zoe', 'Arjun', 'Bea', 'Callum', 'Dina', 'Ethan', 'Fatima'];

/** Deterministic sample world: London, 3 venues, a week of sessions, one club and one open request. */
export function seedDatabase(now: Date): Db {
  let seed = 42;
  const rnd = () => ((seed = (seed * 1103515245 + 12345) & 0x7fffffff), seed / 0x7fffffff);
  const db: Db = { me: null, houseHostId: 'host_house', players: {}, venues: [], sessions: {}, bookings: {}, waitlist: [], games: {}, reveals: {}, clubs: {}, requests: {}, idempotency: {} };

  db.players[db.houseHostId] = { id: db.houseHostId, phone: null, name: 'Rated Play host', city: 'London', r: 1500, rd: 350, sig: 0.06, n: 0, peak: 1500, floor: null, hist: [], onboarded: true, sim: false, reliability: 100 };
  NAMES.forEach((name, i) => {
    const r = Math.round(1150 + rnd() * 750);
    const n = Math.round(4 + rnd() * 80);
    db.players[`sim_${i}`] = { id: `sim_${i}`, phone: null, name, city: 'London', r, rd: n < 12 ? 220 : n < 41 ? 110 : 65, sig: 0.06, n, peak: r, floor: null, hist: [], onboarded: true, sim: true, reliability: 85 + Math.round(rnd() * 15) };
  });
  db.venues = [
    { id: 'v_riverside', name: 'Riverside Sports Centre', city: 'London' },
    { id: 'v_kingsx', name: 'Kings Cross Leisure', city: 'London' },
    { id: 'v_canada', name: 'Canada Water Hall', city: 'London' },
  ];

  const sims = Object.values(db.players).filter((p) => p.sim);
  const at = (dayOffset: number, hour: number) => { const d = new Date(now); d.setDate(d.getDate() + dayOffset); d.setHours(hour, 0, 0, 0); return d; };
  const bands: BandCode[] = ['C', 'B', 'D', 'C', 'A', 'C', 'B'];
  let k = 0;
  const addSession = (start: Date, band: BandCode, venueId: string, clubId: string | null, fillTo: number) => {
    if (start.getTime() <= now.getTime() + 30 * 60_000) return;
    const b = storedBounds(bandByCode(band));
    const sid = `s_seed${k++}`;
    db.sessions[sid] = {
      id: sid, venueId, city: 'London', court: `Court ${1 + (k % 3)}`, hostId: db.houseHostId, startsAt: start.toISOString(),
      endsAt: new Date(start.getTime() + 7_200_000).toISOString(), band, bandMin: b.min, bandMax: b.max,
      mode: band === 'A' || band === 'B' ? 'CLIMB' : 'LADDER', capacity: 6, totalRounds: 9, priceMinor: band === 'D' ? 900 : 1100,
      currency: 'GBP', status: fillTo >= 6 ? 'FULL' : 'OPEN', clubId, seats: [], completedAt: null,
    };
    const fits = (clubId ? db.clubs[clubId].members.map((m) => db.players[m]) : sims)
      .filter((p) => p.r >= b.min - 50 && p.r < b.max + 50).sort(() => rnd() - 0.5).slice(0, fillTo);
    fits.forEach((p, i) => { const bid = `b_seed${k}_${i}`; db.bookings[bid] = { id: bid, sessionId: sid, playerId: p.id, state: 'CONFIRMED', createdAt: now.toISOString() }; });
    db.sessions[sid].status = fits.length >= 6 ? 'FULL' : 'OPEN';
  };

  db.clubs.c_smash = { id: 'c_smash', name: 'Thursday Smashers', city: 'London', adminId: 'sim_0', inviteCode: 'SMASH1',
    members: sims.filter((p) => p.r > 1350 && p.r < 1700).slice(0, 10).map((p) => p.id) };

  for (let d = 0; d < 7; d++) {
    const day = at(d, 0).getDay();
    const weekend = day === 0 || day === 6;
    (weekend ? [10, 12] : [19, 20]).forEach((h, j) =>
      addSession(at(d, h), bands[(d + j) % bands.length], db.venues[(d + j) % 3].id, null, 1 + Math.floor(rnd() * 5)));
    if (d === 2 || d === 4) addSession(at(d, 19), 'C', 'v_riverside', null, 6);
  }
  addSession(at(1, 20), 'C', 'v_kingsx', 'c_smash', 3);
  addSession(at(5, 20), 'C', 'v_kingsx', 'c_smash', 2);

  const sat = at(((6 - now.getDay() + 7) % 7) || 7, 9);
  db.requests.r_seed = { id: 'r_seed', venueId: 'v_canada', startsAt: sat.toISOString(), band: 'C',
    interested: sims.filter((p) => p.r >= 1400 && p.r < 1600).slice(0, 3).map((p) => p.id), sessionId: null };
  return db;
}
