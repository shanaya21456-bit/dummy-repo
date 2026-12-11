import { DemoApi, KV } from '../DemoApi';
import { ApiError } from '@/api/Api';
import { bandOf } from '@/engine/bands';

const memoryKv = (): KV => { const m = new Map<string, string>(); return { get: async (k) => m.get(k) ?? null, set: async (k, v) => void m.set(k, v) }; };
const answers = { years: 'THREE_TO_10', league: 'SOCIAL_LEAGUE', consistentBackhandClear: 'true', formation: 'MIXED', recentTournament: 'false', winRate: 'THIRTY_TO_50' };

async function signedIn() {
  const api = new DemoApi(memoryKv(), () => new Date('2026-12-14T09:00:00Z'), 0);
  await api.verifyOtp('+447700900123', '123456');
  const rating = await api.onboard('Pranay', 'London', answers);
  return { api, rating };
}

describe('DemoApi end-to-end', () => {
  it('onboards with a seed rating', async () => {
    const { rating } = await signedIn();
    expect(rating.rating).toBe(1100 + 220 + 80 + 120 + 40);
    expect(rating.provisional).toBe(true);
  });

  it('rejects a wrong one-time code', async () => {
    const api = new DemoApi(memoryKv(), () => new Date(), 0);
    await expect(api.verifyOtp('+447700900123', '000000')).rejects.toBeInstanceOf(ApiError);
  });

  it('books idempotently, plays a full session and reveals a new rating', async () => {
    const { api, rating } = await signedIn();
    const sessions = await api.discover('London', 7, true);
    const target = sessions.find((s) => s.spotsLeft > 0)!;
    expect(target).toBeDefined();
    const first = await api.book(target.sessionId, 'key-12345678');
    const again = await api.book(target.sessionId, 'key-12345678');
    expect(again.bookingId).toBe(first.bookingId);

    await api.demo!.fillAndStartNow(target.sessionId);
    let rot = await api.rotation(target.sessionId);
    expect(rot.status).toBe('IN_PROGRESS');

    const me = (await api.me()).playerId;
    for (let guard = 0; guard < 30 && rot.status === 'IN_PROGRESS'; guard++) {
      await api.demo!.playOtherGames(target.sessionId);
      rot = await api.rotation(target.sessionId);
      const cur = rot.rounds.find((r) => r.round === rot.currentRound);
      if (cur && [...cur.teamA, ...cur.teamB].includes(me)) {
        const mine = cur.teamA.includes(me);
        await api.submitScore(cur.gameId, mine ? 15 : 11, mine ? 11 : 15, `sub-${guard}`);
      }
      rot = await api.rotation(target.sessionId);
    }
    expect(rot.status).toBe('COMPLETED');
    const reveal = await api.reveal(target.sessionId);
    expect(reveal.ratingBefore).toBe(rating.currentRaw);
    expect(reveal.ratingAfter).toBeGreaterThan(reveal.ratingBefore);
    expect(reveal.games.reduce((t, g) => t + g.delta, 0)).toBeCloseTo(reveal.ratingAfter - reveal.ratingBefore, 6);
    expect((await api.history(me)).length).toBe(1);
    expect((await api.headToHead(me)).length).toBeGreaterThan(0);
  });

  it('refuses a tied score', async () => {
    const { api } = await signedIn();
    const s = (await api.discover('London', 7, true)).find((x) => x.spotsLeft > 0)!;
    await api.book(s.sessionId, 'key-abcdefgh');
    await api.demo!.fillAndStartNow(s.sessionId);
    await api.demo!.playOtherGames(s.sessionId);
    const rot = await api.rotation(s.sessionId);
    const cur = rot.rounds.find((r) => r.round === rot.currentRound)!;
    await expect(api.submitScore(cur.gameId, 10, 10, 'x')).rejects.toMatchObject({ code: 'INVALID_SCORE' });
  });

  it('creates a session from a request once 4 players commit', async () => {
    const { api } = await signedIn();
    const [req] = await api.sessionRequests('London');
    expect(req.interested).toBe(3);
    const joined = await api.joinSessionRequest(req.id);
    expect(joined.sessionId).not.toBeNull();
    const detail = await api.session(joined.sessionId!);
    expect(detail.myBooking?.state).toBe('CONFIRMED');
  });

  it('joins a club by invite code and sees its private sessions', async () => {
    const { api } = await signedIn();
    const club = await api.joinClub('smash1');
    const detail = await api.club(club.id);
    expect(detail.sessions.length).toBeGreaterThan(0);
    const publicFeed = await api.discover('London', 7, false);
    expect(publicFeed.some((s) => s.clubId)).toBe(false);
  });
});

describe('promotion', () => {
  it('needs two sessions above the ceiling before the band changes', async () => {
    const { api } = await signedIn();
    const me = (await api.me()).playerId;
    const play = async () => {
      const s = (await api.discover('London', 7, true)).find((x) => x.spotsLeft > 0)!;
      await api.book(s.sessionId, `k-${s.sessionId}`);
      await api.demo!.fillAndStartNow(s.sessionId);
      let rot = await api.rotation(s.sessionId);
      for (let i = 0; i < 30 && rot.status === 'IN_PROGRESS'; i++) {
        await api.demo!.playOtherGames(s.sessionId);
        rot = await api.rotation(s.sessionId);
        const cur = rot.rounds.find((r) => r.round === rot.currentRound);
        if (cur && [...cur.teamA, ...cur.teamB].includes(me)) {
          const mine = cur.teamA.includes(me);
          await api.submitScore(cur.gameId, mine ? 15 : 2, mine ? 2 : 15, `p-${s.sessionId}-${i}`);
        }
        rot = await api.rotation(s.sessionId);
      }
    };
    await play();
    const afterOne = await api.rating(me);
    expect(afterOne.currentRaw).toBeGreaterThanOrEqual(1600);
    expect(afterOne.band).toBe('C');
    await play();
    const afterTwo = await api.rating(me);
    if (afterTwo.currentRaw >= 1600) expect(afterTwo.band).toBe(bandOf(afterTwo.currentRaw).code);
  });
});
