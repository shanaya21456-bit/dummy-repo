-- Phase 3: wallet packs, premium, leagues, Stripe Connect payouts, verified hosts.
CREATE TABLE session_packs (
    id            uuid PRIMARY KEY,
    player_id     uuid NOT NULL REFERENCES players (id),
    sessions_total smallint NOT NULL,
    sessions_left smallint NOT NULL,
    amount_minor  integer NOT NULL,
    currency      char(3) NOT NULL,
    expires_at    timestamptz,
    created_at    timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE subscriptions (
    player_id   uuid PRIMARY KEY REFERENCES players (id),
    plan        text NOT NULL DEFAULT 'PREMIUM' CHECK (plan IN ('PREMIUM')),
    status      text NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'CANCELLED', 'EXPIRED')),
    started_at  timestamptz NOT NULL DEFAULT now(),
    renews_at   timestamptz,
    guest_passes smallint NOT NULL DEFAULT 0
);
CREATE TABLE leagues (
    id         uuid PRIMARY KEY,
    name       text NOT NULL,
    city       text NOT NULL,
    band       text NOT NULL,
    starts_at  timestamptz NOT NULL,
    ends_at    timestamptz NOT NULL,
    status     text NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'RUNNING', 'COMPLETED')),
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE league_entries (
    league_id uuid NOT NULL REFERENCES leagues (id),
    player_id uuid NOT NULL REFERENCES players (id),
    wins      smallint NOT NULL DEFAULT 0,
    played    smallint NOT NULL DEFAULT 0,
    points_for integer NOT NULL DEFAULT 0,
    points_against integer NOT NULL DEFAULT 0,
    PRIMARY KEY (league_id, player_id)
);
CREATE TABLE connect_accounts (
    player_id        uuid PRIMARY KEY REFERENCES players (id),
    stripe_account_id text,
    status           text NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'ACTIVE', 'RESTRICTED')),
    revenue_share_bp integer NOT NULL DEFAULT 0,
    created_at       timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE payouts (
    id         uuid PRIMARY KEY,
    player_id  uuid NOT NULL REFERENCES players (id),
    amount_minor integer NOT NULL,
    currency   char(3) NOT NULL,
    status     text NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'PAID', 'FAILED')),
    created_at timestamptz NOT NULL DEFAULT now()
);
ALTER TABLE players ADD COLUMN verified_host_program boolean NOT NULL DEFAULT false;
