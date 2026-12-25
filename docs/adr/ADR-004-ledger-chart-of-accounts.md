# ADR-004: Double-Entry Ledger, Normal Balances & Gross Clearing

- **Status:** Accepted
- **Date:** 2026-12-24
- **Supersedes:** Baseline ADR-004

## Context
Baseline docs made four foundational banking-accounting errors:
1. Applied `balance = Σ credits − Σ debits` globally, which prints **asset accounts negative**.
2. Omitted `RESERVE_USD`, `RESERVE_GBP`, `EARTH_NOSTRO_USD`, `ISSUANCE`, `EQUITY`, `VAULT_CASH`, `CORRESPONDENT_FEE_EXPENSE`, `BAD_DEBT`, and `FX_GAIN_LOSS` — making 1:1 currency-board minting impossible in balanced double-entry.
3. Used a single `EARTH_CLEARING` account for both directions, **netting outbound and inbound stuck transfers to zero** and hiding gross Herstatt exposure (and mislabeled a clearing account as a *nostro*).
4. Left a single-legged settlement statement in the brainstorm doc and lacked DB-level balance/immutability/currency guards.

## Decision
1. **Explicit `account_class` + `normal_side` on every account:**
   - `ASSET` / `EXPENSE` → `normal_side = 'DEBIT'`; balance = `Σ debits − Σ credits`.
   - `LIABILITY` / `EQUITY` / `REVENUE` → `normal_side = 'CREDIT'`; balance = `Σ credits − Σ debits`.
2. **Gross bilateral clearing separation:** separate `EARTH_CLEARING_OUT` (M2E pending) and `EARTH_CLEARING_IN` (E2M pending). Never net them on balance sheets or reconciliation certificates.
3. **Database-enforced invariants:**
   - `ledger_entries.sequence` (`BIGINT GENERATED ALWAYS AS IDENTITY UNIQUE`) is the authoritative ordering key (gaps allowed on rollback; strictly monotonic).
   - `DEFERRABLE INITIALLY DEFERRED` constraint trigger `trg_ledger_balanced` enforces `COUNT(*) >= 2` and `SUM(CREDIT) = SUM(DEBIT)` per `(journal_id, currency)` at `COMMIT`.
   - Composite FK `(account_id, currency) REFERENCES accounts(id, currency)` prevents cross-currency postings in a single leg.
   - `BEFORE UPDATE OR DELETE` trigger + production `REVOKE UPDATE, DELETE, TRUNCATE` enforce immutability.
4. **Canonical T-account examples (Mars side — single-currency balanced journals):**
   - **Mint (`100.00 MRS` issued against verified `100.00 USD` custodian deposit):**
     - *Earth correspondent DB (`USD`):* `DR CUSTODIAN_RESERVE_USD 10000` / `CR BANK_OF_MARS_VOSTRO_USD 10000`
     - *Mars DB (`MRS` issuance, matched 1:1 against verified USD reserves in `reserve_attestations`):* `DR RESERVE_BACKING_MRS 10000` / `CR Customer CHECKING 10000`
   - **M2M transfer (`150.00 MRS`, fee `0.50 MRS`):**
     - `DR Sender CHECKING 15050`
     - `CR Recipient CHECKING 15000`
     - `CR FEE_INCOME 50`
   - **M2E initiate (`150.00 MRS`, fee `1.50 MRS`):**
     - `DR Sender CHECKING 15150`
     - `CR EARTH_CLEARING_OUT 15000`
     - `CR FEE_INCOME 150`
   - **M2E settled on verified Earth ack (`MRS` leg on Mars; paired `USD` payout leg on Earth correspondent):**
     - *Mars:* `DR EARTH_CLEARING_OUT 15000` / `CR RESERVE_BACKING_MRS 15000`
     - *Earth:* `DR BANK_OF_MARS_VOSTRO_USD 15000` / `CR CUSTOMER_FUNDING/PAYOUT_USD 15000`
   - **E2M receive on Mars (after Earth collects `GBP`, converts `GBP → USD → MRS`):**
     - *Mars:* `DR RESERVE_BACKING_MRS 15000` / `CR EARTH_CLEARING_IN 15000`, followed immediately by `DR EARTH_CLEARING_IN 15000` / `CR Recipient CHECKING 15000` (keeping `EARTH_CLEARING_IN` strictly gross while in-flight!)
   - **Reversal (compensating entry only):** new `journal_id` reversing each leg, `UNIQUE (reversal_of)` preventing double reversals.
5. **External audit vs. internal attestation:** daily published hashes are `DAILY_INTERNAL` attestations, not audits. Real trust requires periodic `EXTERNAL_AUDIT` records checking off-ledger custodian liens/encumbrances.
6. **Currency-board mechanics (HKD-inspired):** explicitly specify bilateral redemption/burn, >100% reserve buffer target (e.g., 102–105% T-bill/cash), strong/weak convertibility spread bounds, and conjunction-window redemption queues when Earth-side arbitrage halts for 14 sols.

## Alternatives Considered
- **Single signed `amount_minor` column:** Rejected — makes `SUM` queries ambiguous and hides debit/credit direction bugs.
- **Single netted `EARTH_CLEARING`:** Rejected — masks gross Herstatt settlement exposure during blackouts.

## Consequences
- Every monetary conservation invariant holds mathematically (including mint/burn), unblocking exact `jqwik` property tests.
- Slightly more careful posting code because every FX conversion posts explicit balanced legs **per currency**.
