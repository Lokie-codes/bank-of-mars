-- =============================================================================
-- Bank of Mars — Mars Core Banking Database (PostgreSQL 16)
-- Intended Flyway target: src/main/resources/db/migration/V1__mars_baseline.sql
--
-- Design guarantees:
--   1. Currency: UNI (Universal Credit) — NON-ISO 4217 private/experimental currency code
--      (avoids live ISO 4217 ARS Argentine Peso and Austral/ADA symbol collisions).
--      All amounts are integer minor units (BIGINT; 1 UNI = 100 cents). Never float.
--   2. Dual-calendar time: instants stored as TIMESTAMPTZ (UTC); Mars Sol Date
--      (msd_value_date) and Earth value_date set once at creation by a pure cut-off
--      function (Allison & McEwen 2000). Ordering uses ledger sequence, never clocks.
--   3. Accounting: full balance-sheet Chart of Accounts with explicit account_class
--      and normal_side (DEBIT for ASSET/EXPENSE, CREDIT for LIABILITY/EQUITY/REVENUE).
--      Gross bilateral clearing uses separate EARTH_CLEARING_OUT and EARTH_CLEARING_IN
--      accounts so opposite-direction stuck funds NEVER net to zero.
--   4. Immutability & PII separation: ledger_entries and audit_log reject UPDATE/DELETE
--      via trigger (plus DB role REVOKE in deployment). Free-text notes live in erasable
--      transfer_notes; KYC PII lives encrypted in kyc_profiles (GDPR Art. 17(3)(b)).
--   5. Partitioning note: in production scale, ledger_entries, outbox_events,
--      audit_log, and settlement_leg_events should be range-partitioned by month/MSD
--      using UUIDv7 or BIGINT IDENTITY PKs (UUIDv4 shown here only for simplicity).
-- =============================================================================

CREATE EXTENSION IF NOT EXISTS citext;
CREATE EXTENSION IF NOT EXISTS btree_gist;

-- ============ Utility: updated_at trigger ============
CREATE OR REPLACE FUNCTION set_updated_at()
RETURNS TRIGGER AS $$
BEGIN
    NEW.updated_at := now();
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

-- ============ Utility: append-only guard ============
CREATE OR REPLACE FUNCTION prevent_mutation()
RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION '% is append-only; % is forbidden', TG_TABLE_NAME, TG_OP;
END;
$$ LANGUAGE plpgsql;

-- ============ Colonies & Reference Data ============
CREATE TABLE colonies (
    code                TEXT PRIMARY KEY,              -- e.g. GALE, HELLAS, OLYMPUS
    name                TEXT NOT NULL,
    east_longitude_deg  NUMERIC(8,4) NOT NULL
                        CHECK (east_longitude_deg >= 0 AND east_longitude_deg < 360),
    elevation_km        NUMERIC(6,2) NOT NULL,
    active              BOOLEAN NOT NULL DEFAULT TRUE,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- ============ Identity, Auth & RBAC ============
CREATE TABLE users (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    email               CITEXT UNIQUE NOT NULL,
    phone_e164          TEXT UNIQUE CHECK (phone_e164 IS NULL OR phone_e164 ~ '^\+[1-9][0-9]{6,14}$'),
    password_hash       TEXT NOT NULL,                 -- Argon2id PHC string
    residence           TEXT NOT NULL CHECK (residence IN ('MARS','EARTH')),
    colony_code         TEXT REFERENCES colonies(code),
    earth_timezone      TEXT,                          -- IANA tz (e.g. Europe/London)
    status              TEXT NOT NULL DEFAULT 'PENDING_KYC'
                        CHECK (status IN ('PENDING_KYC','ACTIVE','SUSPENDED','CLOSED')),
    failed_login_count  INT NOT NULL DEFAULT 0 CHECK (failed_login_count >= 0),
    locked_until        TIMESTAMPTZ,
    mfa_enabled         BOOLEAN NOT NULL DEFAULT FALSE,
    dek_key_id          TEXT,                          -- per-user DEK ref for GDPR crypto-shredding
    erased_at           TIMESTAMPTZ,                   -- set on GDPR erasure (non-retained PII)
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK ((residence = 'MARS' AND colony_code IS NOT NULL) OR (residence = 'EARTH'))
);
CREATE TRIGGER trg_users_updated_at BEFORE UPDATE ON users
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

CREATE TABLE user_roles (
    user_id             UUID NOT NULL REFERENCES users(id),
    role                TEXT NOT NULL CHECK (role IN ('CUSTOMER','OPS','ADMIN','AUDITOR')),
    granted_by          UUID REFERENCES users(id),
    granted_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, role)
);

CREATE TABLE refresh_tokens (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id             UUID NOT NULL REFERENCES users(id),
    family_id           UUID NOT NULL,                 -- reuse detection revokes entire family
    token_hash          TEXT NOT NULL UNIQUE,          -- SHA-256 of opaque token
    device_id           TEXT,
    expires_at          TIMESTAMPTZ NOT NULL,
    revoked_at          TIMESTAMPTZ,
    replaced_by         UUID REFERENCES refresh_tokens(id),
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_refresh_user_active ON refresh_tokens(user_id) WHERE revoked_at IS NULL;
CREATE INDEX idx_refresh_family      ON refresh_tokens(family_id);

-- Separate PII table: encrypted columns via KMS/per-user DEK (Art. 17(3)(b) AML retention)
CREATE TABLE kyc_profiles (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id             UUID NOT NULL UNIQUE REFERENCES users(id),
    full_name_enc       BYTEA NOT NULL,                -- AEAD ciphertext
    dob_enc             BYTEA NOT NULL,
    address_enc         BYTEA NOT NULL,
    doc_type            TEXT NOT NULL CHECK (doc_type IN ('PASSPORT','NATIONAL_ID','DRIVER_LICENCE')),
    doc_number_enc      BYTEA NOT NULL,
    doc_blind_index     TEXT NOT NULL,                 -- HMAC-SHA256 for dedupe without plaintext
    risk_tier           TEXT NOT NULL DEFAULT 'STANDARD'
                        CHECK (risk_tier IN ('LOW','STANDARD','HIGH')),
    status              TEXT NOT NULL DEFAULT 'PENDING'
                        CHECK (status IN ('PENDING','VERIFIED','REJECTED','EXPIRED')),
    verified_by         UUID REFERENCES users(id),
    verified_at         TIMESTAMPTZ,
    retention_until     TIMESTAMPTZ NOT NULL,          -- e.g. closure + 7 years
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (doc_type, doc_blind_index)
);
CREATE TRIGGER trg_kyc_updated_at BEFORE UPDATE ON kyc_profiles
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- Beneficiary / next-of-kin for frontier mortality & estate probate
CREATE TABLE beneficiaries (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id             UUID NOT NULL REFERENCES users(id),
    contact_ref_enc     BYTEA NOT NULL,                -- AEAD ciphertext
    share_bps           INT NOT NULL CHECK (share_bps > 0 AND share_bps <= 10000),
    jurisdiction_code   CHAR(2),                       -- ISO 3166-1 alpha-2 (OST Art. VIII anchor)
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_beneficiaries_user ON beneficiaries(user_id);

-- ============ Chart of Accounts & Double-Entry Ledger ============
CREATE TABLE accounts (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id             UUID REFERENCES users(id),     -- NULL iff system account
    -- Internal Mars clearing ID (NOT claimed as ISO 13616 IBAN; Earth uses external refs)
    account_number      TEXT UNIQUE NOT NULL,          -- e.g. UNI-GALE-0001-000001
    type                TEXT NOT NULL CHECK (type IN (
        'CHECKING','SAVINGS',                          -- Customer liabilities (CREDIT normal)
        'EARTH_CLEARING_OUT','EARTH_CLEARING_IN',      -- Gross bilateral clearing (NEVER netted)
        'CARD_CLEARING',                               -- Phase 2 clearing
        'SUSPENSE',                                    -- Recon discrepancies (allow +/-)
        'RESERVE_USD','RESERVE_GBP','EARTH_NOSTRO_USD',-- Assets (DEBIT normal)
        'RESERVE_BACKING_UNI',                         -- Currency-board backing asset (UNI leg, DEBIT normal)
        'VAULT_CASH',                                  -- Phase 2 physical cash asset (DEBIT normal)
        'CORRESPONDENT_FEE_EXPENSE','BAD_DEBT',        -- Expenses (DEBIT normal)
        'ISSUANCE','EQUITY',                           -- Equity / contra issuance (CREDIT normal)
        'FEE_INCOME',                                  -- Revenue (CREDIT normal)
        'FX_GAIN_LOSS'                                 -- P&L / rounding dust (allow +/-)
    )),
    account_class       TEXT NOT NULL CHECK (account_class IN ('ASSET','LIABILITY','EQUITY','REVENUE','EXPENSE')),
    normal_side         TEXT NOT NULL CHECK (normal_side IN ('DEBIT','CREDIT')),
    currency            CHAR(3) NOT NULL CHECK (currency IN ('UNI','USD','GBP')),
    status              TEXT NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','FROZEN','CLOSED')),
    allow_negative      BOOLEAN NOT NULL DEFAULT FALSE,
    -- Cached balance expressed in account's normal_side sign:
    --   DEBIT-normal:  SUM(debits) - SUM(credits)
    --   CREDIT-normal: SUM(credits) - SUM(debits)
    balance_minor       BIGINT NOT NULL DEFAULT 0,
    version             BIGINT NOT NULL DEFAULT 0,     -- secondary safety check; hot path uses ordered FOR UPDATE
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (id, currency),
    CHECK ((type IN ('CHECKING','SAVINGS') AND user_id IS NOT NULL)
        OR (type NOT IN ('CHECKING','SAVINGS') AND user_id IS NULL)),
    CHECK ((account_class IN ('ASSET','EXPENSE') AND normal_side = 'DEBIT')
        OR (account_class IN ('LIABILITY','EQUITY','REVENUE') AND normal_side = 'CREDIT')),
    CHECK (allow_negative OR balance_minor >= 0)
);
CREATE INDEX idx_accounts_user ON accounts(user_id) WHERE user_id IS NOT NULL;
CREATE TRIGGER trg_accounts_updated_at BEFORE UPDATE ON accounts
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- Earth-side mapped funding instruments (used by Earth families sending E2M)
CREATE TABLE funding_instruments (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id             UUID NOT NULL REFERENCES users(id),
    kind                TEXT NOT NULL CHECK (kind IN ('BANK_ACCOUNT','CARD_TOKEN','PAYROLL_SOURCE')),
    external_ref_hash   TEXT NOT NULL,                 -- tokenized/hashed external rail ref
    masked_display      TEXT NOT NULL,                 -- e.g. GB-****-1234
    currency            CHAR(3) NOT NULL CHECK (currency IN ('USD','GBP')),
    status              TEXT NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','REVOKED')),
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (user_id, external_ref_hash)
);

-- ============ Exchange Rates & Quotes ============
CREATE TABLE exchange_rates (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    base_currency       CHAR(3) NOT NULL CHECK (base_currency IN ('UNI','USD','GBP')),
    quote_currency      CHAR(3) NOT NULL CHECK (quote_currency IN ('UNI','USD','GBP')),
    rate                NUMERIC(18,8) NOT NULL CHECK (rate > 0),
    effective_at        TIMESTAMPTZ NOT NULL,
    source              TEXT NOT NULL DEFAULT 'CURRENCY_BOARD_FEED',
    approved_by         UUID REFERENCES users(id),
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK (base_currency <> quote_currency),
    UNIQUE (base_currency, quote_currency, effective_at)
);
CREATE INDEX idx_fx_pair_effective ON exchange_rates(base_currency, quote_currency, effective_at DESC);

-- Pre-confirm quote snapshot powering the "honesty before click" modal
CREATE TABLE transfer_quotes (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id             UUID NOT NULL REFERENCES users(id),
    direction           TEXT NOT NULL CHECK (direction IN ('MARS_TO_MARS','MARS_TO_EARTH','EARTH_TO_MARS')),
    source_currency     CHAR(3) NOT NULL CHECK (source_currency IN ('UNI','USD','GBP')),
    target_currency     CHAR(3) NOT NULL CHECK (target_currency IN ('UNI','USD','GBP')),
    amount_minor        BIGINT NOT NULL CHECK (amount_minor > 0),
    fee_minor           BIGINT NOT NULL CHECK (fee_minor >= 0),
    fx_rate             NUMERIC(18,8) NOT NULL CHECK (fx_rate > 0),
    settlement_minor    BIGINT NOT NULL CHECK (settlement_minor > 0),
    msd_value_date      BIGINT NOT NULL,
    value_date          DATE NOT NULL,
    after_cutoff        BOOLEAN NOT NULL DEFAULT FALSE,
    conjunction_active  BOOLEAN NOT NULL DEFAULT FALSE,
    estimated_depart_at TIMESTAMPTZ,
    estimated_arrive_at TIMESTAMPTZ,
    light_time_seconds  INT CHECK (light_time_seconds IS NULL OR light_time_seconds >= 0),
    cutoff_rule_version TEXT NOT NULL DEFAULT 'MTC_1800_V1',
    expires_at          TIMESTAMPTZ NOT NULL,
    consumed_at         TIMESTAMPTZ,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_quotes_user_expires ON transfer_quotes(user_id, expires_at DESC);

-- ============ Transfers & Unified State Machine ============
CREATE TABLE transfers (
    id                          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    initiated_by                UUID NOT NULL REFERENCES users(id),
    direction                   TEXT NOT NULL CHECK (direction IN ('MARS_TO_MARS','MARS_TO_EARTH','EARTH_TO_MARS')),
    kind                        TEXT NOT NULL CHECK (kind IN ('INTERNAL','INTERPLANETARY','REVERSAL','ISSUANCE','REDEMPTION')),
    -- Unified canonical state machine across transfers & earth_settlements
    status                      TEXT NOT NULL CHECK (status IN (
        'INITIATED','QUEUED_FOR_EARTH','IN_TRANSIT','RETRYING',
        'EARTH_RECEIVED','SETTLED','CANCELLED','FAILED','REVERSED','DEAD_LETTER'
    )),
    from_account_id             UUID REFERENCES accounts(id),             -- NULL only for E2M external funding
    to_account_id               UUID REFERENCES accounts(id),             -- NULL only for M2E external payout
    from_funding_instrument_id  UUID REFERENCES funding_instruments(id),  -- required for E2M
    to_earth_account_token      TEXT,                                     -- tokenised external ref (no raw IBAN)
    to_earth_masked             TEXT,                                     -- e.g. GB-****-1234
    quote_id                    UUID REFERENCES transfer_quotes(id),
    amount_minor                BIGINT NOT NULL CHECK (amount_minor > 0),
    fee_minor                   BIGINT NOT NULL DEFAULT 0 CHECK (fee_minor >= 0),
    currency                    CHAR(3) NOT NULL CHECK (currency IN ('UNI','USD','GBP')),
    settlement_amount_minor     BIGINT CHECK (settlement_amount_minor IS NULL OR settlement_amount_minor > 0),
    settlement_currency         CHAR(3) CHECK (settlement_currency IS NULL OR settlement_currency IN ('UNI','USD','GBP')),
    fx_rate                     NUMERIC(18,8) CHECK (fx_rate IS NULL OR fx_rate > 0),
    value_date                  DATE NOT NULL,                            -- Earth UTC business date
    msd_value_date              BIGINT NOT NULL,                          -- Mars Sol Date value date
    cutoff_rule_version         TEXT NOT NULL DEFAULT 'MTC_1800_V1',
    idempotency_key             TEXT NOT NULL,                            -- scoped with initiated_by
    reversal_of                 UUID REFERENCES transfers(id),
    share_token_hash            TEXT UNIQUE,                            -- SHA-256 of read-only tracking link token
    eta_earth_at                TIMESTAMPTZ,
    eta_mars_msd                NUMERIC(14,6),
    cancel_window_until         TIMESTAMPTZ,                            -- pre-dispatch undo deadline
    failure_code                TEXT,
    settled_at                  TIMESTAMPTZ,
    created_at                  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at                  TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (initiated_by, idempotency_key),
    CHECK (
        (direction = 'MARS_TO_MARS'  AND from_account_id IS NOT NULL AND to_account_id IS NOT NULL AND from_account_id <> to_account_id)
     OR (direction = 'MARS_TO_EARTH' AND from_account_id IS NOT NULL AND to_account_id IS NULL     AND to_earth_account_token IS NOT NULL)
     OR (direction = 'EARTH_TO_MARS' AND from_account_id IS NULL     AND to_account_id IS NOT NULL AND from_funding_instrument_id IS NOT NULL)
    ),
    CHECK ((kind = 'REVERSAL' AND reversal_of IS NOT NULL) OR (kind <> 'REVERSAL' AND reversal_of IS NULL))
);
-- Prevent double reversal of the same transfer
CREATE UNIQUE INDEX uq_transfers_reversal_of ON transfers(reversal_of) WHERE reversal_of IS NOT NULL;
CREATE INDEX idx_transfers_from_created   ON transfers(from_account_id, created_at DESC) WHERE from_account_id IS NOT NULL;
CREATE INDEX idx_transfers_to_created     ON transfers(to_account_id, created_at DESC)   WHERE to_account_id IS NOT NULL;
CREATE INDEX idx_transfers_user_created   ON transfers(initiated_by, created_at DESC);
CREATE INDEX idx_transfers_status_msd     ON transfers(status, msd_value_date);
CREATE TRIGGER trg_transfers_updated_at BEFORE UPDATE ON transfers
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- Separate erasable table for customer free-text notes (keeps immutable ledger/transfers PII-free)
CREATE TABLE transfer_notes (
    transfer_id         UUID PRIMARY KEY REFERENCES transfers(id),
    note_enc            BYTEA,                         -- AEAD ciphertext; NULLed on GDPR erasure
    erased_at           TIMESTAMPTZ,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- ============ Immutable Double-Entry Ledger ============
-- Every money movement writes >= 2 rows sharing a journal_id where:
--   SUM(CREDIT amount_minor) = SUM(DEBIT amount_minor)  (enforced via deferred trigger)
CREATE TABLE ledger_entries (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    sequence            BIGINT GENERATED ALWAYS AS IDENTITY UNIQUE, -- authoritative order (ADR-007)
    journal_id          UUID NOT NULL,                 -- groups balanced legs of one posting
    account_id          UUID NOT NULL,
    transfer_id         UUID REFERENCES transfers(id), -- nullable for non-transfer journals (recon/issuance)
    source_type         TEXT NOT NULL CHECK (source_type IN (
        'TRANSFER','REVERSAL','ISSUANCE','REDEMPTION','FEE','FX_ADJUSTMENT',
        'SUSPENSE_BREAK','SUSPENSE_RESOLUTION','WRITE_OFF'
    )),
    source_id           UUID NOT NULL,
    side                TEXT NOT NULL CHECK (side IN ('DEBIT','CREDIT')),
    amount_minor        BIGINT NOT NULL CHECK (amount_minor > 0),
    currency            CHAR(3) NOT NULL CHECK (currency IN ('UNI','USD','GBP')),
    value_date          DATE NOT NULL,
    msd_value_date      BIGINT NOT NULL,
    prev_entry_hash     TEXT,                          -- optional tamper-evident hash chain
    entry_hash          TEXT,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    FOREIGN KEY (account_id, currency) REFERENCES accounts(id, currency)
);
CREATE INDEX idx_ledger_account_seq ON ledger_entries(account_id, sequence DESC);
CREATE INDEX idx_ledger_journal     ON ledger_entries(journal_id);
CREATE INDEX idx_ledger_transfer    ON ledger_entries(transfer_id) WHERE transfer_id IS NOT NULL;
CREATE INDEX idx_ledger_msd_account ON ledger_entries(msd_value_date, account_id);

CREATE TRIGGER trg_ledger_immutable
    BEFORE UPDATE OR DELETE ON ledger_entries
    FOR EACH ROW EXECUTE FUNCTION prevent_mutation();

-- Enforce balanced double-entry per (journal_id, currency) at COMMIT time
CREATE OR REPLACE FUNCTION enforce_balanced_journal()
RETURNS TRIGGER AS $$
DECLARE
    imbalance BIGINT;
    leg_count INT;
BEGIN
    SELECT COUNT(*),
           COALESCE(SUM(CASE WHEN side = 'CREDIT' THEN amount_minor ELSE -amount_minor END), 0)
      INTO leg_count, imbalance
      FROM ledger_entries
     WHERE journal_id = NEW.journal_id
       AND currency   = NEW.currency;

    IF leg_count < 2 THEN
        RAISE EXCEPTION 'Journal % (%) must have at least 2 legs, got %', NEW.journal_id, NEW.currency, leg_count;
    END IF;
    IF imbalance <> 0 THEN
        RAISE EXCEPTION 'Unbalanced journal % (%): net=% minor units', NEW.journal_id, NEW.currency, imbalance;
    END IF;
    RETURN NULL;
END;
$$ LANGUAGE plpgsql;

CREATE CONSTRAINT TRIGGER trg_ledger_balanced
    AFTER INSERT ON ledger_entries
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION enforce_balanced_journal();

-- ============ Interplanetary Settlement Queue & Keys ============
CREATE TABLE signing_keys (
    key_id              TEXT PRIMARY KEY,              -- e.g. mars-ed25519-2026-q4
    owner_planet        TEXT NOT NULL CHECK (owner_planet IN ('MARS','EARTH')),
    algorithm           TEXT NOT NULL CHECK (algorithm = 'Ed25519'),
    public_key_b64      TEXT NOT NULL,
    status              TEXT NOT NULL CHECK (status IN ('ACTIVE','VERIFY_ONLY','RETIRED')),
    valid_from          TIMESTAMPTZ NOT NULL,
    -- Keep old key VERIFY_ONLY for >= 21 days to cover 14-sol conjunction + drain
    verify_until        TIMESTAMPTZ NOT NULL,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK (verify_until > valid_from)
);

-- Single source of truth for cross-planet dispatch (outbox_events publishes domain notifications only)
CREATE TABLE earth_settlements (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    transfer_id         UUID NOT NULL UNIQUE REFERENCES transfers(id),
    message_seq         BIGINT GENERATED ALWAYS AS IDENTITY UNIQUE, -- monotonic wire sequence
    direction           TEXT NOT NULL CHECK (direction IN ('MARS_TO_EARTH','EARTH_TO_MARS')),
    state               TEXT NOT NULL CHECK (state IN (
        'QUEUED_FOR_EARTH','IN_TRANSIT','RETRYING','EARTH_RECEIVED','SETTLED','CANCELLED','FAILED','DEAD_LETTER'
    )),
    -- Anti-Sybil priority tiers: 10=MEDICAL_LIFE_SUPPORT, 20=PAYROLL, 30=FAMILY_PERSONAL, 50=COMMERCIAL
    priority            INT NOT NULL DEFAULT 50 CHECK (priority IN (10,20,30,50)),
    priority_verified   BOOLEAN NOT NULL DEFAULT FALSE,
    attempts            INT NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    max_attempts        INT NOT NULL DEFAULT 10 CHECK (max_attempts > 0),
    next_retry_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    locked_by           TEXT,                          -- worker instance ID lease
    locked_until        TIMESTAMPTZ,                   -- expired lease allows safe re-claim
    earth_ref           TEXT UNIQUE,                   -- idempotent correspondent ref
    key_id              TEXT REFERENCES signing_keys(key_id),
    wire_signature_b64  TEXT,                          -- Ed25519 over canonical wire envelope
    distance_km         BIGINT CHECK (distance_km IS NULL OR distance_km > 0),
    modelled_owlt_ms    INT CHECK (modelled_owlt_ms IS NULL OR modelled_owlt_ms >= 0),
    departed_at         TIMESTAMPTZ,
    earth_received_at   TIMESTAMPTZ,
    settled_at          TIMESTAMPTZ,
    last_error          TEXT,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT now()
);
-- Partial composite index supporting FOR UPDATE SKIP LOCKED priority drain without filesort
CREATE INDEX idx_earth_worker_claim
    ON earth_settlements(priority, next_retry_at, message_seq)
    WHERE state IN ('QUEUED_FOR_EARTH','RETRYING');
CREATE INDEX idx_earth_lease_expiry
    ON earth_settlements(locked_until)
    WHERE state = 'IN_TRANSIT' AND locked_until IS NOT NULL;
CREATE TRIGGER trg_earth_settlements_updated_at BEFORE UPDATE ON earth_settlements
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- Astronomical conjunction calendar (single authoritative blackout source — data, not code)
CREATE TABLE conjunction_calendar (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    conjunction_at      TIMESTAMPTZ NOT NULL UNIQUE,   -- exact Sun-Earth-Mars alignment
    moratorium_start    TIMESTAMPTZ NOT NULL,          -- SEP < ~2 deg uplink moratorium start (~14 sols)
    moratorium_end      TIMESTAMPTZ NOT NULL,
    min_sep_deg         NUMERIC(4,2) CHECK (min_sep_deg IS NULL OR min_sep_deg >= 0),
    source              TEXT NOT NULL DEFAULT 'JPL_HORIZONS',
    override_reason     TEXT,
    updated_by          UUID REFERENCES users(id),
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK (moratorium_end > moratorium_start),
    CHECK (conjunction_at BETWEEN moratorium_start AND moratorium_end),
    EXCLUDE USING gist (tstzrange(moratorium_start, moratorium_end, '[)') WITH &&)
);
CREATE TRIGGER trg_conjunction_updated_at BEFORE UPDATE ON conjunction_calendar
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- ============ Idempotency, Outbox, Audit & Maker-Checker ============
CREATE TABLE idempotency_keys (
    user_id             UUID NOT NULL REFERENCES users(id),
    key                 TEXT NOT NULL,
    http_method         TEXT NOT NULL,
    request_path        TEXT NOT NULL,
    request_hash        TEXT NOT NULL,                 -- SHA-256 of canonical request body
    status              TEXT NOT NULL DEFAULT 'IN_PROGRESS'
                        CHECK (status IN ('IN_PROGRESS','COMPLETED')),
    response_status     INT,
    response_body       JSONB,
    locked_until        TIMESTAMPTZ,
    expires_at          TIMESTAMPTZ NOT NULL,          -- MUST be >= 30 days to span 14-sol conjunction
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, key),
    CHECK ((status = 'IN_PROGRESS') OR (response_status IS NOT NULL AND response_body IS NOT NULL))
);
CREATE INDEX idx_idempotency_expires ON idempotency_keys(expires_at);

-- Domain event outbox (for notifications, webhooks, CDC — NOT duplicate dispatch queue)
CREATE TABLE outbox_events (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    aggregate_type      TEXT NOT NULL,
    aggregate_id        UUID NOT NULL,
    type                TEXT NOT NULL,
    event_version       INT NOT NULL DEFAULT 1,
    trace_id            TEXT NOT NULL,                 -- W3C OTel traceId carried across async hop
    payload             JSONB NOT NULL,                -- NO raw PII
    attempts            INT NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    next_retry_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    locked_by           TEXT,
    locked_until        TIMESTAMPTZ,
    last_error          TEXT,
    published_at        TIMESTAMPTZ,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now()
);
-- Fixed partial index (baseline indexed published_at which was always NULL!)
CREATE INDEX idx_outbox_unpublished
    ON outbox_events(next_retry_at, created_at)
    WHERE published_at IS NULL;

CREATE TABLE audit_log (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    actor_id            UUID REFERENCES users(id),
    actor_role          TEXT NOT NULL,                 -- CUSTOMER | OPS | ADMIN | AUDITOR | SYSTEM
    actor_source        TEXT,                          -- IP/device hash (no raw PII)
    trace_id            TEXT,
    action              TEXT NOT NULL,
    entity_type         TEXT NOT NULL,
    entity_id           TEXT NOT NULL,                 -- TEXT supports UUID and non-UUID PKs
    before_state        JSONB,                         -- allowlisted non-PII snapshot
    after_state         JSONB,
    reason              TEXT NOT NULL,                 -- mandatory per Principle P5
    msd_value_date      BIGINT NOT NULL,
    prev_hash           TEXT,
    entry_hash          TEXT,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK ((actor_role = 'SYSTEM') OR (actor_id IS NOT NULL))
);
CREATE INDEX idx_audit_entity  ON audit_log(entity_type, entity_id, created_at DESC);
CREATE INDEX idx_audit_actor   ON audit_log(actor_id, created_at DESC) WHERE actor_id IS NOT NULL;
CREATE INDEX idx_audit_created ON audit_log(created_at DESC);
CREATE TRIGGER trg_audit_immutable
    BEFORE UPDATE OR DELETE ON audit_log
    FOR EACH ROW EXECUTE FUNCTION prevent_mutation();

-- Four-eyes approval workflow for privileged actions (DLQ replay, suspense write-off, calendar/FX edits)
CREATE TABLE maker_checker_approvals (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    action_type         TEXT NOT NULL CHECK (action_type IN (
        'DLQ_RETRY','SUSPENSE_WRITE_OFF','CONJUNCTION_EDIT','FX_RATE_UPDATE','MANUAL_REVERSAL','BREAK_GLASS_UNLOCK'
    )),
    target_type         TEXT NOT NULL,
    target_id           TEXT NOT NULL,
    payload             JSONB NOT NULL,
    maker_id            UUID NOT NULL REFERENCES users(id),
    maker_reason        TEXT NOT NULL,
    checker_id          UUID REFERENCES users(id),
    checker_reason      TEXT,
    status              TEXT NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','APPROVED','REJECTED','EXPIRED')),
    expires_at          TIMESTAMPTZ NOT NULL,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    decided_at          TIMESTAMPTZ,
    CHECK (checker_id IS NULL OR checker_id <> maker_id)
);
CREATE INDEX idx_approvals_pending ON maker_checker_approvals(status, expires_at) WHERE status = 'PENDING';

-- ============ AML, Sanctions & Disputes ============
CREATE TABLE sanctions_checks (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    transfer_id         UUID NOT NULL REFERENCES transfers(id),
    phase               TEXT NOT NULL CHECK (phase IN ('CREATION','T0_PRE_DRAIN_RESCREEN')),
    list_version        TEXT NOT NULL,
    result              TEXT NOT NULL CHECK (result IN ('CLEAR','POTENTIAL_HIT','CONFIRMED_HIT')),
    checked_at          TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_sanctions_transfer ON sanctions_checks(transfer_id, checked_at DESC);

CREATE TABLE aml_alerts (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    transfer_id         UUID REFERENCES transfers(id),
    user_id             UUID NOT NULL REFERENCES users(id),
    rule_code           TEXT NOT NULL,
    reason_explanation  TEXT NOT NULL,                 -- explainable adverse-action summary
    status              TEXT NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','RELEASED','ESCALATED','BLOCKED')),
    reviewed_by         UUID REFERENCES users(id),
    reviewed_at         TIMESTAMPTZ,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_aml_open ON aml_alerts(status, created_at) WHERE status = 'OPEN';

CREATE TABLE disputes (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    transfer_id         UUID NOT NULL REFERENCES transfers(id),
    opened_by           UUID NOT NULL REFERENCES users(id),
    reason_code         TEXT NOT NULL,
    status              TEXT NOT NULL DEFAULT 'OPEN'
                        CHECK (status IN ('OPEN','PAUSED_CONJUNCTION','INVESTIGATING','RESOLVED_REFUND','RESOLVED_DENIED')),
    sla_deadline_at     TIMESTAMPTZ NOT NULL,          -- paused during solar conjunction moratorium
    resolution_reason   TEXT,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TRIGGER trg_disputes_updated_at BEFORE UPDATE ON disputes
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- ============ Reconciliation, Reserve Proof & Reporting ============
CREATE TABLE reconciliation_runs (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    as_of_mars_msd          BIGINT NOT NULL,
    as_of_earth_utc         TIMESTAMPTZ NOT NULL,
    mars_clearing_out_minor BIGINT NOT NULL,           -- gross outbound pending
    mars_clearing_in_minor  BIGINT NOT NULL,           -- gross inbound pending
    earth_reported_out_minor BIGINT NOT NULL,
    earth_reported_in_minor  BIGINT NOT NULL,
    in_flight_m2e_minor     BIGINT NOT NULL,
    in_flight_e2m_minor     BIGINT NOT NULL,
    unreconciled_suspense   BIGINT NOT NULL,
    lag_sols                INT NOT NULL DEFAULT 0 CHECK (lag_sols >= 0),
    status                  TEXT NOT NULL CHECK (status IN ('CLEAN','IN_FLIGHT_ONLY','BREAK_DETECTED')),
    certificate_hash        TEXT NOT NULL,
    created_at              TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_recon_runs_msd ON reconciliation_runs(as_of_mars_msd DESC);

CREATE TABLE reconciliation_breaks (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    run_id              UUID NOT NULL REFERENCES reconciliation_runs(id),
    transfer_id         UUID REFERENCES transfers(id),
    taxonomy            TEXT NOT NULL CHECK (taxonomy IN ('TIMING','FEE_VARIANCE','DUPLICATE','FX_ROUNDING','MISSING_LEG','UNKNOWN')),
    delta_minor         BIGINT NOT NULL,
    currency            CHAR(3) NOT NULL CHECK (currency IN ('UNI','USD','GBP')),
    status              TEXT NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','ASSIGNED','RESOLVED','WRITTEN_OFF')),
    owner_id            UUID REFERENCES users(id),
    sla_due_at          TIMESTAMPTZ NOT NULL,
    resolved_at         TIMESTAMPTZ,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_recon_breaks_open ON reconciliation_breaks(status, sla_due_at) WHERE status IN ('OPEN','ASSIGNED');

CREATE TABLE reserve_attestations (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    as_of_earth_utc     TIMESTAMPTZ NOT NULL,
    as_of_mars_msd      BIGINT NOT NULL,
    custodian_ref       TEXT NOT NULL,
    usd_reserves_minor  BIGINT NOT NULL CHECK (usd_reserves_minor >= 0),
    uni_supply_minor    BIGINT NOT NULL CHECK (uni_supply_minor >= 0),
    coverage_ratio_bps  INT NOT NULL CHECK (coverage_ratio_bps >= 0), -- 10000 = 100.00%
    attestation_kind    TEXT NOT NULL CHECK (attestation_kind IN ('DAILY_INTERNAL','EXTERNAL_AUDIT')),
    auditor_firm        TEXT,
    report_sha256       TEXT NOT NULL,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Pre-aggregated daily/sol balance snapshots for fast "as-of Sol N" queries
CREATE TABLE daily_account_balances (
    account_id          UUID NOT NULL REFERENCES accounts(id),
    calendar            TEXT NOT NULL CHECK (calendar IN ('MARS_MSD','EARTH_UTC')),
    date_key            BIGINT NOT NULL,               -- MSD integer or YYYYMMDD integer
    closing_balance     BIGINT NOT NULL,
    computed_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (account_id, calendar, date_key)
);

-- Settlement leg events (raw per-request API latency belongs in Prometheus, NOT Postgres!)
CREATE TABLE settlement_leg_events (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    transfer_id             UUID NOT NULL REFERENCES transfers(id),
    attempt_number          INT NOT NULL CHECK (attempt_number > 0),
    leg                     TEXT NOT NULL CHECK (leg IN ('QUEUE_WAIT','MARS_TO_EARTH_LEG','EARTH_TO_MARS_LEG','SETTLEMENT_TOTAL')),
    latency_ms              BIGINT NOT NULL CHECK (latency_ms >= 0),
    distance_km             BIGINT NOT NULL CHECK (distance_km > 0),
    modelled_light_time_ms  BIGINT NOT NULL CHECK (modelled_light_time_ms >= 0),
    link_status             TEXT NOT NULL CHECK (link_status IN ('UP','DEGRADED','MORATORIUM')),
    is_spike                BOOLEAN NOT NULL DEFAULT FALSE,
    trace_id                TEXT,
    msd_date                BIGINT NOT NULL,
    recorded_at             TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (transfer_id, attempt_number, leg)
);
CREATE INDEX idx_leg_events_leg_time ON settlement_leg_events(leg, recorded_at DESC);
CREATE INDEX idx_leg_events_transfer ON settlement_leg_events(transfer_id);

-- ============ Notifications ============
CREATE TABLE notifications (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id             UUID NOT NULL REFERENCES users(id),
    transfer_id         UUID REFERENCES transfers(id),
    type                TEXT NOT NULL,
    dedupe_key          TEXT NOT NULL,
    channel             TEXT NOT NULL DEFAULT 'IN_APP' CHECK (channel IN ('IN_APP','EMAIL','WEBHOOK')),
    payload             JSONB NOT NULL,                -- no raw sensitive PII
    delivery_status     TEXT NOT NULL DEFAULT 'PENDING' CHECK (delivery_status IN ('PENDING','SENT','FAILED')),
    read_at             TIMESTAMPTZ,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (user_id, dedupe_key)
);
CREATE INDEX idx_notifications_user_unread
    ON notifications(user_id, created_at DESC)
    WHERE read_at IS NULL;

-- =============================================================================
-- PHASE 2 DEFERRED TABLES (documented in ADR-012 — intentionally omitted from v1):
--   cards, card_transactions, terminals (mTLS cert + pubkey registry),
--   offline_quotas (keyed by (card_id, terminal_id, sol_date) + ATC counter),
--   atm_withdrawals (signed ECDSA/EMV cryptogram, unique payload hash, server skew flag),
--   organizations, payroll_batches, payroll_batch_items, webhooks, webhook_deliveries.
-- =============================================================================

-- ============ Idempotent Seed Data ============
INSERT INTO colonies (code, name, east_longitude_deg, elevation_km) VALUES
  ('GALE',    'Gale Crater',      137.4417, -4.50),
  ('HELLAS',  'Hellas Planitia',   70.5000, -7.15),
  ('OLYMPUS', 'Olympus Mons',     226.2000, 21.90)
ON CONFLICT (code) DO NOTHING;

-- Full balance-sheet system accounts (explicit normal_side, gross clearing split)
INSERT INTO accounts (account_number, type, account_class, normal_side, currency, allow_negative) VALUES
  ('UNI-SYS-RESERVE-USD',      'RESERVE_USD',               'ASSET',     'DEBIT',  'USD', FALSE),
  ('UNI-SYS-RESERVE-GBP',      'RESERVE_GBP',               'ASSET',     'DEBIT',  'GBP', FALSE),
  ('UNI-SYS-RESERVE-BACK-UNI', 'RESERVE_BACKING_UNI',       'ASSET',     'DEBIT',  'UNI', FALSE),
  ('UNI-SYS-NOSTRO-USD',       'EARTH_NOSTRO_USD',          'ASSET',     'DEBIT',  'USD', FALSE),
  ('UNI-SYS-VAULT-CASH',       'VAULT_CASH',                'ASSET',     'DEBIT',  'UNI', FALSE),
  ('UNI-SYS-ISSUANCE',         'ISSUANCE',                  'EQUITY',    'CREDIT', 'UNI', FALSE),
  ('UNI-SYS-EQUITY',           'EQUITY',                    'EQUITY',    'CREDIT', 'UNI', FALSE),
  ('UNI-SYS-EARTH-CLR-OUT',    'EARTH_CLEARING_OUT',        'LIABILITY', 'CREDIT', 'UNI', FALSE),
  ('UNI-SYS-EARTH-CLR-IN',     'EARTH_CLEARING_IN',         'LIABILITY', 'CREDIT', 'UNI', FALSE),
  ('UNI-SYS-CARD-CLR',         'CARD_CLEARING',             'LIABILITY', 'CREDIT', 'UNI', FALSE),
  ('UNI-SYS-FEE-INCOME',       'FEE_INCOME',                'REVENUE',   'CREDIT', 'UNI', FALSE),
  ('UNI-SYS-CORR-FEE-EXP',     'CORRESPONDENT_FEE_EXPENSE', 'EXPENSE',   'DEBIT',  'USD', FALSE),
  ('UNI-SYS-BAD-DEBT',         'BAD_DEBT',                  'EXPENSE',   'DEBIT',  'UNI', FALSE),
  ('UNI-SYS-SUSPENSE-UNI',     'SUSPENSE',                  'LIABILITY', 'CREDIT', 'UNI', TRUE),
  ('UNI-SYS-FX-GAIN-LOSS-UNI', 'FX_GAIN_LOSS',              'REVENUE',   'CREDIT', 'UNI', TRUE)
ON CONFLICT (account_number) DO NOTHING;

-- Baseline peg rate: 1 UNI = 1.00 USD (currency board)
INSERT INTO exchange_rates (base_currency, quote_currency, rate, effective_at, source) VALUES
  ('UNI', 'USD', 1.00000000, '2026-01-01T00:00:00Z', 'CURRENCY_BOARD_PEG'),
  ('USD', 'UNI', 1.00000000, '2026-01-01T00:00:00Z', 'CURRENCY_BOARD_PEG'),
  ('GBP', 'USD', 1.27000000, '2026-12-24T00:00:00Z', 'SIMULATED_FX_FEED'),
  ('USD', 'GBP', 0.78740157, '2026-12-24T00:00:00Z', 'SIMULATED_FX_FEED')
ON CONFLICT (base_currency, quote_currency, effective_at) DO NOTHING;

-- Real astronomical solar conjunction windows (NO conjunction in 2029; verified vs JPL/ephemeris)
INSERT INTO conjunction_calendar (conjunction_at, moratorium_start, moratorium_end, min_sep_deg, source) VALUES
  ('2026-01-09T11:07:00Z', '2026-01-02T00:00:00Z', '2026-01-16T23:59:59Z', 0.60, 'JPL_HORIZONS'),
  ('2028-03-21T01:56:00Z', '2028-03-14T00:00:00Z', '2028-03-28T23:59:59Z', 0.90, 'JPL_HORIZONS'),
  ('2030-05-25T12:00:00Z', '2030-05-18T00:00:00Z', '2030-06-01T23:59:59Z', 1.10, 'JPL_HORIZONS')
ON CONFLICT (conjunction_at) DO NOTHING;

-- Production deployment grants (run as DB owner against app role `bom_app`):
-- REVOKE UPDATE, DELETE, TRUNCATE ON ledger_entries, audit_log FROM bom_app;
-- REVOKE DELETE, TRUNCATE ON transfers, earth_settlements FROM bom_app;
