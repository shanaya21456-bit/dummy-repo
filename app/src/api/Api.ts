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
