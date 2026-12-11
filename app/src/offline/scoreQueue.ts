import type { Api } from '@/api/Api';
import { ApiError } from '@/api/Api';
import type { KV } from '@/mock/DemoApi';

export interface PendingScore { gameId: string; sessionId: string; scoreA: number; scoreB: number; submissionId: string; queuedAt: string }

const KEY = 'ratedplay.pendingScores.v1';

/**
 * Sports halls have terrible signal (spec §4.4). Scores are sent immediately when possible and
 * otherwise queued on the device; the submissionId makes every replay idempotent on the server.
 */
export class ScoreQueue {
  private flushing: Promise<number> | null = null;

  constructor(private readonly kv: KV, private readonly api: Api) {}

  async pending(): Promise<PendingScore[]> {
    try {
      return JSON.parse((await this.kv.get(KEY)) ?? '[]') as PendingScore[];
    } catch {
      return [];
    }
  }

  private save = (items: PendingScore[]) => this.kv.set(KEY, JSON.stringify(items));

  /** 'sent' when the server accepted it now, 'queued' when the device is offline. Validation errors are thrown. */
  async submit(score: Omit<PendingScore, 'queuedAt'>): Promise<'sent' | 'queued'> {
    try {
      await this.api.submitScore(score.gameId, score.scoreA, score.scoreB, score.submissionId);
      return 'sent';
    } catch (e) {
      if (e instanceof ApiError) throw e;
      const items = (await this.pending()).filter((p) => p.gameId !== score.gameId);
      await this.save([...items, { ...score, queuedAt: new Date().toISOString() }]);
      return 'queued';
    }
  }

  /** Replays the queue in order. Returns how many are still pending. Single-flight. */
  flush(): Promise<number> {
    this.flushing ??= (async () => {
      const remaining: PendingScore[] = [];
      for (const p of await this.pending()) {
        try {
          await this.api.submitScore(p.gameId, p.scoreA, p.scoreB, p.submissionId);
        } catch (e) {
          // Server rejected it (closed, invalid): drop it, the live screen shows the server's truth.
          if (!(e instanceof ApiError)) remaining.push(p);
        }
      }
      await this.save(remaining);
      return remaining.length;
    })().finally(() => { this.flushing = null; });
    return this.flushing;
  }
}
