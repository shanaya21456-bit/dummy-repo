import { ScoreQueue } from '../scoreQueue';
import { ApiError } from '@/api/Api';
import type { Api } from '@/api/Api';
import type { KV } from '@/mock/DemoApi';

const kv = (): KV => { const m = new Map<string, string>(); return { get: async (k) => m.get(k) ?? null, set: async (k, v) => void m.set(k, v) }; };

describe('ScoreQueue', () => {
  it('queues on network failure and replays when back online', async () => {
    let online = false;
    const sent: string[] = [];
    const api = { submitScore: async (_g: string, _a: number, _b: number, sub: string) => { if (!online) throw new TypeError('Network request failed'); sent.push(sub); } } as unknown as Api;
    const q = new ScoreQueue(kv(), api);
    expect(await q.submit({ gameId: 'g1', sessionId: 's', scoreA: 15, scoreB: 9, submissionId: 'sub1' })).toBe('queued');
    expect(await q.flush()).toBe(1);
    online = true;
    expect(await q.flush()).toBe(0);
    expect(sent).toEqual(['sub1']);
  });

  it('throws validation errors instead of queueing them', async () => {
    const api = { submitScore: async () => { throw new ApiError(422, 'INVALID_SCORE', 'tied'); } } as unknown as Api;
    const q = new ScoreQueue(kv(), api);
    await expect(q.submit({ gameId: 'g', sessionId: 's', scoreA: 9, scoreB: 9, submissionId: 'x' })).rejects.toBeInstanceOf(ApiError);
    expect(await q.pending()).toHaveLength(0);
  });

  it('keeps only the latest score per game', async () => {
    const api = { submitScore: async () => { throw new TypeError('offline'); } } as unknown as Api;
    const q = new ScoreQueue(kv(), api);
    await q.submit({ gameId: 'g', sessionId: 's', scoreA: 15, scoreB: 3, submissionId: 'a' });
    await q.submit({ gameId: 'g', sessionId: 's', scoreA: 15, scoreB: 13, submissionId: 'b' });
    expect((await q.pending()).map((p) => p.submissionId)).toEqual(['b']);
  });
});
