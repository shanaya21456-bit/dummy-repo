-- Phase 4: venue tools, multi-court, coaching, packages, rating verification.
CREATE TABLE venue_courts (
    id        uuid PRIMARY KEY,
    venue_id  uuid NOT NULL REFERENCES venues (id),
    label     text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE court_blocks (
    id        uuid PRIMARY KEY,
    court_id  uuid NOT NULL REFERENCES venue_courts (id),
    starts_at timestamptz NOT NULL,
    ends_at   timestamptz NOT NULL,
    reason    text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);
ALTER TABLE sessions ADD COLUMN court_count smallint NOT NULL DEFAULT 1 CHECK (court_count >= 1);
ALTER TABLE sessions ADD COLUMN duration_minutes smallint NOT NULL DEFAULT 120;
CREATE TABLE coaches (
    id          uuid PRIMARY KEY,
    player_id   uuid NOT NULL REFERENCES players (id),
    bio         text NOT NULL DEFAULT '',
    price_minor integer NOT NULL DEFAULT 0,
    currency    char(3) NOT NULL DEFAULT 'GBP',
    active      boolean NOT NULL DEFAULT true,
    created_at  timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE coaching_bookings (
    id         uuid PRIMARY KEY,
    coach_id   uuid NOT NULL REFERENCES coaches (id),
    player_id  uuid NOT NULL REFERENCES players (id),
    starts_at  timestamptz NOT NULL,
    status     text NOT NULL DEFAULT 'CONFIRMED' CHECK (status IN ('CONFIRMED', 'CANCELLED', 'COMPLETED')),
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE packages (
    id          uuid PRIMARY KEY,
    kind        text NOT NULL CHECK (kind IN ('CORPORATE', 'UNIVERSITY')),
    name        text NOT NULL,
    org_name    text NOT NULL,
    seats       smallint NOT NULL,
    price_minor integer NOT NULL,
    currency    char(3) NOT NULL DEFAULT 'GBP',
    created_at  timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE package_bookings (
    id         uuid PRIMARY KEY,
    package_id uuid NOT NULL REFERENCES packages (id),
    session_id uuid NOT NULL REFERENCES sessions (id),
    seats_used smallint NOT NULL DEFAULT 0,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE rating_verifications (
    id         uuid PRIMARY KEY,
    player_id  uuid NOT NULL REFERENCES players (id),
    token      text NOT NULL UNIQUE,
    rating     double precision NOT NULL,
    band       text NOT NULL,
    issued_at  timestamptz NOT NULL DEFAULT now(),
    expires_at timestamptz
);
