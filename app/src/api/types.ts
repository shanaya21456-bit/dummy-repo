/** Wire types. Mirror the Spring Boot API records; additions marked NEW are implemented in the backend next. */
import type { Answers } from '@/engine/questionnaire';
import type { BandCode } from '@/engine/bands';

export type SessionMode = 'LADDER' | 'CLIMB';
export type SessionStatus = 'OPEN' | 'FULL' | 'IN_PROGRESS' | 'COMPLETED' | 'CANCELLED';
export type BookingState = 'PENDING_PAYMENT' | 'CONFIRMED' | 'CHECKED_IN' | 'EXPIRED' | 'CANCELLED' | 'NO_SHOW';
export type GameStatus = 'SCHEDULED' | 'SUBMITTED' | 'CONFIRMED' | 'DISPUTED' | 'NEEDS_HOST' | 'VOID';

export interface AuthToken { token: string; playerId: string }
export interface Me { playerId: string; displayName: string | null; city: string | null; onboarded: boolean; verifiedHost: boolean }

export interface RatingView {
  playerId: string; sport: string; rating: number; confidencePercent: number; gamesPlayed: number;
  provisional: boolean; rusty: boolean; band: BandCode; bandLabel: string; pointsToNextBand: number;
  currentRaw: number; peak90d: number; activeFloor: number | null;
}

export interface RosterEntry { playerId: string; displayName: string; rating: number; provisional: boolean }

export interface SessionCard {
  sessionId: string; venueId: string; venueName: string; courtLabel: string; startsAt: string; endsAt: string;
  band: BandCode; bandMin: number; bandMax: number; mode: SessionMode; priceMinor: number; currency: string;
  capacity: number; spotsLeft: number; hostId: string; roster: RosterEntry[]; eligible: boolean;
  status: SessionStatus; clubId: string | null; clubName: string | null;
}

export interface MyBooking { bookingId: string; state: BookingState; holdExpiresAt: string | null }
export interface SessionDetail extends SessionCard { isHost: boolean; myBooking: MyBooking | null; waitlisted: boolean }
export interface MyGame { booking: MyBooking | null; session: SessionCard; role: 'PLAYER' | 'HOST' }

export interface BookingResponse { bookingId: string | null; state: string; waitlisted: boolean; paymentClientSecret: string | null; holdExpiresAt: string | null }

export interface RoundView {
  round: number; gameId: string; teamA: string[]; teamB: string[]; resting: string[]; status: GameStatus;
  scoreA: number | null; scoreB: number | null; submittedBy: string | null;
}
export interface Standing { playerId: string; wins: number; played: number; pointsFor: number; pointDifference: number }
export interface RotationView {
  sessionId: string; status: SessionStatus; mode: SessionMode; totalRounds: number; currentRound: number | null;
  seats: string[]; rounds: RoundView[]; standings: Standing[]; names: Record<string, string>; hostId: string;
}

export interface RevealGame { gameId: string; round: number; expected: number; actual: number; delta: number }
export interface RatingReveal { sessionId: string; ratingBefore: number; ratingAfter: number; capped: boolean; games: RevealGame[] }
export interface HistoryPoint { sessionId: string; before: number; after: number; at: string }

export interface HeadToHead { opponentId: string; displayName: string; against: { played: number; won: number }; with: { played: number; won: number } }
export interface PlayerProfile { playerId: string; displayName: string; rating: RatingView; reliability: number }

export interface Venue { id: string; name: string; city: string }
export interface CreateSession {
  venueId: string; courtLabel: string; startsAt: string; endsAt: string; band: BandCode; mode: SessionMode;
  capacity: number; totalRounds: number; priceMinor: number; currency: string; clubId: string | null;
}

export interface Club { id: string; name: string; city: string; memberCount: number; inviteCode: string; isAdmin: boolean }
export interface ClubDetail extends Club { members: RosterEntry[]; sessions: SessionCard[] }

export interface SessionRequest {
  id: string; venueId: string; venueName: string; startsAt: string; band: BandCode;
  interested: number; threshold: number; joined: boolean; sessionId: string | null;
}

export type { Answers };

// ---- Growth (Phases 2-4) ----
export interface SeasonView { name: string; startsAt: string; endsAt: string; status: string }
export interface LeaderboardEntry { playerId: string; displayName: string; rating: number; gamesPlayed: number }
export interface TeammateSummary { punctuality: number; sportsmanship: number; levelAccuracy: number; reliability: number }
export interface SandbaggingView { flag: string | null; reason: string | null }
export interface PremiumView { active: boolean; freeCancellations: boolean; guestPassAvailable: boolean; guestPassesUsedThisMonth: number }
export interface LeagueEntry { playerId: string; wins: number; played: number; pointsFor: number; pointsAgainst: number }
export interface VenueDashboard { utilisation: number; offPeakFillRate: number; revenueMinor: number }
export interface Coach { id: string; playerId: string; displayName: string; bio: string; priceMinor: number }
export interface RatingVerification { playerId: string; rating: number; band: string; provisional: boolean; token: string; expiresAt: string }
export interface SessionMessage { id: string; authorId: string; body: string; createdAt: string }
