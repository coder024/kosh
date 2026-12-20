-- Milestone 3: API keys, feature flags, deployment history

CREATE TABLE api_keys (
    id            UUID PRIMARY KEY,
    merchant_id   UUID         NOT NULL REFERENCES merchants(id),
    name          VARCHAR(100) NOT NULL,
    prefix        VARCHAR(20)  NOT NULL,          -- first characters, shown in the dashboard
    key_hash      VARCHAR(64)  NOT NULL UNIQUE,   -- sha-256 of the full key; the key itself is never stored
    created_by    UUID         REFERENCES users(id),
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    last_used_at  TIMESTAMPTZ,
    revoked_at    TIMESTAMPTZ
);
CREATE INDEX idx_api_keys_merchant ON api_keys (merchant_id, created_at DESC);

CREATE TABLE feature_flags (
    key              VARCHAR(60)  PRIMARY KEY,
    description      VARCHAR(300) NOT NULL,
    enabled          BOOLEAN      NOT NULL DEFAULT FALSE,
    rollout_percent  INT          NOT NULL DEFAULT 0 CHECK (rollout_percent BETWEEN 0 AND 100),
    allow_merchants  UUID[]       NOT NULL DEFAULT '{}',
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_by       VARCHAR(320)
);

CREATE TABLE flag_changes (
    id          BIGSERIAL PRIMARY KEY,
    flag_key    VARCHAR(60)  NOT NULL REFERENCES feature_flags(key),
    before      TEXT,
    after       TEXT         NOT NULL,
    changed_by  VARCHAR(320),
    changed_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX idx_flag_changes_time ON flag_changes (changed_at DESC);

INSERT INTO feature_flags (key, description, enabled, rollout_percent) VALUES
    ('fx_settlement',  'Payments in one currency settled to sellers in another', TRUE, 100),
    ('seller_advances', 'Sellers can apply for working-capital advances',      TRUE, 100),
    ('manual_payouts', 'Merchants can trigger a payout outside the schedule',  TRUE, 100);

CREATE TABLE deployments (
    id           BIGSERIAL PRIMARY KEY,
    version      VARCHAR(40),
    commit_sha   VARCHAR(64),
    host         VARCHAR(100),
    started_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);
