-- =============================================================================
-- Bank of Mars — Companion Earth Correspondent Database (PostgreSQL 16)
-- Flyway Migration: V3__earth_clearing_contra.sql
--
-- Adds gross settlement contra accounts so M2E and E2M clearing journals remain
-- strictly separate (never netting EARTH-MARS-CLR-OUT against EARTH-MARS-CLR-IN)
-- while satisfying the deferred enforce_balanced_journal() trigger.
-- =============================================================================

INSERT INTO earth_accounts (account_number, type, account_class, normal_side, currency, allow_negative) VALUES
  ('EARTH-MARS-CLR-OUT-CONTRA', 'FX_POSITION', 'ASSET', 'DEBIT', 'UNI', TRUE),
  ('EARTH-MARS-CLR-IN-CONTRA',  'FX_POSITION', 'ASSET', 'DEBIT', 'UNI', TRUE)
ON CONFLICT (account_number) DO NOTHING;

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'earth_app') THEN
        GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE earth_accounts, earth_ledger_entries TO earth_app;
        REVOKE UPDATE, DELETE, TRUNCATE ON TABLE earth_ledger_entries FROM earth_app;
    END IF;
END
$$;
