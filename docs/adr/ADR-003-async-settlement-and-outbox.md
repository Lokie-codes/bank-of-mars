# ADR-003: Async Settlement Queue vs. Domain Event Outbox

- **Status:** Accepted
- **Date:** 2026-12-24

## Context
Baseline docs maintained two overlapping asynchronous tables — `earth_settlements` and `outbox_events` — without defining which owned cross-planet wire dispatch. That ambiguity risks duplicate correspondent transmissions, divergent retry states, and split audit trails. The baseline schema also lacked worker leases (`locked_by`, `locked_until`), `max_attempts`, anti-starvation priority draining, rate-limited post-conjunction drain caps, graceful shutdown semantics, and W3C trace propagation across async hops. Finally, two critical worker indexes were broken: `idx_outbox_unpublished` indexed `published_at` (always `NULL` for unpublished rows), and the settlement worker index omitted `priority`, forcing filesorts under backlog drain.

## Decision
1. **Strict dual-async separation (single ownership per concern):**
   - Both rows are inserted inside the same ACID money-path PostgreSQL transaction as `transfers` and `ledger_entries` (no dual-write gap, no 2PC).
   - **`earth_settlements` (`settlement` module)** is the **single source of truth** for cross-planet wire dispatch. It exclusively owns `state`, worker leases (`locked_by`, `locked_until`), `attempts` / `max_attempts`, `next_retry_at`, monotonic `message_seq`, anti-Sybil `priority` (+ `priority_verified`), `earth_ref`, Ed25519 signing metadata (`key_id`, `wire_signature_b64`), captured physics (`distance_km`, `modelled_owlt_ms`), leg timestamps (`departed_at`, `earth_received_at`, `settled_at`), and `last_error`.
   - **`outbox_events` (`outbox` module)** publishes **domain notifications, webhooks (Phase 2), and CDC/analytics events only**. It never duplicates Mars↔Earth wire dispatch, never carries wire signatures or `message_seq`, and never calls the Earth correspondent. Payload schemas evolve expand-and-contract via `event_version` (zero breaking payload changes within an N−1 deploy window).
2. **`FOR UPDATE SKIP LOCKED` claiming, leases, backoff/jitter & DLQ:**
   - Workers claim batches with `FOR UPDATE SKIP LOCKED`, immediately stamp `locked_by` (worker instance ID), `locked_until`, and `attempts = attempts + 1` (plus `state = 'IN_TRANSIT'` on `earth_settlements`), and commit **before** performing any network I/O so DB locks are never held across external calls.
   - **Lease heartbeat & expiry reaper:** Active workers extend `locked_until` periodically while processing slow dispatches. A dedicated reaper scans `earth_settlements WHERE state = 'IN_TRANSIT' AND locked_until < now()` (via `idx_earth_lease_expiry`) and returns expired leases to `RETRYING` (if `attempts < max_attempts`) or `DEAD_LETTER` (if exhausted), clearing `locked_by` / `locked_until`.
   - **Exponential backoff with seeded jitter:** Transient failures compute `next_retry_at = now() + min(base * 2^(attempts - 1), max_backoff) + jitter(seed)` using a seeded PRNG (deterministic in tests, spread in production) to avoid thundering-herd retries on transient link blips or conjunction lift.
   - **Bounded retries → `DEAD_LETTER`:** Default `max_attempts = 10` (`earth_settlements.max_attempts`). Exhausted rows (or hard non-retryable rejections) transition to `DEAD_LETTER` — never dropped silently — and page Ops; replay requires four-eyes `maker_checker_approvals` `DLQ_RETRY` ([ADR-009](ADR-009-settlement-finality-and-dlq.md)).
   - **Graceful `SIGTERM` 25s drain:** On `SIGTERM`, workers immediately stop claiming new rows from `earth_settlements` and `outbox_events`, drain in-flight work for up to **25 seconds**, and explicitly release any remaining leases (clearing `locked_by` / `locked_until` and reverting unsent rows to `RETRYING` / `QUEUED_FOR_EARTH` or unpublished state) before exit so rolling deploys do not stall behind lease timeouts.
   - Pre-drain safety: upon moratorium exit (`conjunction_calendar`), `T0_PRE_DRAIN_RESCREEN` sanctions checks execute before releasing queued `earth_settlements` for dispatch.
3. **Weighted round-robin anti-starvation priority draining:**
   - Across `earth_settlements.priority` tiers ([ADR-009](ADR-009-settlement-finality-and-dlq.md)):
     - `10` — `MEDICAL_LIFE_SUPPORT` (`priority_verified = TRUE` required)
     - `20` — `PAYROLL`
     - `30` — `FAMILY_PERSONAL`
     - `50` — `COMMERCIAL` (default)
   - Workers drain with a configurable **weighted round-robin cycle** (default **`4:3:2:1`** across tiers `10:20:30:50`). Unused slots in an empty higher-priority tier immediately fall through to the next ready tier (work-conserving), guaranteeing **tier `50` never starves** during a continuous tier-`10`/`20`/`30` stream or post-conjunction drain.
4. **Rate-limited drain cap (`100–200 tx/s`):**
   - Cross-planet dispatch enforces a configurable token-bucket drain cap of **`100–200 tx/s`** (matching `OPERATIONS_AND_ECONOMICS.md` §1 & §4) so clearing a 14-sol backlog (`1,242,853 s`) never saturates the bounded HikariCP pool (`20–30` connections/pod), PostgreSQL WAL/IOPS, or the Earth correspondent — protecting local **Mars-to-Mars** transfer latency (`p95 < 200 ms`, `p99 < 500 ms`).
5. **W3C OTel `trace_id` propagation & zero plaintext PII:**
   - `outbox_events.trace_id` (`TEXT NOT NULL`) persists the originating W3C OpenTelemetry `trace_id` and propagates it into downstream consumer spans (notifications, webhooks, CDC) across async hops, matching `settlement_leg_events.trace_id` and `audit_log.trace_id` ([ADR-011](ADR-011-observability-and-public-status.md)).
   - **Zero plaintext PII:** `outbox_events.payload` contains only non-sensitive IDs, enums, state transitions, and integer minor-unit amounts — never raw names, emails, addresses, raw IBANs, or free-text `transfer_notes` ([ADR-010](ADR-010-privacy-retention-and-compliance.md)).
6. **Fixed partial worker indexes (`docs/db/schema.sql`):**
   ```sql
   -- Replaces broken baseline index on published_at (which was always NULL)
   CREATE INDEX idx_outbox_unpublished
       ON outbox_events(next_retry_at, created_at)
       WHERE published_at IS NULL;

   -- Supports FOR UPDATE SKIP LOCKED priority drain without filesort
   CREATE INDEX idx_earth_worker_claim
       ON earth_settlements(priority, next_retry_at, message_seq)
       WHERE state IN ('QUEUED_FOR_EARTH','RETRYING');

   -- Supports lease expiry reaper scan
   CREATE INDEX idx_earth_lease_expiry
       ON earth_settlements(locked_until)
       WHERE state = 'IN_TRANSIT' AND locked_until IS NOT NULL;
   ```
   Outbox polling queries filter `WHERE published_at IS NULL AND next_retry_at <= now() AND (locked_until IS NULL OR locked_until < now())` using `idx_outbox_unpublished` and apply `FOR UPDATE SKIP LOCKED`.

## Alternatives Considered
- **Drive wire dispatch from `outbox_events` (single generic queue):** Rejected — forces wire-specific state (`message_seq`, `earth_ref`, `key_id`, `wire_signature_b64`, `distance_km`, `modelled_owlt_ms`, `priority`, `EARTH_RECEIVED`) into a generic notification table and couples notification retries to financial settlement finality.
- **Kafka/broker from day one (replacing Postgres queues):** Rejected for v1 — introduces distributed-transaction/CDC overhead before reaching the ~`1,000 TPS` extraction gate (`OPERATIONS_AND_ECONOMICS.md` §1); `earth_settlements` and `outbox_events` keep ACID coupling in PostgreSQL 16.
- **Strict priority queue (drain all tier `10`/`20`/`30` before any tier `50`):** Rejected — starves `COMMERCIAL` settlements indefinitely under sustained higher-tier traffic or post-conjunction backlog bursts.
- **Unbounded post-conjunction drain:** Rejected — spikes DB pool contention and WAL flush pressure, degrading local Mars-to-Mars payments during conjunction lift.

## Consequences
- Single unambiguous owner for cross-planet settlement state vs. domain event fan-out; zero duplicate wire dispatches from overlapping tables.
- Crash-safe, multi-worker horizontal scaling via `FOR UPDATE SKIP LOCKED`, leases, reaper, and clean 25s `SIGTERM` drains.
- Bounded retries (`max_attempts = 10`) with deterministic jittered backoff and zero silent drops (`DEAD_LETTER` + maker-checker replay).
- Tier `50` (`COMMERCIAL`) makes guaranteed forward progress during blackouts/drains without starving humanitarian/payroll traffic, while the `100–200 tx/s` cap protects Mars-local SLOs.
- End-to-end distributed traces across async hops with zero PII leakage into `outbox_events`, and future extraction of `settlement` (ADR-002) or Kafka CDC migration remains straightforward.
