-- Milestone 2: refunds, payouts, seller advances, simulated bank, reconciliation,
-- outbox events and multi-currency settlement.

-- ---------------------------------------------------------------------------
-- 1. New ledger account types
-- ---------------------------------------------------------------------------
ALTER TABLE ledger_accounts DROP CONSTRAINT ledger_accounts_type_check;
ALTER TABLE ledger_accounts ADD CONSTRAINT ledger_accounts_type_check CHECK (type IN (
    'CUSTOMER_FUNDS', 'SELLER_PAYABLE', 'PLATFORM_REVENUE',
    'PAYOUTS_IN_TRANSIT', 'SELLER_ADVANCE', 'ADVANCE_FEE_REVENUE', 'FX_CLEARING'));

ALTER TABLE ledger_accounts DROP CONSTRAINT ledger_accounts_check1;
ALTER TABLE ledger_accounts ADD CONSTRAINT ledger_accounts_seller_scope
    CHECK ((type IN ('SELLER_PAYABLE', 'SELLER_ADVANCE')) = (seller_id IS NOT NULL));

DROP INDEX uq_seller_account;
CREATE UNIQUE INDEX uq_seller_account ON ledger_accounts (seller_id, type, currency) WHERE seller_id IS NOT NULL;

-- Open the new accounts for merchants and sellers that already exist
INSERT INTO ledger_accounts (id, merchant_id, type, currency, normal_side, allow_negative)
SELECT gen_random_uuid(), m.id, t.type, c.currency, t.side, t.neg
  FROM merchants m
 CROSS JOIN (VALUES ('PAYOUTS_IN_TRANSIT', 'CREDIT', FALSE),
                    ('ADVANCE_FEE_REVENUE', 'CREDIT', FALSE),
                    ('FX_CLEARING', 'DEBIT', TRUE)) AS t(type, side, neg)
 CROSS JOIN (VALUES ('INR'), ('USD')) AS c(currency);

INSERT INTO ledger_accounts (id, merchant_id, seller_id, type, currency, normal_side, allow_negative)
SELECT gen_random_uuid(), s.merchant_id, s.id, 'SELLER_ADVANCE', c.currency, 'DEBIT', FALSE
  FROM sellers s
 CROSS JOIN (VALUES ('INR'), ('USD')) AS c(currency);

-- ---------------------------------------------------------------------------
-- 2. Payments: idempotency key, FX settlement, refund tracking
-- ---------------------------------------------------------------------------
ALTER TABLE payments ADD COLUMN idempotency_key     VARCHAR(255);
ALTER TABLE payments ADD COLUMN settlement_currency VARCHAR(3);
ALTER TABLE payments ADD COLUMN settled_amount      BIGINT;
ALTER TABLE payments ADD COLUMN fx_rate_micros      BIGINT;            -- NULL when no conversion
ALTER TABLE payments ADD COLUMN refunded_amount     BIGINT NOT NULL DEFAULT 0;
UPDATE payments SET settlement_currency = currency, settled_amount = amount;
ALTER TABLE payments ALTER COLUMN settlement_currency SET NOT NULL;
ALTER TABLE payments ALTER COLUMN settled_amount SET NOT NULL;

ALTER TABLE payments DROP CONSTRAINT payments_check;
ALTER TABLE payments ADD CONSTRAINT payments_split_adds_up CHECK (commission_amount + seller_amount = settled_amount);
ALTER TABLE payments ADD CONSTRAINT payments_refund_bounds CHECK (refunded_amount BETWEEN 0 AND amount);
ALTER TABLE payments DROP CONSTRAINT payments_status_check;
ALTER TABLE payments ADD CONSTRAINT payments_status_check CHECK (status IN ('SUCCEEDED', 'PARTIALLY_REFUNDED', 'REFUNDED'));
CREATE INDEX idx_payments_seller_created ON payments (seller_id, created_at DESC);

CREATE TABLE refunds (
    id                  UUID PRIMARY KEY,
    merchant_id         UUID         NOT NULL REFERENCES merchants(id),
    payment_id          UUID         NOT NULL REFERENCES payments(id),
    amount              BIGINT       NOT NULL CHECK (amount > 0),          -- in the payment currency
    currency            VARCHAR(3)   NOT NULL,
    settled_amount      BIGINT       NOT NULL CHECK (settled_amount >= 0), -- in the settlement currency
    seller_reversal     BIGINT       NOT NULL CHECK (seller_reversal >= 0),
    commission_reversal BIGINT       NOT NULL CHECK (commission_reversal >= 0),
    reason              VARCHAR(500),
    idempotency_key     VARCHAR(255),
    journal_entry_id    UUID         NOT NULL REFERENCES journal_entries(id),
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CHECK (seller_reversal + commission_reversal = settled_amount)
);
CREATE INDEX idx_refunds_payment ON refunds (payment_id);
CREATE INDEX idx_refunds_merchant_created ON refunds (merchant_id, created_at DESC);

-- ---------------------------------------------------------------------------
-- 3. Seller advances (loans repaid from future payouts)
-- ---------------------------------------------------------------------------
CREATE TABLE advances (
    id                        UUID PRIMARY KEY,
    merchant_id               UUID         NOT NULL REFERENCES merchants(id),
    seller_id                 UUID         NOT NULL REFERENCES sellers(id),
    currency                  VARCHAR(3)   NOT NULL,
    amount                    BIGINT       NOT NULL CHECK (amount > 0),
    fee                       BIGINT       NOT NULL CHECK (fee >= 0),
    repayment_rate_bps        INT          NOT NULL CHECK (repayment_rate_bps BETWEEN 1 AND 10000),
    outstanding               BIGINT       NOT NULL CHECK (outstanding >= 0),
    eligible_limit            BIGINT       NOT NULL,
    declared_monthly_revenue  BIGINT,
    purpose                   VARCHAR(500),
    status                    VARCHAR(20)  NOT NULL CHECK (status IN ('APPLIED', 'APPROVED', 'REJECTED', 'DISBURSED', 'REPAID')),
    decision_note             VARCHAR(500),
    created_at                TIMESTAMPTZ  NOT NULL DEFAULT now(),
    decided_at                TIMESTAMPTZ,
    disbursed_at              TIMESTAMPTZ,
    repaid_at                 TIMESTAMPTZ,
    CHECK (outstanding <= amount + fee)
);
-- One open advance per seller at a time
CREATE UNIQUE INDEX uq_open_advance ON advances (seller_id) WHERE status IN ('APPLIED', 'APPROVED', 'DISBURSED');
CREATE INDEX idx_advances_merchant ON advances (merchant_id, created_at DESC);

-- ---------------------------------------------------------------------------
-- 4. Payouts and schedules
-- ---------------------------------------------------------------------------
CREATE TABLE payouts (
    id                 UUID PRIMARY KEY,
    merchant_id        UUID         NOT NULL REFERENCES merchants(id),
    seller_id          UUID         NOT NULL REFERENCES sellers(id),
    currency           VARCHAR(3)   NOT NULL,
    gross_amount       BIGINT       NOT NULL CHECK (gross_amount > 0),
    advance_repayment  BIGINT       NOT NULL CHECK (advance_repayment >= 0),
    net_amount         BIGINT       NOT NULL CHECK (net_amount >= 0),
    status             VARCHAR(20)  NOT NULL CHECK (status IN ('PROCESSING', 'PAID', 'FAILED')),
    trigger            VARCHAR(20)  NOT NULL CHECK (trigger IN ('SCHEDULED', 'MANUAL')),
    bank_reference     VARCHAR(40)  UNIQUE,
    failure_reason     VARCHAR(200),
    advance_id         UUID REFERENCES advances(id),
    created_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    settled_at         TIMESTAMPTZ,
    CHECK (advance_repayment + net_amount = gross_amount)
);
CREATE INDEX idx_payouts_merchant_created ON payouts (merchant_id, created_at DESC);
CREATE INDEX idx_payouts_processing ON payouts (created_at) WHERE status = 'PROCESSING';

CREATE TABLE payout_schedules (
    merchant_id     UUID PRIMARY KEY REFERENCES merchants(id),
    frequency       VARCHAR(10)  NOT NULL CHECK (frequency IN ('DAILY', 'WEEKLY', 'MANUAL')),
    minimum_amount  BIGINT       NOT NULL DEFAULT 10000 CHECK (minimum_amount > 0),
    next_run_at     TIMESTAMPTZ,
    last_run_at     TIMESTAMPTZ,
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT now()
);
INSERT INTO payout_schedules (merchant_id, frequency, next_run_at)
SELECT id, 'DAILY', date_trunc('day', now()) + interval '1 day 4 hours 30 minutes' FROM merchants;

-- ---------------------------------------------------------------------------
-- 5. Simulated bank account and reconciliation
-- ---------------------------------------------------------------------------
CREATE TABLE bank_transactions (
    id           BIGSERIAL PRIMARY KEY,
    merchant_id  UUID         NOT NULL REFERENCES merchants(id),
    direction    VARCHAR(6)   NOT NULL CHECK (direction IN ('CREDIT', 'DEBIT')),
    amount       BIGINT       NOT NULL CHECK (amount > 0),
    currency     VARCHAR(3)   NOT NULL,
    reference    VARCHAR(60)  NOT NULL,
    description  VARCHAR(200),
    value_date   DATE         NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX idx_bank_tx_merchant_date ON bank_transactions (merchant_id, value_date);

CREATE TABLE reconciliation_runs (
    id                  UUID PRIMARY KEY,
    merchant_id         UUID         NOT NULL REFERENCES merchants(id),
    source              VARCHAR(20)  NOT NULL CHECK (source IN ('BANK_FEED', 'UPLOAD', 'SCHEDULED')),
    period_from         DATE         NOT NULL,
    period_to           DATE         NOT NULL,
    matched             INT          NOT NULL,
    amount_mismatches   INT          NOT NULL,
    missing_in_bank     INT          NOT NULL,
    unexpected_in_bank  INT          NOT NULL,
    status              VARCHAR(20)  NOT NULL CHECK (status IN ('CLEAN', 'DISCREPANCIES')),
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX idx_recon_runs_merchant ON reconciliation_runs (merchant_id, created_at DESC);

CREATE TABLE reconciliation_items (
    id               BIGSERIAL PRIMARY KEY,
    run_id           UUID         NOT NULL REFERENCES reconciliation_runs(id),
    kind             VARCHAR(20)  NOT NULL CHECK (kind IN ('AMOUNT_MISMATCH', 'MISSING_IN_BANK', 'UNEXPECTED_IN_BANK')),
    reference        VARCHAR(60)  NOT NULL,
    record_type      VARCHAR(20),
    expected_amount  BIGINT,
    bank_amount      BIGINT,
    currency         VARCHAR(3)   NOT NULL,
    note             VARCHAR(200)
);
CREATE INDEX idx_recon_items_run ON reconciliation_items (run_id);

-- ---------------------------------------------------------------------------
-- 6. Transactional outbox (events published to Kafka, or read from /v1/events)
-- ---------------------------------------------------------------------------
CREATE TABLE outbox_events (
    id            BIGSERIAL PRIMARY KEY,
    event_id      UUID         NOT NULL UNIQUE,
    merchant_id   UUID         NOT NULL REFERENCES merchants(id),
    event_type    VARCHAR(60)  NOT NULL,
    aggregate_id  UUID         NOT NULL,
    payload       TEXT         NOT NULL,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    published_at  TIMESTAMPTZ
);
CREATE INDEX idx_outbox_unpublished ON outbox_events (id) WHERE published_at IS NULL;
CREATE INDEX idx_outbox_merchant ON outbox_events (merchant_id, id);

-- ---------------------------------------------------------------------------
-- 7. Exchange rates (rate * 1,000,000, so 85.12 INR per USD = 85120000)
-- ---------------------------------------------------------------------------
CREATE TABLE exchange_rates (
    base         VARCHAR(3)  NOT NULL,
    quote        VARCHAR(3)  NOT NULL,
    rate_micros  BIGINT      NOT NULL CHECK (rate_micros > 0),
    updated_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (base, quote),
    CHECK (base <> quote)
);
INSERT INTO exchange_rates (base, quote, rate_micros) VALUES ('USD', 'INR', 85120000), ('INR', 'USD', 11748);
