# ADR-012: Defer Cards, Offline EMV/ATM & Batch Payroll to Phase 2

- **Status:** Accepted
- **Date:** 2026-12-24
- **Supersedes:** Baseline ADR-008 (moved from v1 to Phase 2 with hardened design)

## Context
Baseline v1 scope committed a solo backend builder to virtual/physical cards, PAN tokenization, PIN hashing, simulated ATM hardware, offline card signing, KYC/OTP ceremonies, batch payroll, PDF exports, and a multi-persona React SPA. Moreover, the baseline offline ATM design had critical real-world flaws:
- `offline_quotas` keyed by `UNIQUE (card_id, sol_date)` enabled **N× multi-ATM offline double-spend** during blackout.
- `signed_payload` lacked algorithm, public key, nonce, and replay uniqueness, and `/atm/withdrawals` inherited short-lived user JWTs.
- Martian dust storms, launch mass, dust fouling mechanical dispensers, and sealed O₂-habitat flammability make **paper banknotes & physical ATMs** economically upside-down compared to radiation-hardened **NFC / offline hardware cryptographic purses**.

## Decision
1. **Defer from v1 MVP:**
   - Cards (`cards`, `card_transactions`), PAN vaulting, PIN lockout
   - Physical ATM & offline cryptographic terminals
   - Batch payroll (`organizations`, `payroll_batches`, `pain.001` adapter)
   - Signed external webhooks (`webhooks`, `webhook_deliveries`)
   - Full KYC/OTP vendor integration & PDF statement generator
2. **Preserve hardened Phase-2 design constraints (so v2 extends without rewriting):**
   - **Outpost offline spend (NFC/token over cash):** separate `terminals` table with mTLS client certs + public key registry; `offline_quotas` partitioned by `(card_id, terminal_id, sol_date)` (eliminates N× double-spend!); **EMV-grade chip counters** (`LCOL`, `UCOL`, `CTTA`, monotonic `ATC` replay counter, `SDA/DDA/CDA`, `TC/ARQC/AAC` cryptograms) instead of generic `signed_payload`; offline CRL/hotlist sync; server-side clock-skew flag (`server_received_at - authorised_at`); explicit `BAD_DEBT` loss reserve; bitemporal statement policy (late-arriving Sol 410 spends post on Sol 415 with original `authorised_at = Sol 410` — closed statements are never silently rewritten).
   - **Batch payroll:** `POST /payroll/batches` (`pain.001`-aligned), file SHA-256 checksum, maker-checker CFO approval, line-level partial-failure report, `priority = 20` (`PAYROLL`).
   - **Webhooks:** subscription registry, Ed25519 delivery signatures (`X-BoM-Signature`, `X-BoM-Timestamp`), replay window, exponential backoff + DLQ, events: `transfer.queued`, `transfer.in_transit`, `transfer.settled`, `transfer.failed`, `link.moratorium_started`, `link.moratorium_ended`, `eta.changed`.
   - **Outpost firmware API evolution:** N−1/N−2 backward compatibility window, `Deprecation` / `Sunset` HTTP headers (RFC 8594), capability negotiation header for remote hardware stuck behind dust storms or conjunctions.
   - **Sandbox time-warp:** `/sandbox/*` endpoints (disabled in production) to jump virtual `Clock`, trigger moratoriums, sample 22-min OWLT, and inject DLQ faults without waiting 26 months.

## Alternatives Considered
- **Build stubbed cards & ATM in v1:** Rejected — half-baked crypto and stubbed banking primitives hurt credibility far more than omitting them cleanly.

## Consequences
- Cuts solo v1 implementation timeline from 4–6 months to **2–4 weeks**, maximizing depth, correctness, and test rigor on the core ledger + interplanetary settlement engine.
