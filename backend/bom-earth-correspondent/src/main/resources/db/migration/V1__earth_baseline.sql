-- =============================================================================
-- Bank of Mars — Companion Earth Correspondent Database (PostgreSQL 16)
-- Intended database: earth_correspondent
--
-- Closes the dual-planet architecture claim: two independent ACID databases,
-- zero cross-planet consensus, joined exclusively by Ed25519-signed, sequenced
-- store-and-forward wire messages and bilateral gross reconciliation.
-- =============================================================================

CREATE OR REPLACE FUNCTION set_updated_at()
RETURNS TRIGGER AS $$
BEGIN
    NEW.updated_at := now();
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE OR REPLACE FUNCTION prevent_mutation()
RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION '% is append-only; % is forbidden', TG_TABLE_NAME, TG_OP;
END;
$$ LANGUAGE plpgsql;

-- Correspondent chart of accounts (custodial reserves + Mars bank vostro liability + gross clearing)
CREATE TABLE earth_accounts (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    account_number      TEXT UNIQUE NOT NULL,
    type                TEXT NOT NULL CHECK (type IN (
        'CUSTOMER_FUNDING', 'BANK_OF_MARS_VOSTRO', 'CUSTODIAN_RESERVE_USD',
        'CUSTODIAN_RESERVE_GBP', 'MARS_CLEARING_OUT', 'MARS_CLEARING_IN',
        'SUSPENSE', 'CORRESPONDENT_FEE_INCOME', 'FX_POSITION'
    )),
    account_class       TEXT NOT NULL CHECK (account_class IN ('ASSET','LIABILITY','EQUITY','REVENUE','EXPENSE')),
    normal_side         TEXT NOT NULL CHECK (normal_side IN ('DEBIT','CREDIT')),
    currency            CHAR(3) NOT NULL CHECK (currency IN ('USD','GBP','MRS')),
    balance_minor       BIGINT NOT NULL DEFAULT 0,
    allow_negative      BOOLEAN NOT NULL DEFAULT FALSE,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (id, currency),
    CHECK (allow_negative OR balance_minor >= 0)
);
CREATE TRIGGER trg_earth_accounts_updated_at BEFORE UPDATE ON earth_accounts
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

CREATE TABLE earth_ledger_entries (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    sequence            BIGINT GENERATED ALWAYS AS IDENTITY UNIQUE,
    journal_id          UUID NOT NULL,
    account_id          UUID NOT NULL,
    side                TEXT NOT NULL CHECK (side IN ('DEBIT','CREDIT')),
    amount_minor        BIGINT NOT NULL CHECK (amount_minor > 0),
    currency            CHAR(3) NOT NULL CHECK (currency IN ('USD','GBP','MRS')),
    wire_ref            TEXT,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    FOREIGN KEY (account_id, currency) REFERENCES earth_accounts(id, currency)
);
CREATE TRIGGER trg_earth_ledger_immutable
    BEFORE UPDATE OR DELETE ON earth_ledger_entries
    FOR EACH ROW EXECUTE FUNCTION prevent_mutation();

-- Inbound wire inbox (Mars -> Earth messages; deduped on (origin_planet, message_seq))
CREATE TABLE mars_wire_inbox (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    origin_planet       TEXT NOT NULL CHECK (origin_planet = 'MARS'),
    message_seq         BIGINT NOT NULL,
    earth_ref           TEXT NOT NULL UNIQUE,
    key_id              TEXT NOT NULL,
    wire_signature_b64  TEXT NOT NULL,
    direction           TEXT NOT NULL CHECK (direction = 'MARS_TO_EARTH'),
    amount_minor        BIGINT NOT NULL CHECK (amount_minor > 0),
    currency            CHAR(3) NOT NULL CHECK (currency IN ('MRS','USD','GBP')),
    to_earth_account_ref TEXT NOT NULL,                -- tokenized / external rail instruction
    payload_sha256      TEXT NOT NULL,
    status              TEXT NOT NULL CHECK (status IN ('RECEIVED','CREDITED','REJECTED','ACK_SENT')),
    received_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    processed_at        TIMESTAMPTZ,
    UNIQUE (origin_planet, message_seq)
);
CREATE INDEX idx_wire_inbox_pending ON mars_wire_inbox(status, received_at) WHERE status IN ('RECEIVED','CREDITED');

-- Outbound wire queue (Earth -> Mars payments + signed acknowledgements)
CREATE TABLE mars_wire_outbox (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    message_seq         BIGINT GENERATED ALWAYS AS IDENTITY UNIQUE,
    kind                TEXT NOT NULL CHECK (kind IN ('EARTH_TO_MARS_PAYMENT','SETTLEMENT_ACK','RECON_SNAPSHOT')),
    earth_ref           TEXT NOT NULL UNIQUE,
    related_mars_seq    BIGINT,
    priority            INT NOT NULL DEFAULT 30 CHECK (priority IN (10,20,30,50)),
    payload_json        JSONB NOT NULL,
    key_id              TEXT NOT NULL,
    wire_signature_b64  TEXT NOT NULL,
    state               TEXT NOT NULL DEFAULT 'QUEUED'
                        CHECK (state IN ('QUEUED','IN_TRANSIT','RETRYING','DELIVERED','DEAD_LETTER')),
    attempts            INT NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    max_attempts        INT NOT NULL DEFAULT 10,
    next_retry_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    locked_by           TEXT,
    locked_until        TIMESTAMPTZ,
    last_error          TEXT,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_wire_outbox_claim
    ON mars_wire_outbox(priority, next_retry_at, message_seq)
    WHERE state IN ('QUEUED','RETRYING');
CREATE TRIGGER trg_wire_outbox_updated_at BEFORE UPDATE ON mars_wire_outbox
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- Earth-side reserve custodian snapshots (feeds Mars reserve_attestations & bilateral recon)
CREATE TABLE custodian_reserve_snapshots (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    as_of_utc           TIMESTAMPTZ NOT NULL,
    usd_balance_minor   BIGINT NOT NULL CHECK (usd_balance_minor >= 0),
    gbp_balance_minor   BIGINT NOT NULL CHECK (gbp_balance_minor >= 0),
    unsettled_in_minor  BIGINT NOT NULL CHECK (unsettled_in_minor >= 0),
    unsettled_out_minor BIGINT NOT NULL CHECK (unsettled_out_minor >= 0),
    custodian_ref       TEXT NOT NULL,
    snapshot_sha256     TEXT NOT NULL,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now()
);

INSERT INTO earth_accounts (account_number, type, account_class, normal_side, currency, allow_negative) VALUES
  ('EARTH-CUST-RESERVE-USD', 'CUSTODIAN_RESERVE_USD',    'ASSET',     'DEBIT',  'USD', FALSE),
  ('EARTH-CUST-RESERVE-GBP', 'CUSTODIAN_RESERVE_GBP',    'ASSET',     'DEBIT',  'GBP', FALSE),
  ('EARTH-BOM-VOSTRO-USD',   'BANK_OF_MARS_VOSTRO',      'LIABILITY', 'CREDIT', 'USD', FALSE),
  ('EARTH-MARS-CLR-OUT',     'MARS_CLEARING_OUT',        'LIABILITY', 'CREDIT', 'MRS', FALSE),
  ('EARTH-MARS-CLR-IN',      'MARS_CLEARING_IN',         'LIABILITY', 'CREDIT', 'MRS', FALSE),
  ('EARTH-CORR-FEE-INC',     'CORRESPONDENT_FEE_INCOME', 'REVENUE',   'CREDIT', 'USD', FALSE),
  ('EARTH-SUSPENSE-USD',     'SUSPENSE',                 'LIABILITY', 'CREDIT', 'USD', TRUE),
  ('EARTH-FX-POSITION',      'FX_POSITION',              'ASSET',     'DEBIT',  'USD', TRUE)
ON CONFLICT (account_number) DO NOTHING;
