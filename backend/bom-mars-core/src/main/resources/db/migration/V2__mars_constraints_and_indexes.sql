-- =============================================================================
-- Bank of Mars — Mars Core Banking Database (PostgreSQL 16)
-- Flyway Migration: V2__mars_constraints_and_indexes.sql
--
-- Migration version reservation:
--   V1   : Baseline schema (29 tables, constraints, triggers, reference seed data)
--   V2   : Non-owner app role grants/revokes (bom_app), key constraints, hot-path indexes
--   V3+  : Reserved for future schema changes (grant bom_app explicitly on new tables)
--   NOTE : Repeatable dev/load-test seed data belongs outside db/migration/ (e.g. db/seed/)
--          so Flyway never executes synthetic fixtures in production.
-- =============================================================================

-- ============ Key ID format guard ============
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
          FROM pg_constraint
         WHERE conname = 'chk_signing_keys_key_id_format'
           AND conrelid = 'signing_keys'::regclass
    ) THEN
        ALTER TABLE signing_keys
            ADD CONSTRAINT chk_signing_keys_key_id_format
            CHECK (btrim(key_id) <> '' AND length(key_id) <= 128 AND key_id ~ '^[A-Za-z0-9][A-Za-z0-9._:-]*$');
    END IF;
END
$$;

-- ============ Hot-path & observability indexes ============
-- NOTE: earth_settlements(priority, next_retry_at, message_seq) WHERE state IN ('QUEUED_FOR_EARTH','RETRYING')
--       already exists as idx_earth_worker_claim in V1.
-- NOTE: transfers(share_token_hash) already has a UNIQUE btree index (transfers_share_token_hash_key) in V1.

-- Fast /status & /admin/earth-queue filtering/counts without scanning 100k-500k rows
CREATE INDEX IF NOT EXISTS idx_earth_settlements_state_count
    ON earth_settlements(state, priority);

-- Fast deferred enforce_balanced_journal() trigger check under high write concurrency
CREATE INDEX IF NOT EXISTS idx_ledger_entries_journal_curr
    ON ledger_entries(journal_id, currency);

-- Phase-scoped sanctions screening lookup (creation vs T0 pre-drain rescreen)
CREATE INDEX IF NOT EXISTS idx_sanctions_transfer_phase
    ON sanctions_checks(transfer_id, phase, checked_at DESC);

-- Reaping stale IN_PROGRESS idempotency locks
CREATE INDEX IF NOT EXISTS idx_idempotency_status_locked
    ON idempotency_keys(locked_until)
    WHERE status = 'IN_PROGRESS';

-- Recent reconciliation runs feed
CREATE INDEX IF NOT EXISTS idx_recon_runs_created
    ON reconciliation_runs(created_at DESC);

-- Key rotation & verification lookup by planet, lifecycle status, and verify_until horizon
CREATE INDEX IF NOT EXISTS idx_signing_keys_lookup
    ON signing_keys(owner_planet, status, verify_until);

-- Windowed SLO / status queries over settlement leg events
CREATE INDEX IF NOT EXISTS idx_settlement_leg_events_msd_leg_spike
    ON settlement_leg_events(msd_date, leg, is_spike);

-- ============ Non-owner application role hardening (bom_app) ============
-- Role is created NOLOGIN with no hardcoded password; Docker init, Testcontainers,
-- or deployment secret management configures LOGIN + password securely.
DO $$
DECLARE
    target_schema TEXT := current_schema();
    tbl           RECORD;
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'bom_app') THEN
        CREATE ROLE bom_app NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOREPLICATION;
    END IF;

    EXECUTE format('GRANT USAGE ON SCHEMA %I TO bom_app', target_schema);

    FOR tbl IN
        SELECT tablename
          FROM pg_tables
         WHERE schemaname = target_schema
           AND tablename <> 'flyway_schema_history'
    LOOP
        EXECUTE format('GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE %I.%I TO bom_app', target_schema, tbl.tablename);
    END LOOP;

    EXECUTE format('GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA %I TO bom_app', target_schema);

    -- Enforce immutability & non-deletion at the DB role level (also blocks TRUNCATE).
    EXECUTE format('REVOKE UPDATE, DELETE, TRUNCATE ON TABLE %I.ledger_entries, %I.audit_log FROM bom_app', target_schema, target_schema);
    EXECUTE format('REVOKE DELETE, TRUNCATE ON TABLE %I.transfers, %I.earth_settlements FROM bom_app', target_schema, target_schema);
END
$$;
