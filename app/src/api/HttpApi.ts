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

  // Growth (Phases 2-4)
  currentSeason = () => this.call<T.SeasonView>('GET', '/v1/seasons/current');
  seasonRating = () => this.call<{ seasonEndRating: number }>('GET', '/v1/players/me/season-rating');
  leaderboard = (city: string | null, bandMin: number) =>
    this.call<T.LeaderboardEntry[]>('GET', `/v1/leaderboards?bandMin=${bandMin}${city ? `&city=${encodeURIComponent(city)}` : ''}`);
  myBadges = () => this.call<string[]>('GET', '/v1/players/me/badges');
  myStreak = () => this.call<{ weeks: number }>('GET', '/v1/players/me/streak');
  rateTeammate = (sessionId: string, ratedId: string, punctuality: number, sportsmanship: number, levelAccuracy: number) =>
    this.call<void>('POST', `/v1/sessions/${sessionId}/teammate-ratings/${ratedId}`, { punctuality, sportsmanship, levelAccuracy });
  teammateSummary = (id: string) => this.call<T.TeammateSummary>('GET', `/v1/players/${id}/teammate-summary`);
  sandbagging = (id: string) => this.call<T.SandbaggingView>('GET', `/v1/players/${id}/sandbagging`);
  addFriend = (friendId: string) => this.call<void>('POST', `/v1/players/me/friends/${friendId}`);
  myFriends = () => this.call<string[]>('GET', '/v1/players/me/friends');
  playedWith = () => this.call<string[]>('GET', '/v1/players/me/played-with');
  postMessage = (sessionId: string, body: string) => this.call<{ id: string }>('POST', `/v1/sessions/${sessionId}/messages`, { body });
  sessionMessages = (sessionId: string) => this.call<T.SessionMessage[]>('GET', `/v1/sessions/${sessionId}/messages`);
  referralCode = () => this.call<{ code: string }>('GET', '/v1/players/me/referral-code');
  applyReferral = (code: string) => this.call<void>('POST', '/v1/players/me/referral', { code });
  wallet = () => this.call<{ balanceMinor: number }>('GET', '/v1/players/me/wallet');
  buyPack = (singleSeatPriceMinor: number) => this.call<{ id: string }>('POST', '/v1/players/me/packs', { singleSeatPriceMinor });
  consumePackCredit = () => this.call<{ consumed: boolean }>('POST', '/v1/players/me/packs/consume');
  premium = () => this.call<T.PremiumView>('GET', '/v1/players/me/premium');
  subscribePremium = () => this.call<void>('POST', '/v1/players/me/premium');
  createLeague = (name: string, city: string, band: string, startsAt: string) =>
    this.call<{ id: string }>('POST', '/v1/leagues', { name, city, band, startsAt });
  leagueStandings = (leagueId: string) => this.call<T.LeagueEntry[]>('GET', `/v1/leagues/${leagueId}/standings`);
  linkConnectAccount = (stripeAccountId: string, revenueShareBasisPoints: number) =>
    this.call<void>('POST', '/v1/players/me/connect-account', { stripeAccountId, revenueShareBasisPoints });
  hostPayout = (sessionRevenueMinor: number) =>
    this.call<{ payoutMinor: number }>('GET', `/v1/players/me/payout?sessionRevenueMinor=${sessionRevenueMinor}`);
  enrollVerifiedHost = () => this.call<void>('POST', '/v1/players/me/verified-host');
  venueDashboard = (venueId: string, from: string, to: string) =>
    this.call<T.VenueDashboard>('GET', `/v1/venues/${venueId}/dashboard?from=${encodeURIComponent(from)}&to=${encodeURIComponent(to)}`);
  blockCourt = (courtId: string, startsAt: string, endsAt: string, reason: string) =>
    this.call<{ id: string }>('POST', `/v1/courts/${courtId}/blocks`, { startsAt, endsAt, reason });
  createCoachProfile = (bio: string, priceMinor: number) => this.call<{ id: string }>('POST', '/v1/players/me/coach-profile', { bio, priceMinor });
  coaches = () => this.call<T.Coach[]>('GET', '/v1/coaches');
  bookCoaching = (coachId: string, startsAt: string) => this.call<{ id: string }>('POST', `/v1/coaches/${coachId}/bookings`, { startsAt });
  createPackage = (kind: string, name: string, orgName: string, seats: number, priceMinor: number) =>
    this.call<{ id: string }>('POST', '/v1/packages', { kind, name, orgName, seats, priceMinor });
  verifyRating = (playerId: string) => this.call<T.RatingVerification>('GET', `/v1/rating-verifications/${playerId}`);
  checkVerification = (token: string) => this.call<{ valid: boolean }>('GET', `/v1/rating-verifications/check/${token}`);
}
