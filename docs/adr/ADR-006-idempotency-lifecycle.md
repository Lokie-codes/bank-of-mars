# ADR-006: User-Scoped Idempotency Lifecycle & 30-Day TTL

- **Status:** Accepted
- **Date:** 2026-12-24
- **Supersedes:** Baseline ADR-005

## Context
Baseline `idempotency_keys` used a **global** `key TEXT PRIMARY KEY` (allowing cross-user collision/key-probing DoS), stored only completed responses (no `IN_PROGRESS` row for concurrent identical POSTs — classic TOCTOU race), and defined **no TTL/retention** (a default 24h TTL destroys replay safety across a 14-sol conjunction blackout!).

## Decision
1. **User-scoped primary key:** `PRIMARY KEY (user_id, key)` (mirrored by `UNIQUE (initiated_by, idempotency_key)` on `transfers`). Two users can safely submit the same UUID with zero interference.
2. **Canonical request hash:** SHA-256 over HTTP method, path, and canonical JSON body.
3. **Two-state lifecycle (`IN_PROGRESS` → `COMPLETED`):**
   - Step 1 (separate short tx or savepoint): `INSERT INTO idempotency_keys (..., status='IN_PROGRESS', locked_until=now()+30s, expires_at=now()+INTERVAL '30 days') ON CONFLICT DO NOTHING`.
   - If inserted: execute money transaction; on commit, atomically update row to `status='COMPLETED'`, store `response_status` and `response_body` in the **same commit**. On rollback, delete the `IN_PROGRESS` row (so client can safely retry).
   - If row exists and `request_hash` differs → **`409 IDEMPOTENCY_CONFLICT`**.
   - If row exists, `status='COMPLETED'`, `request_hash` matches → return stored `response_status` and `response_body` verbatim.
   - If row exists, `status='IN_PROGRESS'`, `locked_until > now()` → **`409 IDEMPOTENCY_IN_PROGRESS`** with `Retry-After: 2`.
   - If row exists, `status='IN_PROGRESS'`, `locked_until <= now()` → stale crashed attempt; atomically re-claim via conditional `UPDATE`.
4. **TTL >= 30 days:** retention window MUST exceed `14-sol conjunction (14.4 d) + drain buffer (~2 d) + client offline retry margin`. Nightly batched purge deletes rows where `expires_at < now()` (avoiding giant `DELETE` locks).
5. **Redis role:** optional negative/positive fast-path cache ONLY; Redis outage falls straight through to PostgreSQL PK constraint (correctness never depends on Redis).
6. **Note on PII:** `response_body` stored in `idempotency_keys` must never include raw KYC PII or free-text `note` bodies.

## Alternatives Considered
- **24-hour TTL (common SaaS default):** Rejected — fails immediately during a 14-sol conjunction blackout.
- **Global unique key:** Rejected — cross-tenant collision and existence-oracle risk.
- **Redis-only idempotency:** Rejected — volatile cache loss causes double payments.

## Consequences
- Eliminates double-debit under UI double-click, dropped responses, concurrent races, and 14-sol delayed replays.
- Storage sizing budgeted explicitly (see `OPERATIONS_AND_ECONOMICS.md`).
