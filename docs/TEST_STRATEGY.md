# Bank of Mars — QA & Adversarial Test Strategy

Companion test specification for Phases 1–3 (no tests implemented yet). Every test class below maps directly to an architectural invariant or baseline audit defect.

---

## 1. Determinism & Test Harness Foundations

- **Virtual `Clock` injection:** zero direct calls to `Instant.now()` or `LocalDate.now()` in domain logic (ArchUnit-enforced!). All cut-offs, conjunction flips, leases, token expiries, and quote TTLs consume an injected `java.time.Clock`.
- **Seeded PRNG:** backoff jitter and simulated light-time noise accept a fixed seed in tests for 100% reproducible failures.
- **Real PostgreSQL 16 (Testcontainers):** both `docs/db/schema.sql` and `docs/db/earth_correspondent.sql` boot from scratch in CI; **no H2** (H2 cannot validate `citext`, `btree_gist`, `SKIP LOCKED`, `DEFERRABLE` triggers, or `REVOKE`).
- **Contract testing:** `spectral` lint on `docs/api/openapi.yaml` + **Schemathesis** property fuzzing against running Spring Boot endpoints in CI.

---

## 2. Ten `jqwik` Property-Based Ledger Invariants

*Fixes the baseline contradiction where `sum=0` + `no negative balance` was impossible without issuance/contra accounts.*

1. **Per-currency conservation:** Across *every* random interleaving of mints, burns, M2M, M2E, E2M, fees, and reversals, for every currency `c ∈ {MRS, USD, GBP}`:
   `Σ CREDIT(amount_minor) − Σ DEBIT(amount_minor) == 0` over all `ledger_entries`.
2. **Normal-side balance cache parity:** For every account `a`, `a.balance_minor` equals `Σ(debits) − Σ(credits)` (if `normal_side = DEBIT`) or `Σ(credits) − Σ(debits)` (if `normal_side = CREDIT`).
3. **Non-negative customer liabilities:** For every account where `allow_negative = FALSE`, `balance_minor >= 0` after every committed transaction.
4. **Single-currency leg closure:** Every `journal_id` balances to `0` **per currency** with `COUNT(*) >= 2` legs.
5. **Monotonic ledger sequence:** Reading `ledger_entries` by `sequence ASC` yields strictly increasing values with zero duplicates.
6. **Immutability:** Any `UPDATE`, `DELETE`, or `TRUNCATE` attempted by `bom_app` on `ledger_entries` or `audit_log` fails with permission/trigger exception.
7. **Double-reversal impossibility:** Attempting two `REVERSAL` transfers for the same `reversal_of` UUID succeeds at most once (`uq_transfers_reversal_of`).
8. **Idempotency replay invariance:** Replaying the same `(user_id, idempotency_key)` with identical payload returns the exact stored status & body and writes zero additional `ledger_entries`; reusing with a changed body returns `409 IDEMPOTENCY_CONFLICT`.
9. **State-machine legality:** For any generated command sequence, `transfers.status` and `earth_settlements.state` only follow transitions approved in [ADR-009](adr/ADR-009-settlement-finality-and-dlq.md); terminal absorbing states never regress.
10. **Pure cut-off determinism & fee conservation:** `net + fee == gross`, and `assignValueDate(instant)` is pure, monotonic, and independent of JVM default timezone or host locale.

---

## 3. Adversarial Chaos, Concurrency & Boundary Matrix

| Category | Scenario | Expected Outcome |
|---|---|---|
| **Crash / partial commit** | Fault after ledger insert, before step 6 commit | Full rollback; zero orphan `ledger_entries`, `outbox_events`, or `COMPLETED` idempotency row |
| **Crash post-commit** | Drop TCP socket after `COMMIT` before HTTP response | Client retries same `Idempotency-Key` → receives original `201`/`202`, zero double-debit |
| **TOCTOU idempotency race** | 10 concurrent identical POSTs with same `(user_id, key)` | Exactly 1 executes; others receive `409 IDEMPOTENCY_IN_PROGRESS` (`Retry-After`) or exact replay; 1 debit total |
| **Cross-user idempotency** | User A and User B submit identical UUID key | Both succeed independently; zero collision or oracle |
| **Deadlock stress** | 50 threads firing A→B, B→A, and fee-bearing transfers concurrently | Zero deadlocks (sorted `FOR UPDATE` incl. `FEE_INCOME` / `EARTH_CLEARING_*`); exact final sum |
| **Outbox crash** | Kill publisher after broker emit, before `published_at` | Downstream consumer dedupes on event ID; traceId intact |
| **Stuck worker lease** | Kill settlement worker mid-`IN_TRANSIT` | Lease reaper resets row after `locked_until`; next worker retries safely; Earth dedupes on `(origin_planet, message_seq)` |
| **Duplicate / out-of-order ACK** | Deliver identical `SETTLEMENT_ACK` twice; deliver ack before local transition; deliver mismatched `payload_sha256` | Duplicate = idempotent no-op; out-of-order = handled/alerted safely; hash mismatch = reject + Sev-1 alert |
| **Reversal vs ACK race** | Ops submits reversal concurrently with arriving `EARTH_RECEIVED` ACK | Mutual lock serializes outcome; never both reversed AND credited uncompensated |
| **Key rotation across blackout** | Sign msg with `key_v1` at `moratorium_start - 1h`; rotate to `key_v2`; drain at `moratorium_end + 1h` | Verifies cleanly via `VERIFY_ONLY` overlap (`>= 21d`) |
| **Poison-pill & starvation** | Inject 50 permanently failing tier-10/30 rows + continuous tier-30 stream | Failed rows move to `DEAD_LETTER` after `max_attempts=10`; weighted round-robin still drains tier-50 |
| **Cut-off & leap boundaries** | `17:59:59.999` vs `18:00:00.000` vs `18:00:00.001` MTC; `23:59:60` UTC leap second; `moratorium_start - 60s` | Exact half-open rule (`>= 18:00:00` → `MSD + 1`); mid-flight blackout transition handled cleanly |
| **Golden Mars24 vectors** | Cross-check `time` module vs NASA Mars24 (`2026-12-24T17:04:00Z` → `MSD 54382.1750`, `MTC 04:11:58`, `Gale 13:21:44`, `214M km → 11m 53.8s`) | Exact match within `±1 s` |
| **T+0 sanctions re-screen** | Sanction recipient on Day 5 of simulated 14-sol moratorium | Transfer held in `aml_alerts` at `T+0` before wire dispatch |
| **Security / BOLA / RBAC** | User A reads User B's `/accounts/{id}/ledger`, `/transfers/{id}/journey`; customer calls `/reverse`, `/retry`, or `checker == maker` | All return `403`/`404` as specified; zero leaks; `/register` returns uniform `202` |
| **Redis outage** | Stop Redis via Toxiproxy mid-traffic | Idempotency still succeeds via PG16; auth/money rate limits fail closed (`503`) or tightened local cap |
| **Phase-2 offline ATM** | Clock rewound to yesterday's `sol_date`; two offline terminals hit 100% quota; replay `signed_payload` | Rejected on `ATC` replay / clock-skew flag / per-terminal sub-quota |

---

## 4. `k6` Load & Conjunction-Drain Scenario

Committed under `load/conjunction-drain.js` (Phase 3):
- **Baseline steady-state:** 50 TPS local M2M + 5 TPS cross-planet for 5 min (`p95 < 200 ms` local, zero deadlocks, HikariCP < 80%).
- **Conjunction-drain spike:** Pre-load **100,000** queued cross-planet rows (simulated blackout backlog across priority tiers `10/20/30/50`, plus 0.5% poison pills), inject live 10 TPS arrivals, flip moratorium off, and record:
  - Total drain duration (`s`) & sustained `tx/s`
  - `p50`/`p95`/`p99` API latency during drain (proves drain doesn't starve local M2M!)
  - Priority-tier wait times (proves tier `50` isn't starved)
  - DB CPU, WAL growth, HikariCP active/pending, DLQ count
  - Post-drain `reconciliation_runs` status (`CLEAN`, `unreconciled_suspense == 0`)
- Commit raw summary JSON + honest hardware spec in root `README.md`.
