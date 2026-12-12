-- Phase 1: auth, clubs, session requests, devices, notifications, disputes, resale refunds.
-- Players are created at phone sign-in, before onboarding fills in name/city.
ALTER TABLE players ALTER COLUMN display_name DROP NOT NULL;
ALTER TABLE players ALTER COLUMN city DROP NOT NULL;
ALTER TABLE players ADD COLUMN phone text;
CREATE UNIQUE INDEX uq_players_phone ON players (phone) WHERE phone IS NOT NULL;

ALTER TABLE venues ADD COLUMN timezone text NOT NULL DEFAULT 'Europe/London';

CREATE TABLE clubs (
    id          uuid PRIMARY KEY,
    name        text NOT NULL,
    city        text NOT NULL,
    admin_id    uuid NOT NULL REFERENCES players (id),
    invite_code text NOT NULL UNIQUE,
    created_at  timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE club_members (
    club_id   uuid NOT NULL REFERENCES clubs (id),
    player_id uuid NOT NULL REFERENCES players (id),
    role      text NOT NULL DEFAULT 'MEMBER' CHECK (role IN ('ADMIN', 'MEMBER')),
    joined_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (club_id, player_id)
);
ALTER TABLE sessions ADD COLUMN club_id uuid REFERENCES clubs (id);
CREATE INDEX ix_sessions_club ON sessions (club_id, starts_at) WHERE club_id IS NOT NULL;

CREATE TABLE session_requests (
    id         uuid PRIMARY KEY,
    venue_id   uuid NOT NULL REFERENCES venues (id),
    starts_at  timestamptz NOT NULL,
    band       text NOT NULL,
    created_by uuid NOT NULL REFERENCES players (id),
    session_id uuid REFERENCES sessions (id),
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE session_request_interest (
    request_id uuid NOT NULL REFERENCES session_requests (id),
    player_id  uuid NOT NULL REFERENCES players (id),
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (request_id, player_id)
);

CREATE TABLE device_tokens (
    player_id  uuid NOT NULL REFERENCES players (id),
    token      text NOT NULL,
    platform   text NOT NULL,
    updated_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (player_id, token)
);

-- One live code per phone; only the SHA-256 hash is stored.
CREATE TABLE otp_codes (
    phone       text PRIMARY KEY,
    code_hash   text NOT NULL,
    expires_at  timestamptz NOT NULL,
    attempts    smallint NOT NULL DEFAULT 0,
    consumed_at timestamptz,
    created_at  timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE notifications (
    id         uuid PRIMARY KEY,
    player_id  uuid NOT NULL REFERENCES players (id),
    type       text NOT NULL,
    title      text NOT NULL,
    body       text NOT NULL,
    data       jsonb NOT NULL DEFAULT '{}'::jsonb,
    state      text NOT NULL DEFAULT 'PENDING' CHECK (state IN ('PENDING', 'SENT', 'FAILED', 'READ')),
    created_at timestamptz NOT NULL DEFAULT now(),
    sent_at    timestamptz
);
CREATE INDEX ix_notifications_pending ON notifications (created_at) WHERE state = 'PENDING';
CREATE INDEX ix_notifications_player ON notifications (player_id, created_at DESC);

-- <6h cancellation refunded when the seat resells (spec §4.3): link the resale to the original.
ALTER TABLE bookings ADD COLUMN resold_from_booking_id uuid REFERENCES bookings (id);
ALTER TABLE bookings ADD COLUMN resale_refunded_at timestamptz;

ALTER TABLE games ADD COLUMN disputed_by uuid;
ALTER TABLE games ADD COLUMN disputed_at timestamptz;
