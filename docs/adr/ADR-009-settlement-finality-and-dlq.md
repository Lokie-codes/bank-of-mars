# ADR-009: Settlement Finality, Reversals, DLQ & Priority Tiers

- **Status:** Accepted
- **Date:** 2026-12-24

## Context
Baseline docs left three conflicting state enums (`QUEUED`, `QUEUED_FOR_EARTH`, `RETRYING`), no illegal-transition matrix, no legal moment of **settlement finality**, no double-reversal guard, contradictory priority rules (`payroll+family` vs `"birthdays before payroll"`), and single-actor admin DLQ retries.

## Decision
1. **Single Canonical State Machine** (shared across `transfers.status`, `earth_settlements.state`, and OpenAPI `TransferStatus`):
   - `INITIATED → SETTLED` (internal M2M, single ACID commit)
   - `INITIATED → QUEUED_FOR_EARTH → IN_TRANSIT → EARTH_RECEIVED → SETTLED` (M2E / E2M)
   - `QUEUED_FOR_EARTH → CANCELLED` *(pre-dispatch undo window only; compensating ledger entry releases clearing funds)*
   - `IN_TRANSIT → RETRYING → IN_TRANSIT` *(bounded `attempts < max_attempts`, lease expired or transient error)*
   - `RETRYING → DEAD_LETTER` *(exhausted attempts or hard rejection; never silent drop)*
   - `DEAD_LETTER → QUEUED_FOR_EARTH` *(only via four-eyes `maker_checker_approvals` `DLQ_RETRY`)*
   - `SETTLED → REVERSED` *(only via compensating `REVERSAL` transfer; **`UNIQUE (reversal_of)`** prevents double reversal)*
   - Terminal absorbing states for automated workers: `SETTLED`, `CANCELLED`, `FAILED`, `REVERSED`.
2. **Irrevocable Settlement Finality Moment:**
   - **M2M:** at Mars PostgreSQL `COMMIT` (`SETTLED`).
   - **M2E / E2M:** counterparty credit becomes **irrevocable on receiver commit** (`EARTH_RECEIVED` / Mars-side credit); origin planet records `SETTLED` on verified ACK arrival. If Earth correspondent fails mid-flight before ACK arrives, obligation sits in `EARTH_CLEARING_OUT` pending manual legal claim/bilateral recon — never silently deleted.
3. **Reversal & Fee Policy:**
   - Customers **cannot** call `POST /transfers/{id}/reverse` (prevents friendly fraud after spend). Only `OPS`/`ADMIN` may initiate; settled cross-planet reversals require **maker-checker approval**.
   - Local M2M reversal refunds principal + internal fee. Cross-planet reversal **after** counterparty credit requires recipient consent / formal dispute resolution; non-refundable third-party correspondent fees are booked to `CORRESPONDENT_FEE_EXPENSE` (never silently deducted from principal).
4. **Anti-Sybil Priority Tiers** (`earth_settlements.priority`, lower drains first):
   - **`10` — `MEDICAL_LIFE_SUPPORT`:** Habitat emergency, medical, oxygen/water/power continuity (requires pre-registered verified counterparty + `priority_verified = TRUE`).
   - **`20` — `PAYROLL`:** Verified employer payroll (food/rent/essentials come before gifts!).
   - **`30` — `FAMILY_PERSONAL`:** Individual household remittances (capped per sender per sol; bulk-splitting detected via velocity rules so employers cannot smurf payroll into tier 30).
   - **`50` — `COMMERCIAL`:** Standard merchant/B2B settlements (default).
   - Weighted round-robin drain guarantees **zero starvation** of lower tiers (ADR-003).

## Alternatives Considered
- **"Family before bulk payroll" (baseline):** Rejected — starving colony rent/food payroll behind birthday gifts during a 14-sol blackout is operationally indefensible and easily Sybil-gamed.
- **Unilateral customer reversal:** Rejected — causes instant friendly-fraud losses.

## Consequences
- Crystal-clear legal finality, zero illegal state transitions, zero double reversals, defensible humanitarian priority ordering.
