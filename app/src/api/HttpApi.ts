import type { Api } from './Api';
import { ApiError } from './Api';
import type * as T from './types';

type TokenSource = () => string | null;

/** Talks to the Spring Boot API. Errors arrive as RFC 9457 problem+json with a stable `code`. */
export class HttpApi implements Api {
  readonly kind = 'http' as const;

  constructor(private readonly baseUrl: string, private readonly token: TokenSource, private readonly timeoutMs = 10_000) {}

  private async call<R>(method: string, path: string, body?: unknown, headers: Record<string, string> = {}): Promise<R> {
    const ctrl = new AbortController();
    const timer = setTimeout(() => ctrl.abort(), this.timeoutMs);
    const token = this.token();
    try {
      const res = await fetch(`${this.baseUrl}${path}`, {
        method,
        signal: ctrl.signal,
        headers: {
          Accept: 'application/json',
          ...(body !== undefined ? { 'Content-Type': 'application/json' } : {}),
          ...(token ? { Authorization: `Bearer ${token}` } : {}),
          ...headers,
        },
        body: body !== undefined ? JSON.stringify(body) : undefined,
      });
      if (!res.ok) {
        const problem = await res.json().catch(() => ({}));
        throw new ApiError(res.status, problem.code ?? `HTTP_${res.status}`, problem.detail ?? res.statusText);
      }
      if (res.status === 204) return undefined as R;
      const text = await res.text();
      return (text ? JSON.parse(text) : undefined) as R;
    } finally {
      clearTimeout(timer);
    }
  }

  requestOtp = (phone: string) => this.call<void>('POST', '/v1/auth/otp', { phone });
  verifyOtp = (phone: string, code: string) => this.call<T.AuthToken>('POST', '/v1/auth/otp/verify', { phone, code });
  me = () => this.call<T.Me>('GET', '/v1/players/me');
  onboard = (displayName: string, city: string, answers: T.Answers) =>
    this.call<T.RatingView>('PUT', '/v1/players/me/onboarding', {
      displayName, city,
      answers: { ...answers, consistentBackhandClear: answers.consistentBackhandClear === 'true', recentTournament: answers.recentTournament === 'true' },
    });

  rating = (id: string) => this.call<T.RatingView>('GET', `/v1/players/${id}/rating`);
  history = (id: string) => this.call<T.HistoryPoint[]>('GET', `/v1/players/${id}/rating-history`);
  headToHead = (id: string) => this.call<T.HeadToHead[]>('GET', `/v1/players/${id}/head-to-head`);
  player = (id: string) => this.call<T.PlayerProfile>('GET', `/v1/players/${id}`);

  discover = (city: string, days: number, eligibleOnly: boolean) =>
    this.call<T.SessionCard[]>('GET', `/v1/sessions?city=${encodeURIComponent(city)}&days=${days}&eligibleOnly=${eligibleOnly}`);
  session = (id: string) => this.call<T.SessionDetail>('GET', `/v1/sessions/${id}`);
  myGames = () => this.call<T.MyGame[]>('GET', '/v1/players/me/games');
  book = (sessionId: string, key: string) => this.call<T.BookingResponse>('POST', `/v1/sessions/${sessionId}/bookings`, undefined, { 'Idempotency-Key': key });
  resumePayment = (bookingId: string) => this.call<T.BookingResponse>('POST', `/v1/bookings/${bookingId}/payment-intent`);
  cancelBooking = (bookingId: string) => this.call<{ outcome: string }>('POST', `/v1/bookings/${bookingId}/cancellation`);

  venues = (city: string) => this.call<T.Venue[]>('GET', `/v1/venues?city=${encodeURIComponent(city)}`);
  createSession = (req: T.CreateSession) => this.call<T.SessionDetail>('POST', '/v1/sessions', req);
  checkInCode = (id: string) => this.call<{ token: string }>('GET', `/v1/sessions/${id}/check-in-code`);
  checkIn = (id: string, token: string) => this.call<void>('POST', `/v1/sessions/${id}/check-ins`, { token });
  start = (id: string) => this.call<T.RotationView>('POST', `/v1/sessions/${id}/start`);
  rotation = (id: string) => this.call<T.RotationView>('GET', `/v1/sessions/${id}/rotation`);
  completeSession = (id: string) => this.call<void>('POST', `/v1/sessions/${id}/completion`);
  cancelSession = (id: string) => this.call<void>('POST', `/v1/sessions/${id}/cancellation`);

  submitScore = (gameId: string, scoreA: number, scoreB: number, submissionId: string) =>
    this.call<void>('PUT', `/v1/games/${gameId}/score`, { scoreA, scoreB, submissionId });
  confirmScore = (gameId: string) => this.call<void>('POST', `/v1/games/${gameId}/confirmation`);
  disputeScore = (gameId: string) => this.call<void>('POST', `/v1/games/${gameId}/dispute`);
  resolveScore = (gameId: string, scoreA: number, scoreB: number) => this.call<void>('PUT', `/v1/games/${gameId}/resolution`, { scoreA, scoreB });
  reveal = (id: string) => this.call<T.RatingReveal>('GET', `/v1/sessions/${id}/rating-reveal`);

  clubs = () => this.call<T.Club[]>('GET', '/v1/clubs');
  club = (id: string) => this.call<T.ClubDetail>('GET', `/v1/clubs/${id}`);
  createClub = (name: string, city: string) => this.call<T.Club>('POST', '/v1/clubs', { name, city });
  joinClub = (inviteCode: string) => this.call<T.Club>('POST', '/v1/clubs/memberships', { inviteCode });

  sessionRequests = (city: string) => this.call<T.SessionRequest[]>('GET', `/v1/session-requests?city=${encodeURIComponent(city)}`);
  createSessionRequest = (venueId: string, startsAt: string, band: T.SessionRequest['band']) =>
    this.call<T.SessionRequest>('POST', '/v1/session-requests', { venueId, startsAt, band });
  joinSessionRequest = (id: string) => this.call<T.SessionRequest>('POST', `/v1/session-requests/${id}/interest`);

  registerPushToken = (token: string, platform: string) => this.call<void>('PUT', '/v1/players/me/devices', { token, platform });
}
