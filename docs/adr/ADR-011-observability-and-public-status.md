# ADR-011: Observability Split & Conjunction-Aware `/status`

- **Status:** Accepted
- **Date:** 2026-12-24
- **Supersedes:** Baseline ADR-009

## Context
Baseline docs proposed logging raw per-request `API` latencies into PostgreSQL `latency_metrics` (at 1k rps = **86.4M rows/day** inside the hot ledger DB!), lacked `distance_km`/`modelled_light_time_ms` context (making historical spike audits unrecomputable), coupled ops analytics to customer queries, promised an unrealistic `100%` ("every sol") reconciliation SLO, and displayed `"both planets agree as of sol N"` even during a 14-sol blackout (misleading!).

## Decision
1. **Strict telemetry split (right tool per grain):**
   - **High-cardinality / high-volume request metrics (API latency, CPU, HikariCP pool, GC, queue depth)** → **Micrometer → Prometheus → Grafana** (strict metric-label allowlist: `route`, `method`, `status_class`, `direction`, `link_status` — **NEVER** `transfer_id`, `account_id`, or `user_id`!).
   - **Business-level interplanetary leg records** → PostgreSQL **`settlement_leg_events`** (1 row per `(transfer_id, attempt_number, leg)` with captured `distance_km`, `modelled_light_time_ms`, `link_status`, `is_spike`, `trace_id`, `msd_date`).
   - **Distributed tracing** → **OpenTelemetry** (`traceId` persisted in `outbox_events` and `settlement_leg_events` across async hops); tail/head sampling capped (e.g., 5% baseline, 100% errors/spikes/DLQ) so conjunction drains don't flood Tempo/Jaeger.
   - **Custom histogram buckets** for interplanetary legs: `[180s, 300s, 480s, 600s, 900s, 1200s, 1500s, 2700s, 3600s]` (reflecting 3–22 min OWLT and 6–44 min RTT — default millisecond HTTP buckets are useless here!).
2. **Conjunction-Aware Public `/status` Proof:**
   - Never claim *"both planets agree right now"* during a moratorium!
   - Always emit explicit fields: `status` (`CLEAN` | `IN_FLIGHT_ONLY` | `BREAK_DETECTED`), `asOfMarsMsd`, `asOfEarthUtc`, `inFlightM2eMinor`, `inFlightE2mMinor`, `unreconciledSuspenseMinor`, `lagSols`, and `sloWindow = "28d_excl_moratorium"`.
3. **Window-based SLOs with real error budgets** (see `OPERATIONS_AND_ECONOMICS.md` §2): replace `"every sol"` (100%) with `99.9%` of non-moratorium sols cleanly reconciled, explicit measurement windows, and burn-rate alerting.
4. **OLTP/OLAP Isolation:** heavy analytics, historical percentile queries, and regulator exports run against a **read replica / CDC export** (ClickHouse/DuckDB/Parquet) — never against the hot money-moving primary.

## Alternatives Considered
- **Query raw `API` rows from Postgres `latency_metrics`:** Rejected — severe WAL/index bloat and lock/cache starvation on the ledger DB.
- **Unfiltered p95 including conjunction blackouts:** Rejected — one 14-sol moratorium destroys p95 for the entire quarter, hiding real non-blackout regressions.

## Consequences
- Bounded cardinality, zero OLTP interference, reproducible historical spike audits, and genuinely honest public status reporting.
