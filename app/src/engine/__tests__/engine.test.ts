import { glicko2, rateSession, actualScore, idle, confidencePercent, RatedGame, RatingState } from '../rating';
import { ladderSchedule, climbNextRound } from '../schedule';
import { isEligible, pointsToNextBand } from '../bands';
import { seedRating } from '../questionnaire';

describe('rating engine (parity with Java backend)', () => {
  it('matches Glickman reference example', () => {
    const r = glicko2(1500, 200, 0.06, [{ r: 1400, rd: 30, s: 1 }, { r: 1550, rd: 100, s: 0 }, { r: 1700, rd: 300, s: 0 }]);
    expect(r.r).toBeCloseTo(1464.06, 1);
    expect(r.rd).toBeCloseTo(151.52, 1);
  });

  it('matches the Java SessionRatingCalculator output for the reference session', () => {
    const ratings = [1580, 1545, 1510, 1490, 1455, 1420];
    const games = [60, 48, 30, 9, 52, 4];
    const pre: Record<string, RatingState> = {};
    ratings.forEach((r, i) => (pre[`p${i + 1}`] = idle({ r, rd: games[i] < 12 ? 220 : games[i] < 41 ? 110 : 65, sig: 0.06, n: games[i] }, 1)));
    const scores = [[11, 15], [15, 6], [5, 15], [11, 15], [15, 6], [5, 15], [12, 15], [15, 12], [11, 15]];
    const rated: RatedGame[] = ladderSchedule(6, 9).map((r, i) => ({
      id: `g${i}`, round: r.round, teamA: [`p${r.a[0]}`, `p${r.a[1]}`], teamB: [`p${r.b[0]}`, `p${r.b[1]}`], scoreA: scores[i][0], scoreB: scores[i][1],
    }));
    const out = rateSession(pre, rated);
    const expected = [1570.5, 1525.7, 1505.2, 1499.0, 1493.6, 1379.0];
    expected.forEach((v, i) => expect(out[`p${i + 1}`].after.r).toBeCloseTo(v, 0));
  });

  it('uses the margin-aware score', () => {
    expect(actualScore(15, 13)).toBeCloseTo(0.884, 3);
    expect(actualScore(13, 15)).toBeCloseTo(0.116, 3);
  });

  it('maps deviation to confidence', () => {
    expect(confidencePercent(30)).toBe(100);
    expect(confidencePercent(350)).toBe(0);
  });
});

describe('scheduler', () => {
  it.each([4, 5, 6, 7, 8])('keeps games within one for %i players', (n) => {
    const s = ladderSchedule(n, 9, 150);
    const g = Array(n + 1).fill(0);
    s.forEach((r) => [...r.a, ...r.b].forEach((x) => g[x]++));
    const played = g.slice(1);
    expect(Math.max(...played) - Math.min(...played)).toBeLessThanOrEqual(1);
  });

  it('climb pairs 1st+4th against 2nd+3rd', () => {
    const r = climbNextRound(1, 4, [], [3, 1, 4, 2]);
    expect(r.a).toEqual([3, 2]);
    expect(r.b).toEqual([1, 4]);
  });
});

describe('policies', () => {
  it('blocks sandbagging via 90-day peak', () => {
    expect(isEligible(1520, 1700, null, 1400, 1600)).toBe(false);
    expect(isEligible(1640, 1640, null, 1400, 1600)).toBe(true);
    expect(pointsToNextBand(1572)).toBe(28);
  });

  it('seeds a beginner low with high uncertainty', () => {
    expect(seedRating({ years: 'UNDER_1', league: 'NONE', consistentBackhandClear: 'false', formation: 'SIDE_BY_SIDE', recentTournament: 'false', winRate: 'UNDER_30' }))
      .toEqual({ rating: 1040, rd: 300 });
  });
});
