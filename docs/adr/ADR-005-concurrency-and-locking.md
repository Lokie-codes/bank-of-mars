# ADR-005: Ordered Pessimistic Locks & Hot-Row Mitigation

- **Status:** Accepted
- **Date:** 2026-12-24

## Context
Baseline docs contradicted themselves: `PRODUCT_DESIGN.md` prescribed ordered pessimistic row locks on only "both account rows" (omitting `FEE_INCOME` and `EARTH_CLEARING`), while also advertising optimistic locking (`accounts.version`) with zero retry strategy or explanation of why both existed. Locking only `from` and `to` either corrupts cached `balance_minor` on system accounts or deadlocks under concurrent transfers.

## Decision
1. **Primary concurrency guard = ordered pessimistic locking (`SELECT ... FOR UPDATE`).**
   - Compute the sorted set of **every** account UUID touched by the journal — **including system accounts** (`FEE_INCOME`, `EARTH_CLEARING_OUT`, `EARTH_CLEARING_IN`, `SUSPENSE`) — sorted strictly ascending by UUID.
   - Lock all rows in one query: `SELECT id, balance_minor, status, allow_negative, normal_side FROM accounts WHERE id = ANY($1) ORDER BY id FOR UPDATE`.
   - Validate account statuses (`ACTIVE`), sufficient balance (`allow_negative || balance_minor >= debit`), and limits **after** acquiring the lock.
   - Update cached `balance_minor` and increment `version = version + 1` as a monotonic write counter / sanity detector (NOT an optimistic retry loop on the hot path).
2. **Hot-row mitigation roadmap (triggers at sustained > ~150 TPS per system account):**
   - Shard hot system accounts (`FEE_INCOME_01..16`, `EARTH_CLEARING_OUT_01..16`) using deterministic hash of `transfer_id` or `user_id` modulo N; reporting sums across shards.
   - Alternatively move system-account cached balances to periodic rollups (never blocking customer transfers on a global single row).
3. **Bounded DB pool:** size HikariCP explicitly (e.g., `maximum-pool-size = 20–30` per instance, matching Postgres CPU/PgBouncer limits) so Java 21 virtual threads never exhaust `max_connections` during conjunction drain.
4. **Lock timeout:** set session `lock_timeout = '3s'` and `statement_timeout = '5s'` on money-path connections so pathological contention fails fast with `503` instead of piling up transactions.

## Alternatives Considered
- **Pure optimistic locking (`version`) with retries:** Rejected for money hot path — causes retry storms on popular merchant or system accounts during conjunction drain.
- **PostgreSQL `SERIALIZABLE` isolation:** Rejected as primary strategy — serialization failures require full app-level retry loops and add SSI predicate-lock overhead compared to explicit sorted `FOR UPDATE`.

## Consequences
- Zero deadlocks across arbitrary interleavings of A→B, B→A, and fee-bearing transfers (verified by Testcontainers concurrency tests).
- Explicit documented scaling trigger for system-account sharding.
