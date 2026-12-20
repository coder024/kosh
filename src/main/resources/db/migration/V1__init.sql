-- Kosh: initial schema
-- Money is always stored as BIGINT minor units (paise, cents). Never floats.

CREATE TABLE merchants (
    id              UUID PRIMARY KEY,
    name            VARCHAR(200) NOT NULL,
    commission_bps  INT          NOT NULL DEFAULT 1500 CHECK (commission_bps BETWEEN 0 AND 10000),
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE users (
    id              UUID PRIMARY KEY,
    email           VARCHAR(320) NOT NULL UNIQUE,
    password_hash   VARCHAR(100) NOT NULL,
    role            VARCHAR(20)  NOT NULL CHECK (role IN ('MERCHANT', 'OPS', 'ADMIN')),
    merchant_id     UUID REFERENCES merchants(id),
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    -- A MERCHANT user must belong to a merchant; OPS/ADMIN are Kosh staff
    CHECK (role <> 'MERCHANT' OR merchant_id IS NOT NULL)
);

CREATE TABLE password_reset_tokens (
    id              UUID PRIMARY KEY,
    user_id         UUID        NOT NULL REFERENCES users(id),
    token_hash      VARCHAR(64)    NOT NULL UNIQUE,   -- sha-256 of the token; the raw token is never stored
    expires_at      TIMESTAMPTZ NOT NULL,
    used_at         TIMESTAMPTZ
);

CREATE TABLE sellers (
    id              UUID PRIMARY KEY,
    merchant_id     UUID         NOT NULL REFERENCES merchants(id),
    name            VARCHAR(200) NOT NULL,
    email           VARCHAR(320),
    external_ref    VARCHAR(100),              -- the merchant's own id for this seller
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    UNIQUE (merchant_id, external_ref)
);

-- ---------------------------------------------------------------------------
-- Ledger
-- ---------------------------------------------------------------------------
CREATE TABLE ledger_accounts (
    id              UUID PRIMARY KEY,
    merchant_id     UUID        NOT NULL REFERENCES merchants(id),
    seller_id       UUID        REFERENCES sellers(id),
    type            VARCHAR(30) NOT NULL CHECK (type IN ('CUSTOMER_FUNDS', 'SELLER_PAYABLE', 'PLATFORM_REVENUE')),
    currency        VARCHAR(3)  NOT NULL CHECK (currency ~ '^[A-Z]{3}$'),
    normal_side     VARCHAR(6)  NOT NULL CHECK (normal_side IN ('DEBIT', 'CREDIT')),
    balance         BIGINT      NOT NULL DEFAULT 0,
    allow_negative  BOOLEAN     NOT NULL DEFAULT FALSE,
    version         BIGINT      NOT NULL DEFAULT 0,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK (allow_negative OR balance >= 0),
    CHECK ((type = 'SELLER_PAYABLE') = (seller_id IS NOT NULL))
);
-- One house account per merchant, type and currency; one payable account per seller and currency.
-- (Two partial indexes instead of UNIQUE NULLS NOT DISTINCT, which needs Postgres 15+.)
CREATE UNIQUE INDEX uq_house_account  ON ledger_accounts (merchant_id, type, currency) WHERE seller_id IS NULL;
CREATE UNIQUE INDEX uq_seller_account ON ledger_accounts (seller_id, currency)       WHERE seller_id IS NOT NULL;

CREATE TABLE journal_entries (
    id              UUID PRIMARY KEY,
    merchant_id     UUID         NOT NULL REFERENCES merchants(id),
    reference_type  VARCHAR(30)  NOT NULL,
    reference_id    UUID         NOT NULL,
    description     VARCHAR(500),
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX idx_journal_entries_reference ON journal_entries (reference_type, reference_id);

CREATE TABLE postings (
    id              BIGSERIAL PRIMARY KEY,
    entry_id        UUID        NOT NULL REFERENCES journal_entries(id),
    account_id      UUID        NOT NULL REFERENCES ledger_accounts(id),
    direction       VARCHAR(6)  NOT NULL CHECK (direction IN ('DEBIT', 'CREDIT')),
    amount          BIGINT      NOT NULL CHECK (amount > 0),
    currency        VARCHAR(3)  NOT NULL CHECK (currency ~ '^[A-Z]{3}$'),
    balance_after   BIGINT      NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_postings_account ON postings (account_id, id DESC);
CREATE INDEX idx_postings_entry ON postings (entry_id);

-- Invariant 1: every journal entry balances (debits = credits, per currency).
-- Checked at COMMIT time, so the application can insert postings one by one.
CREATE FUNCTION check_entry_balanced() RETURNS TRIGGER AS $$
DECLARE
    unbalanced RECORD;
BEGIN
    SELECT currency,
           SUM(CASE WHEN direction = 'DEBIT' THEN amount ELSE -amount END) AS diff
      INTO unbalanced
      FROM postings
     WHERE entry_id = NEW.entry_id
     GROUP BY currency
    HAVING SUM(CASE WHEN direction = 'DEBIT' THEN amount ELSE -amount END) <> 0
     LIMIT 1;
    IF FOUND THEN
        RAISE EXCEPTION 'journal entry % is unbalanced in % by %', NEW.entry_id, unbalanced.currency, unbalanced.diff
            USING ERRCODE = 'check_violation';
    END IF;
    RETURN NULL;
END;
$$ LANGUAGE plpgsql;

CREATE CONSTRAINT TRIGGER trg_entry_balanced
    AFTER INSERT ON postings
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION check_entry_balanced();

-- Invariant 2: the ledger is append-only. Mistakes are fixed with reversing entries.
CREATE FUNCTION reject_ledger_mutation() RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION '% is append-only; post a reversing entry instead', TG_TABLE_NAME
        USING ERRCODE = 'insufficient_privilege';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_postings_append_only
    BEFORE UPDATE OR DELETE ON postings
    FOR EACH ROW EXECUTE FUNCTION reject_ledger_mutation();

CREATE TRIGGER trg_journal_entries_append_only
    BEFORE UPDATE OR DELETE ON journal_entries
    FOR EACH ROW EXECUTE FUNCTION reject_ledger_mutation();

-- ---------------------------------------------------------------------------
-- Payments
-- ---------------------------------------------------------------------------
CREATE TABLE payments (
    id                UUID PRIMARY KEY,
    merchant_id       UUID         NOT NULL REFERENCES merchants(id),
    seller_id         UUID         NOT NULL REFERENCES sellers(id),
    amount            BIGINT       NOT NULL CHECK (amount > 0),
    currency          VARCHAR(3)   NOT NULL CHECK (currency ~ '^[A-Z]{3}$'),
    commission_amount BIGINT       NOT NULL CHECK (commission_amount >= 0),
    seller_amount     BIGINT       NOT NULL CHECK (seller_amount >= 0),
    status            VARCHAR(20)  NOT NULL CHECK (status IN ('SUCCEEDED')),
    description       VARCHAR(500),
    journal_entry_id  UUID         NOT NULL REFERENCES journal_entries(id),
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CHECK (commission_amount + seller_amount = amount)
);
CREATE INDEX idx_payments_merchant_created ON payments (merchant_id, created_at DESC);

-- ---------------------------------------------------------------------------
-- Idempotency
-- ---------------------------------------------------------------------------
CREATE TABLE idempotency_keys (
    merchant_id     UUID         NOT NULL REFERENCES merchants(id),
    idem_key        VARCHAR(255) NOT NULL,
    request_hash    VARCHAR(64)     NOT NULL,
    status          VARCHAR(20)  NOT NULL CHECK (status IN ('IN_PROGRESS', 'COMPLETED')),
    resource_id     UUID,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    completed_at    TIMESTAMPTZ,
    PRIMARY KEY (merchant_id, idem_key)
);
