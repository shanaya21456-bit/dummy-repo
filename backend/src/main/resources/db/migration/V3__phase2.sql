-- Phase 2: seasons, badges, teammate ratings, friends, chat, referrals.
CREATE TABLE seasons (
    id         uuid PRIMARY KEY,
    name       text NOT NULL,
    starts_at  timestamptz NOT NULL,
    ends_at    timestamptz NOT NULL,
    status     text NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'ENDED'))
);
CREATE TABLE player_badges (
    player_id  uuid NOT NULL REFERENCES players (id),
    badge      text NOT NULL,
    earned_at  timestamptz NOT NULL DEFAULT now(),
    meta       jsonb NOT NULL DEFAULT '{}'::jsonb,
    PRIMARY KEY (player_id, badge)
);
CREATE TABLE teammate_ratings (
    id           uuid PRIMARY KEY,
    session_id   uuid NOT NULL REFERENCES sessions (id),
    rater_id     uuid NOT NULL REFERENCES players (id),
    rated_id     uuid NOT NULL REFERENCES players (id),
    punctuality  smallint NOT NULL CHECK (punctuality BETWEEN 1 AND 5),
    sportsmanship smallint NOT NULL CHECK (sportsmanship BETWEEN 1 AND 5),
    level_accuracy smallint NOT NULL CHECK (level_accuracy BETWEEN 1 AND 5),
    created_at   timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uq_teammate_rating UNIQUE (session_id, rater_id, rated_id)
);
CREATE TABLE friendships (
    player_id uuid NOT NULL REFERENCES players (id),
    friend_id uuid NOT NULL REFERENCES players (id),
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (player_id, friend_id),
    CONSTRAINT ck_friends_order CHECK (player_id <> friend_id)
);
CREATE TABLE session_messages (
    id         uuid PRIMARY KEY,
    session_id uuid NOT NULL REFERENCES sessions (id),
    author_id  uuid NOT NULL REFERENCES players (id),
    body       text NOT NULL,
    archived   boolean NOT NULL DEFAULT false,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ix_session_messages ON session_messages (session_id, created_at);
CREATE TABLE referral_codes (
    player_id uuid PRIMARY KEY REFERENCES players (id),
    code      text NOT NULL UNIQUE,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE referrals (
    id          uuid PRIMARY KEY,
    referrer_id uuid NOT NULL REFERENCES players (id),
    referred_id uuid NOT NULL REFERENCES players (id),
    credited_at timestamptz,
    created_at  timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uq_referral UNIQUE (referred_id)
);
