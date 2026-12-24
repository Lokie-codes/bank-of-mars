-- Bank of Mars — PostgreSQL 16 schema (Flyway V1 baseline)
-- Money is ALWAYS integer minor units (1 Ares = 100 cents). Never float.
-- Ledger entries are immutable: no UPDATE/DELETE grants in production.

CREATE EXTENSION IF NOT EXISTS pgcrypto;

-- ============ Identity & KYC ============
CREATE TABLE users (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    email           CITEXT UNIQUE NOT NULL,
    phone           TEXT UNIQUE,
    password_hash   TEXT NOT NULL,               -- Argon2id
    residence       TEXT NOT NULL DEFAULT 'MARS'
                    CHECK (residence IN ('MARS','EARTH')),   -- two-sided bank: colonists + Earth families
    status          TEXT NOT NULL DEFAULT 'PENDING_KYC'
                    CHECK (status IN ('PENDING_KYC','ACTIVE','SUSPENDED','CLOSED')),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),     -- UTC instant (Rule 1)
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE kyc_profiles (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id         UUID NOT NULL UNIQUE REFERENCES users(id),
    full_name       TEXT NOT NULL,
    dob             DATE NOT NULL,
    address         TEXT NOT NULL,
    doc_type        TEXT NOT NULL,               -- PASSPORT | NATIONAL_ID | DRIVER_LICENCE
    doc_number      TEXT NOT NULL,
    risk_tier       TEXT NOT NULL DEFAULT 'STANDARD'
                    CHECK (risk_tier IN ('LOW','STANDARD','HIGH')),
    verified_at     TIMESTAMPTZ,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- ============ Accounts & Ledger ============
CREATE TABLE accounts (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id         UUID REFERENCES users(id),   -- NULL for system accounts
    iban            TEXT UNIQUE NOT NULL,        -- e.g. ARS-MARS-0001-XXXX
    type            TEXT NOT NULL CHECK (type IN
                    ('CHECKING','SAVINGS','EARTH_CLEARING','SUSPENSE','FEE_INCOME','CARD_CLEARING')),
    currency        CHAR(3) NOT NULL DEFAULT 'ARS',
    status          TEXT NOT NULL DEFAULT 'ACTIVE'
                    CHECK (status IN ('ACTIVE','FROZEN','CLOSED')),
    balance_minor   BIGINT NOT NULL DEFAULT 0,   -- cache; reconcilable to ledger
    version         BIGINT NOT NULL DEFAULT 0,   -- optimistic locking
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE ledger_entries (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    account_id      UUID NOT NULL REFERENCES accounts(id),
    transfer_id     UUID,                        -- FK added after transfers table
    side            TEXT NOT NULL CHECK (side IN ('DEBIT','CREDIT')),
    amount_minor    BIGINT NOT NULL CHECK (amount_minor > 0),
    currency        CHAR(3) NOT NULL DEFAULT 'ARS',
    memo            TEXT,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_ledger_account_time ON ledger_entries(account_id, created_at);
CREATE INDEX idx_ledger_transfer     ON ledger_entries(transfer_id);

-- ============ Transfers ============
CREATE TABLE transfers (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    from_account_id UUID NOT NULL REFERENCES accounts(id),
    to_account_id   UUID REFERENCES accounts(id),  -- NULL for Earth transfers
    to_earth_account TEXT,                          -- external Earth account ref
    amount_minor    BIGINT NOT NULL CHECK (amount_minor > 0),
    fee_minor       BIGINT NOT NULL DEFAULT 0 CHECK (fee_minor >= 0),
    currency        CHAR(3) NOT NULL DEFAULT 'ARS',
    direction       TEXT NOT NULL DEFAULT 'MARS_TO_MARS'
                    CHECK (direction IN ('MARS_TO_MARS','MARS_TO_EARTH','EARTH_TO_MARS')),
    kind            TEXT NOT NULL CHECK (kind IN ('INTERNAL','EARTH','SCHEDULED','REVERSAL')),
    status          TEXT NOT NULL CHECK (status IN
                    ('INITIATED','QUEUED_FOR_EARTH','IN_TRANSIT','EARTH_RECEIVED',
                     'SETTLED','FAILED','REVERSED','DEAD_LETTER')),
    idempotency_key TEXT NOT NULL,
    value_date      DATE NOT NULL,                  -- Earth business date (UTC calendar)
    msd_value_date  BIGINT NOT NULL,                -- Mars Sol Date value date (Rule 2)
    fx_rate         NUMERIC(18,8),                  -- snapshot for interplanetary transfers
    reversal_of     UUID REFERENCES transfers(id),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (idempotency_key)
);
ALTER TABLE ledger_entries
    ADD CONSTRAINT fk_ledger_transfer FOREIGN KEY (transfer_id) REFERENCES transfers(id);

-- ============ Earth link ============
CREATE TABLE earth_settlements (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    transfer_id     UUID NOT NULL UNIQUE REFERENCES transfers(id),
    state           TEXT NOT NULL CHECK (state IN
                    ('QUEUED','IN_TRANSIT','EARTH_RECEIVED','SETTLED','FAILED','DEAD_LETTER')),
    priority        INT NOT NULL DEFAULT 50,        -- lower = drained first (family transfers before bulk payroll)
    attempts        INT NOT NULL DEFAULT 0,
    next_retry_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    earth_ref       TEXT UNIQUE,                    -- dedupe key at Earth bank
    last_error      TEXT,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_earth_worker ON earth_settlements(state, next_retry_at);

CREATE TABLE earth_link_windows (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    start_at        TIMESTAMPTZ NOT NULL,
    end_at          TIMESTAMPTZ NOT NULL,
    status          TEXT NOT NULL CHECK (status IN ('UP','DEGRADED','BLACKOUT')),
    reason          TEXT
);

-- Conjunction calendar: seeded from real, published astronomical conjunction
-- windows (predicted decades ahead). Data, not code (Rule 6). Ops-editable, audited.
CREATE TABLE conjunction_calendar (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    conjunction_at  TIMESTAMPTZ NOT NULL UNIQUE,    -- exact Earth-Mars-Sun alignment
    blackout_start  TIMESTAMPTZ NOT NULL,
    blackout_end    TIMESTAMPTZ NOT NULL,           -- typically ~14 days
    source          TEXT NOT NULL DEFAULT 'PUBLISHED_EPHEMERIS',
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- ============ ATM & offline banking (P8: the outpost rule) ============
CREATE TABLE offline_quotas (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    card_id         UUID NOT NULL REFERENCES cards(id),
    sol_date        BIGINT NOT NULL,                -- MSD the quota applies to
    remaining_minor BIGINT NOT NULL CHECK (remaining_minor >= 0),
    synced_at       TIMESTAMPTZ NOT NULL,           -- last time the ATM/terminal refreshed
    UNIQUE (card_id, sol_date)
);

CREATE TABLE atm_withdrawals (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    card_id         UUID NOT NULL REFERENCES cards(id),
    account_id      UUID NOT NULL REFERENCES accounts(id),
    amount_minor    BIGINT NOT NULL CHECK (amount_minor > 0),
    currency        CHAR(3) NOT NULL DEFAULT 'ARS',
    quota_snapshot  BIGINT NOT NULL,                -- quota at authorisation time
    signed_payload  TEXT NOT NULL,                  -- card-signed offline authorisation
    status          TEXT NOT NULL DEFAULT 'OFFLINE_AUTHORISED'
                    CHECK (status IN ('OFFLINE_AUTHORISED','SYNCED','RECONCILED','REJECTED')),
    terminal_id     TEXT NOT NULL,
    authorised_at   TIMESTAMPTZ NOT NULL,           -- terminal clock (UTC instant)
    synced_at       TIMESTAMPTZ,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE exchange_rates (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    base_currency   CHAR(3) NOT NULL DEFAULT 'ARS',
    quote_currency  CHAR(3) NOT NULL DEFAULT 'USD',
    rate            NUMERIC(18,8) NOT NULL,
    effective_at    TIMESTAMPTZ NOT NULL,
    source          TEXT NOT NULL DEFAULT 'EARTH_CLEARING_FEED'
);
CREATE INDEX idx_fx_effective ON exchange_rates(effective_at DESC);

-- ============ Cards ============
CREATE TABLE cards (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    account_id          UUID NOT NULL REFERENCES accounts(id),
    pan_token           TEXT NOT NULL UNIQUE,       -- tokenised PAN, never store raw PAN
    last4               CHAR(4) NOT NULL,
    kind                TEXT NOT NULL CHECK (kind IN ('VIRTUAL','PHYSICAL')),
    status              TEXT NOT NULL DEFAULT 'ACTIVE'
                        CHECK (status IN ('ACTIVE','FROZEN','CLOSED')),
    daily_limit_minor   BIGINT NOT NULL DEFAULT 50000,  -- 500.00 Sols
    monthly_limit_minor BIGINT NOT NULL DEFAULT 200000,
    pin_hash            TEXT,                       -- Argon2id
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE card_transactions (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    card_id         UUID NOT NULL REFERENCES cards(id),
    amount_minor    BIGINT NOT NULL CHECK (amount_minor > 0),
    currency        CHAR(3) NOT NULL DEFAULT 'ARS',
    status          TEXT NOT NULL CHECK (status IN ('AUTHORISED','CAPTURED','DECLINED','REVERSED')),
    auth_code       TEXT,
    merchant        TEXT,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_card_tx_card_time ON card_transactions(card_id, created_at);

-- ============ Idempotency, Outbox, Audit, Metrics ============
CREATE TABLE idempotency_keys (
    key             TEXT PRIMARY KEY,
    user_id         UUID NOT NULL REFERENCES users(id),
    request_hash    TEXT NOT NULL,                  -- SHA-256 of canonical request
    response_status INT NOT NULL,
    response_body   JSONB NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE outbox_events (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    aggregate_id    UUID NOT NULL,
    type            TEXT NOT NULL,                  -- e.g. TRANSFER_CREATED
    payload         JSONB NOT NULL,
    published_at    TIMESTAMPTZ,                    -- NULL = unpublished
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_outbox_unpublished ON outbox_events(published_at) WHERE published_at IS NULL;

CREATE TABLE audit_log (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    actor_id        UUID REFERENCES users(id),
    action          TEXT NOT NULL,                  -- e.g. ACCOUNT_OPENED, LIMIT_CHANGED
    entity_type     TEXT NOT NULL,
    entity_id       UUID NOT NULL,
    before_state    JSONB,
    after_state     JSONB,
    reason          TEXT,                           -- required for ops overrides
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_audit_entity ON audit_log(entity_type, entity_id);

CREATE TABLE latency_metrics (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    transfer_id     UUID REFERENCES transfers(id),
    leg             TEXT NOT NULL,                  -- QUEUE_WAIT | EARTH_LEG | SETTLEMENT_TOTAL | API
    latency_ms      BIGINT NOT NULL,
    recorded_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_latency_time ON latency_metrics(recorded_at);

CREATE TABLE notifications (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id         UUID NOT NULL REFERENCES users(id),
    type            TEXT NOT NULL,
    payload         JSONB NOT NULL,
    read_at         TIMESTAMPTZ,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- ============ Seed: system accounts ============
INSERT INTO accounts (iban, type, currency, status) VALUES
  ('ARS-SYS-EARTH-CLEARING', 'EARTH_CLEARING', 'ARS', 'ACTIVE'),
  ('ARS-SYS-SUSPENSE',       'SUSPENSE',       'ARS', 'ACTIVE'),
  ('ARS-SYS-FEE-INCOME',     'FEE_INCOME',     'ARS', 'ACTIVE'),
  ('ARS-SYS-CARD-CLEARING',  'CARD_CLEARING',  'ARS', 'ACTIVE');
