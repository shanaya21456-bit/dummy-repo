import {
  seasonEndRating, seasonWindow, badges, streakWeeks, reliability, losesEarlyBooking, sessionMvp,
  sandbaggingFlag, packPrice, walletBalance, freeCancellation, guestPassAvailable, leagueStandings,
  hostPayoutMinor, utilisation, offPeakFillRate, verificationValid, nextCourt, roundsForDuration,
} from '../index';

describe('growth rules (mirror of GrowthDomain)', () => {
  it('pulls season-end ratings 25% toward the mean', () => {
    expect(seasonEndRating(1400)).toBeCloseTo(1425);
    expect(seasonEndRating(1600)).toBeCloseTo(1575);
  });

  it('uses 12-week season windows', () => {
    const [start, end] = seasonWindow(new Date('2026-03-02T10:00:00Z'));
    expect((end.getTime() - start.getTime()) / 86_400_000).toBe(84);
  });

  it('awards badges from stats', () => {
    expect(badges({ sessionsPlayed: 50, roundsPlayed: 9, roundsAvailable: 9, winsWithTopPartner: 10, giantKillerWins: 1, sessionsWon: 20, weeksPlayed: 0 }))
      .toEqual(['FIRST_50', 'GIANT_KILLER', 'IRON_LUNG', 'CHEMISTRY']);
  });

  it('counts consecutive-week streaks only', () => {
    expect(streakWeeks([new Date('2026-01-05'), new Date('2026-01-12'), new Date('2026-01-19'), new Date('2026-02-02')])).toBe(3);
  });

  it('scores reliability and early-booking loss', () => {
    expect(reliability(2, 1)).toBe(75);
    expect(losesEarlyBooking(3)).toBe(true);
    expect(losesEarlyBooking(2)).toBe(false);
  });

  it('flags sandbagging', () => {
    expect(sandbaggingFlag(21, 12, 0.2, 6)).toBe('POINTS_DROP_WITH_LOSSES');
    expect(sandbaggingFlag(21, 21, 0.9, 12)).toBe('DOMINATING_BAND_TOP');
    expect(sandbaggingFlag(21, 20, 0.5, 12)).toBeNull();
  });

  it('prices packs, wallet, premium and payouts', () => {
    expect(packPrice(1100)).toBe(9350);
    expect(walletBalance([1000, -500])).toBe(500);
    expect(freeCancellation(true)).toBe(true);
    expect(guestPassAvailable(true, 0)).toBe(true);
    expect(guestPassAvailable(true, 1)).toBe(false);
    expect(hostPayoutMinor(10000, 1000)).toBe(1000);
  });

  it('sorts league standings by wins then point difference', () => {
    const entries = [
      { playerId: 'a', wins: 2, played: 3, pointsFor: 100, pointsAgainst: 90 },
      { playerId: 'b', wins: 2, played: 3, pointsFor: 100, pointsAgainst: 80 },
      { playerId: 'c', wins: 3, played: 3, pointsFor: 80, pointsAgainst: 90 },
    ];
    expect(leagueStandings(entries).map((e) => e.playerId)).toEqual(['c', 'b', 'a']);
  });

  it('computes utilisation, off-peak fill, MVP, verification and formats', () => {
    expect(utilisation(6, 2, 6)).toBeCloseTo(0.5);
    expect(offPeakFillRate(4, 2)).toBe(0.5);
    expect(sessionMvp({ a: 1, mvp: 5 })).toBe('mvp');
    expect(verificationValid(false, new Date('2026-12-31'), new Date('2026-12-01'))).toBe(true);
    expect(verificationValid(true, new Date('2026-12-31'), new Date('2026-12-01'))).toBe(false);
    expect(roundsForDuration(90)).toBe(6);
    expect(roundsForDuration(120)).toBe(9);
    expect(roundsForDuration(180)).toBe(14);
    expect(nextCourt(0, true, 2)).toBe(0);
    expect(nextCourt(0, false, 2)).toBe(1);
  });
});
