/**
 * Growth domain rules for roadmap Phases 2-4 — the TS mirror of
 * backend/src/main/java/com/ratedplay/growth/GrowthDomain.java (spec §5, §4.5-4.10, §8).
 * Pure functions only; covered by src/growth/__tests__/growth.test.ts.
 */

/** Season end: ratings pull 25% toward the mean (1500). */
export const seasonEndRating = (rating: number): number => rating + 0.25 * (1500 - rating);

/** 12-week seasons anchored on Mondays (2026-01-05); returns [start, end). */
export const seasonWindow = (at: Date): [Date, Date] => {
  const anchor = Date.UTC(2026, 0, 5);
  const day = Math.floor((at.getTime() - anchor) / 86_400_000);
  const index = Math.floor(day / 84);
  const start = new Date(anchor + index * 84 * 86_400_000);
  return [start, new Date(start.getTime() + 84 * 86_400_000)];
};

export interface PlayerStats {
  sessionsPlayed: number; roundsPlayed: number; roundsAvailable: number;
  winsWithTopPartner: number; giantKillerWins: number; sessionsWon: number; weeksPlayed: number;
}

/** Badges earned from a player's aggregate stats. */
export const badges = (s: PlayerStats): string[] => {
  const out: string[] = [];
  if (s.sessionsPlayed >= 50) out.push('FIRST_50');
  if (s.giantKillerWins > 0) out.push('GIANT_KILLER');
  if (s.roundsAvailable > 0 && s.roundsPlayed >= s.roundsAvailable) out.push('IRON_LUNG');
  if (s.winsWithTopPartner >= 10) out.push('CHEMISTRY');
  return out;
};

/** Consecutive weeks played from week-start dates; a missed week breaks the streak. */
export const streakWeeks = (weekStarts: Date[]): number => {
  if (!weekStarts.length) return 0;
  const weeks = [...new Set(weekStarts.map((d) => d.getTime()))].sort((a, b) => a - b);
  let streak = 1, best = 1;
  for (let i = 1; i < weeks.length; i++) {
    streak = weeks[i] - weeks[i - 1] === 7 * 86_400_000 ? streak + 1 : 1;
    best = Math.max(best, streak);
  }
  return best;
};

/** Reliability from attendance: 100 minus 10 per no-show, minus 5 per late cancellation, floored at 0. */
export const reliability = (noShows: number, lateCancellations: number): number =>
  Math.max(0, 100 - 10 * noShows - 5 * lateCancellations);

/** Soft penalty: repeat no-shows lose early-booking access (3+ in 90 days). */
export const losesEarlyBooking = (noShows90d: number): boolean => noShows90d >= 3;

/** Session MVP: best aggregate point differential above expectation. */
export const sessionMvp = (diff: Record<string, number>): string | null => {
  let best: string | null = null, bestVal = -Infinity;
  for (const [k, v] of Object.entries(diff)) if (v > bestVal) { best = k; bestVal = v; }
  return best;
};

/** Anti-sandbagging (§3.10): returns a reason code, or null. */
export const sandbaggingFlag = (historicalPpg: number, recentPpg: number, recentWinRate: number, recentSessions: number): string | null => {
  if (recentSessions >= 5 && recentPpg < historicalPpg * 0.7 && recentWinRate < 0.35) return 'POINTS_DROP_WITH_LOSSES';
  if (recentSessions >= 10 && recentWinRate > 0.85) return 'DOMINATING_BAND_TOP';
  return null;
};

/** 10-session pack at 15% off the single-seat price. */
export const packPrice = (singleSeatPriceMinor: number): number => Math.round(singleSeatPriceMinor * 10 * 0.85);

/** Wallet balance: credits minus debits. */
export const walletBalance = (amounts: number[]): number => amounts.reduce((a, b) => a + b, 0);

/** Premium free-cancellation: premium members cancel free regardless of the window. */
export const freeCancellation = (premiumActive: boolean): boolean => premiumActive;

/** Monthly guest pass: one free guest seat per calendar month while premium is active. */
export const guestPassAvailable = (premiumActive: boolean, usedThisMonth: number): boolean => premiumActive && usedThisMonth < 1;

export interface LeagueEntry { playerId: string; wins: number; played: number; pointsFor: number; pointsAgainst: number }

/** 8-week band-league standings: wins, then point difference, then points scored. */
export const leagueStandings = (entries: LeagueEntry[]): LeagueEntry[] =>
  [...entries].sort((a, b) =>
    b.wins - a.wins || (b.pointsFor - b.pointsAgainst) - (a.pointsFor - a.pointsAgainst) || b.pointsFor - a.pointsFor);

/** Verified Host revenue share: host keeps shareBp basis points of the session take. */
export const hostPayoutMinor = (sessionRevenueMinor: number, revenueShareBasisPoints: number): number =>
  Math.floor(sessionRevenueMinor * revenueShareBasisPoints / 10_000);

/** Utilisation: booked seat-hours as a fraction of available court-hours (0..1). */
export const utilisation = (bookedSeatHours: number, availableCourtHours: number, seatsPerCourt: number): number => {
  if (availableCourtHours <= 0 || seatsPerCourt <= 0) return 0;
  return Math.min(1, bookedSeatHours / (availableCourtHours * seatsPerCourt));
};

/** Off-peak fill: fraction of off-peak sessions that reached at least 4 players. */
export const offPeakFillRate = (offPeakSessions: number, filled: number): number =>
  offPeakSessions === 0 ? 0 : filled / offPeakSessions;

/** A verification is valid while the rating is not provisional and the token has not expired. */
export const verificationValid = (provisional: boolean, expiresAt: Date | null, now: Date): boolean =>
  !provisional && expiresAt !== null && expiresAt.getTime() > now.getTime();

/** Multi-court: winners move up a court, losers move down. */
export const nextCourt = (courtIndex: number, won: boolean, courtCount: number): number =>
  Math.min(Math.max(0, courtIndex + (won ? -1 : 1)), courtCount - 1);

/** Session duration variants: rounds scale with the format. */
export const roundsForDuration = (minutes: number): number =>
  minutes <= 90 ? 6 : minutes >= 180 ? 14 : 9;
