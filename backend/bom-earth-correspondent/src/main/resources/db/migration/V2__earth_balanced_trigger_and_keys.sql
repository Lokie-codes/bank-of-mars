-- =============================================================================
-- Bank of Mars — Companion Earth Correspondent Database (PostgreSQL 16)
-- Flyway Migration: V2__earth_balanced_trigger_and_keys.sql
--
-- Migration version reservation:
--   V1   : Baseline schema (accounts, ledger, wire inbox/outbox, reserve snapshots, seed data)
--   V2   : Deferred balanced-journal trigger, optimistic version column, earth_signing_keys,
--          hot-path indexes, and non-owner app role grants/revokes (earth_app)
--   V3+  : Reserved for future schema changes (grant earth_app explicitly on new tables)
--   NOTE : Repeatable dev/load-test seed data belongs outside db/migration/ (e.g. db/seed/)
--          so Flyway never executes synthetic fixtures in production.
-- =============================================================================

-- ============ Optimistic concurrency column ============
ALTER TABLE earth_accounts
    ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0 CHECK (version >= 0);

-- ============ Independent Earth signing key registry ============
-- Mirrors Mars signing_keys lifecycle so Earth Correspondent has zero DB dependency on Mars.
CREATE TABLE IF NOT EXISTS earth_signing_keys (
    key_id              TEXT PRIMARY KEY,              -- e.g. earth-ed25519-2026-q4
    owner_planet        TEXT NOT NULL CHECK (owner_planet IN ('MARS','EARTH')),
    algorithm           TEXT NOT NULL CHECK (algorithm = 'Ed25519'),
    public_key_b64      TEXT NOT NULL,
    status              TEXT NOT NULL CHECK (status IN ('ACTIVE','VERIFY_ONLY','RETIRED')),
    valid_from          TIMESTAMPTZ NOT NULL,
    -- Keep old key VERIFY_ONLY for >= 21 days to cover 14-sol conjunction + drain
    verify_until        TIMESTAMPTZ NOT NULL,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK (btrim(key_id) <> '' AND length(key_id) <= 128 AND key_id ~ '^[A-Za-z0-9][A-Za-z0-9._:-]*$'),
    CHECK (verify_until > valid_from)
);

CREATE INDEX IF NOT EXISTS idx_earth_signing_keys_lookup
    ON earth_signing_keys(owner_planet, status, verify_until);

-- ============ Hot-path indexes ============
CREATE INDEX IF NOT EXISTS idx_earth_ledger_account_seq
    ON earth_ledger_entries(account_id, sequence DESC);

-- Fast deferred enforce_balanced_journal() check under high write concurrency
CREATE INDEX IF NOT EXISTS idx_earth_ledger_journal_curr
    ON earth_ledger_entries(journal_id, currency);

CREATE INDEX IF NOT EXISTS idx_wire_inbox_received
    ON mars_wire_inbox(received_at DESC);

CREATE INDEX IF NOT EXISTS idx_wire_outbox_lease
    ON mars_wire_outbox(locked_until)
    WHERE state = 'IN_TRANSIT' AND locked_until IS NOT NULL;

-- ============ Deferred double-entry balance trigger ============
-- Identical mathematical invariant to Mars: every (journal_id, currency) group must
-- contain at least 2 legs and satisfy SUM(CREDIT) = SUM(DEBIT) at COMMIT time.
CREATE OR REPLACE FUNCTION enforce_balanced_journal()
RETURNS TRIGGER AS $$
DECLARE
    imbalance BIGINT;
    leg_count INT;
BEGIN
    SELECT COUNT(*),
           COALESCE(SUM(CASE WHEN side = 'CREDIT' THEN amount_minor ELSE -amount_minor END), 0)
      INTO leg_count, imbalance
      FROM earth_ledger_entries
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

DROP TRIGGER IF EXISTS trg_earth_ledger_balanced ON earth_ledger_entries;
CREATE CONSTRAINT TRIGGER trg_earth_ledger_balanced
    AFTER INSERT ON earth_ledger_entries
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION enforce_balanced_journal();

-- ============ Non-owner application role hardening (earth_app) ============
-- Role is created NOLOGIN with no hardcoded password; Docker init, Testcontainers,
-- or deployment secret management configures LOGIN + password securely.
DO $$
DECLARE
    target_schema TEXT := current_schema();
    tbl           RECORD;
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'earth_app') THEN
        CREATE ROLE earth_app NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOREPLICATION;
    END IF;

    EXECUTE format('GRANT USAGE ON SCHEMA %I TO earth_app', target_schema);

    FOR tbl IN
        SELECT tablename
          FROM pg_tables
         WHERE schemaname = target_schema
           AND tablename <> 'flyway_schema_history'
    LOOP
        EXECUTE format('GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE %I.%I TO earth_app', target_schema, tbl.tablename);
    END LOOP;

    EXECUTE format('GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA %I TO earth_app', target_schema);

    -- Enforce immutability & non-deletion at the DB role level (also blocks TRUNCATE).
    EXECUTE format('REVOKE UPDATE, DELETE, TRUNCATE ON TABLE %I.earth_ledger_entries FROM earth_app', target_schema);
    EXECUTE format('REVOKE DELETE, TRUNCATE ON TABLE %I.mars_wire_inbox, %I.mars_wire_outbox FROM earth_app', target_schema, target_schema);
END
$$;
