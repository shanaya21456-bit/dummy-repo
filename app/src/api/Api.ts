import type * as T from './types';

/** The single contract the app depends on (Dependency Inversion): HTTP in production, in-app demo otherwise. */
export interface Api {
  readonly kind: 'http' | 'demo';
  requestOtp(phone: string): Promise<void>;
  verifyOtp(phone: string, code: string): Promise<T.AuthToken>;
  me(): Promise<T.Me>;
  onboard(displayName: string, city: string, answers: T.Answers): Promise<T.RatingView>;

  rating(playerId: string): Promise<T.RatingView>;
  history(playerId: string): Promise<T.HistoryPoint[]>;
  headToHead(playerId: string): Promise<T.HeadToHead[]>;
  player(playerId: string): Promise<T.PlayerProfile>;

  discover(city: string, days: number, eligibleOnly: boolean): Promise<T.SessionCard[]>;
  session(sessionId: string): Promise<T.SessionDetail>;
  myGames(): Promise<T.MyGame[]>;
  book(sessionId: string, idempotencyKey: string): Promise<T.BookingResponse>;
  resumePayment(bookingId: string): Promise<T.BookingResponse>;
  cancelBooking(bookingId: string): Promise<{ outcome: string }>;

  venues(city: string): Promise<T.Venue[]>;
  createSession(req: T.CreateSession): Promise<T.SessionDetail>;
  checkInCode(sessionId: string): Promise<{ token: string }>;
  checkIn(sessionId: string, token: string): Promise<void>;
  start(sessionId: string): Promise<T.RotationView>;
  rotation(sessionId: string): Promise<T.RotationView>;
  completeSession(sessionId: string): Promise<void>;
  cancelSession(sessionId: string): Promise<void>;

  submitScore(gameId: string, scoreA: number, scoreB: number, submissionId: string): Promise<void>;
  confirmScore(gameId: string): Promise<void>;
  disputeScore(gameId: string): Promise<void>;
  resolveScore(gameId: string, scoreA: number, scoreB: number): Promise<void>;
  reveal(sessionId: string): Promise<T.RatingReveal>;

  clubs(): Promise<T.Club[]>;
  club(clubId: string): Promise<T.ClubDetail>;
  createClub(name: string, city: string): Promise<T.Club>;
  joinClub(inviteCode: string): Promise<T.Club>;

  sessionRequests(city: string): Promise<T.SessionRequest[]>;
  createSessionRequest(venueId: string, startsAt: string, band: T.SessionRequest['band']): Promise<T.SessionRequest>;
  joinSessionRequest(requestId: string): Promise<T.SessionRequest>;

  registerPushToken(token: string, platform: string): Promise<void>;

  // ---- Growth (Phases 2-4) ----
  currentSeason(): Promise<T.SeasonView>;
  seasonRating(): Promise<{ seasonEndRating: number }>;
  leaderboard(city: string | null, bandMin: number): Promise<T.LeaderboardEntry[]>;
  myBadges(): Promise<string[]>;
  myStreak(): Promise<{ weeks: number }>;
  rateTeammate(sessionId: string, ratedId: string, punctuality: number, sportsmanship: number, levelAccuracy: number): Promise<void>;
  teammateSummary(playerId: string): Promise<T.TeammateSummary>;
  sandbagging(playerId: string): Promise<T.SandbaggingView>;
  addFriend(friendId: string): Promise<void>;
  myFriends(): Promise<string[]>;
  playedWith(): Promise<string[]>;
  postMessage(sessionId: string, body: string): Promise<{ id: string }>;
  sessionMessages(sessionId: string): Promise<T.SessionMessage[]>;
  referralCode(): Promise<{ code: string }>;
  applyReferral(code: string): Promise<void>;
  wallet(): Promise<{ balanceMinor: number }>;
  buyPack(singleSeatPriceMinor: number): Promise<{ id: string }>;
  consumePackCredit(): Promise<{ consumed: boolean }>;
  premium(): Promise<T.PremiumView>;
  subscribePremium(): Promise<void>;
  createLeague(name: string, city: string, band: string, startsAt: string): Promise<{ id: string }>;
  leagueStandings(leagueId: string): Promise<T.LeagueEntry[]>;
  linkConnectAccount(stripeAccountId: string, revenueShareBasisPoints: number): Promise<void>;
  hostPayout(sessionRevenueMinor: number): Promise<{ payoutMinor: number }>;
  enrollVerifiedHost(): Promise<void>;
  venueDashboard(venueId: string, from: string, to: string): Promise<T.VenueDashboard>;
  blockCourt(courtId: string, startsAt: string, endsAt: string, reason: string): Promise<{ id: string }>;
  createCoachProfile(bio: string, priceMinor: number): Promise<{ id: string }>;
  coaches(): Promise<T.Coach[]>;
  bookCoaching(coachId: string, startsAt: string): Promise<{ id: string }>;
  createPackage(kind: string, name: string, orgName: string, seats: number, priceMinor: number): Promise<{ id: string }>;
  verifyRating(playerId: string): Promise<T.RatingVerification>;
  checkVerification(token: string): Promise<{ valid: boolean }>;

  /** Demo backend only: shortcuts so one person can play through a whole session. */
  demo?: {
    fillAndStartNow(sessionId: string): Promise<void>;
    playOtherGames(sessionId: string): Promise<void>;
    reset(): Promise<void>;
  };
}

export class ApiError extends Error {
  constructor(public readonly status: number, public readonly code: string, message: string) {
    super(message);
  }
}

/** Network failures (no response) are retryable; ApiErrors are not. */
export const isNetworkError = (e: unknown) => !(e instanceof ApiError);
