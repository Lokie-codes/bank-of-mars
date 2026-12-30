# Bank of Mars — Implementation Guide

*A clear, owner-oriented walkthrough of **what was built**, **how each backend subsystem works**, **how to use Swagger UI**, **how observability is wired**, and **how everything is tested**.*

---

## 1. Executive Summary

Bank of Mars is a **backend-only, observable interplanetary core banking system** (the prior frontend UI and design drafts were removed at your request):

- **Backend (Java 21 / Spring Boot 3.4.5 / PostgreSQL 16 / Redis 7):** Three Maven modules (`bom-wire-contract`, `bom-mars-core`, `bom-earth-correspondent`) implementing an immutable double-entry ledger, Ed25519-signed asynchronous wire settlement with `>= 21`-day dual-key overlap, four-eyes maker-checker governance, DLQ handling, gross bilateral reconciliation, Mars24 timekeeping, SQL-backed Analytics APIs, structured JSON logging with a bounded in-memory ring buffer, and Prometheus/OTel metrics.
- **Interactive Swagger UI / OpenAPI 3 (`springdoc-openapi-starter-webmvc-ui:2.8.6`):** Live interactive docs with Bearer JWT authorization on **Mars Core** (`http://127.0.0.1:8080/swagger-ui.html`, **50 live paths**) and **Earth Correspondent** (`http://127.0.0.1:8081/swagger-ui.html`, **3 live paths**), alongside the static contract at `docs/api/openapi.yaml` (`v2.2.0`, **49 paths / 53 operations**).
- **Observability (`backend/infra/`):** Grafana **Loki 3.3.2 + Promtail** centralized structured logging, **Tempo 2.6.1** distributed tracing, **OpenTelemetry Collector**, **Prometheus** with **20 alert rules**, and **5 provisioned Grafana dashboards (91 panels total)** with cross-datasource correlation links.
- **Verification:** **294/294** backend tests passing via `mvn verify -Pit -B` (including `FullStackApiJourneyIT`, `DualPlanetReconciliationIT`, `RedisRateLimiterIT`, `WireEnvelopeVerifierTest`, and all chaos/concurrency ITs), plus measured stress benchmarks.

### System Architecture

```mermaid
flowchart TB
    CLIENT["API Clients / Swagger UI<br/>(Bearer JWT + Idempotency-Key)"]

    subgraph Mars["Mars Core (bom-mars-core · :8080 / :18080)"]
        SEC["SecurityConfig + Auth + RBAC + Rate Limit"]
        CORE["Ledger + Transfer + Quote + Time (Mars24)"]
        OPS["Maker-Checker + DLQ + Recon + KeyRing + Audit"]
        OBS_API["Analytics SQL + LogRingBuffer (2,000) + /audit"]
        WORKER["SettlementDispatchScheduler (SKIP LOCKED)"]
        SEED["DevDemoDataSeeder (dev/demo only)"]
    end

    subgraph Earth["Earth Correspondent (bom-earth-correspondent · :8081)"]
        EWIRE["EarthWireController (Ed25519 + Dedupe)"]
        ELED["EarthLedgerService (Gross Clearing + Vostro)"]
        ERECON["EarthReconController (/internal/recon/snapshot)"]
        EFAULT["EarthFaultController (dev/demo/test/load only)"]
    end

    MPG[("Mars PG16<br/>(bom_app non-owner)")]
    EPG[("Earth PG16<br/>(earth_app non-owner)")]
    REDIS[("Redis 7<br/>Rate Limits")]

    CLIENT -->|"/api/v1/** & /swagger-ui.html"| SEC
    SEC --> CORE & OPS & OBS_API
    CORE & OPS & OBS_API & WORKER --> MPG
    SEC --> REDIS
    WORKER -->|"Ed25519 WireEnvelope<br/>POST /internal/wire/receive"| EWIRE
    EWIRE --> ELED --> EPG
    EWIRE -.->|"POST /internal/wire/ack"| WORKER
    OPS -.->|"POST /admin/reconciliation/run"| ERECON
    OPS -.->|"dev/demo fault proxy"| EFAULT

    subgraph ObsStack["Observability Stack (backend/infra/)"]
        OTEL["OTel Collector (:4317/:4318)"]
        PROM["Prometheus (:9090 · 20 Alerts)"]
        TEMPO["Tempo (:3200)"]
        LOKI["Loki 3.3.2 (:3100) + Promtail (:9080)"]
        GRAF["Grafana (:3000 · 5 Dashboards / 91 Panels)"]
    end

    Mars & Earth -->|"OTLP"| OTEL --> TEMPO
    Mars & Earth -->|"/actuator/prometheus"| PROM
    Mars & Earth -->|"Single-line JSON stdout"| LOKI
    PROM & TEMPO & LOKI --> GRAF
```

---

## 2. Backend Implementation (`backend/`)

### 2.1 Maven Modules & Package Boundaries

| Module | Packages | Responsibility |
|---|---|---|
| `bom-wire-contract` | `crypto`, `envelope` | Pure Java 21 + Jackson canonical JSON `WireEnvelope` v1 codec, SHA-256 payload hashing, Ed25519 key codec/signer, `WireEnvelopeVerifier` (shared integrity & signature checks), and `KeyRing` with `>= 21`-day `VERIFY_ONLY` overlap enforcement |
| `bom-mars-core` | `analytics`, `audit`, `auth`, `bootstrap`, `compliance`, `config`, `ledger`, `observability`, `outbox`, `recon`, `settlement`, `shared`, `status`, `time`, `transfer` | Core banking modular monolith, REST API, Swagger UI (`OpenApiConfig`), Flyway `V1`–`V2` (29 tables), ArchUnit-enforced module boundaries |
| `bom-earth-correspondent` | `fault`, `ledger`, `logging`, `recon`, `wire` | Companion Earth bank simulator, Swagger UI (`EarthOpenApiConfig`), Flyway `V1`–`V3` (6 tables incl. `earth_signing_keys` + `V3__earth_clearing_contra.sql`), Ed25519 inbound verification, gross clearing ledger, profile-gated fault injector |

Key cross-cutting refactoring building blocks:
- **`shared`:** `HashUtils.sha256Hex(...)`, `PaginationSupport` (cursor decoding & `limit + 1` slicing), `EarthRestClientFactory` (explicit connect/read timeouts).
- **`ledger.idempotency`:** `IdempotentTxRunner` executing `REQUIRES_NEW` claim → single-ACID-transaction mutation + `completeInCurrentTx` → rollback release.
- **`transfer.internal`:** `TransferService` (command orchestration: M2M, M2E, E2M, cancel, reverse) cleanly separated from `TransferReadService` (queries, BOLA guards, causal journey timelines, capability tracking).
- **Standalone REST controllers:** `ApprovalController`, `ReconAdminController`, `NotificationController`, and `OutboxAdminController` live independently of their backing `@Service` classes.

### 2.2 Double-Entry Ledger, Auth & Concurrency (`ledger`, `transfer`, `auth`)
- **Explicit balance sheet:** Assets (`RESERVE`, `EARTH_NOSTRO_USD`), liabilities (customer `CHECKING`/`SAVINGS`), contra/issuance (`ISSUANCE`), separate gross clearing (`EARTH_CLEARING_OUT`, `EARTH_CLEARING_IN` — never netted), `SUSPENSE`, and `FEE_INCOME`.
- **Database-level invariants:** Flyway migrations install immutable `ledger_entries` and `audit_log` triggers, `DEFERRABLE` balance checks per `journal_id`, and restricted non-owner `bom_app` permissions.
- **Deadlock-free locking:** Sorted `SELECT ... FOR UPDATE` across all touched accounts prevents deadlocks under 50-thread opposing-direction load.
- **Idempotency & Quotes:** User-scoped `Idempotency-Key` prevents double-debits and detects payload conflicts (`409`). Quotes lock FX, fee, cut-off rollover, and expiration (`422 QUOTE_EXPIRED`).
- **Auth & RBAC:** Argon2id hashing, RS256 JWT + rotating refresh tokens (with token-reuse family revocation), uniform `202` anti-enumeration on registration for **both** duplicate email and duplicate `phone_e164`, account lockout after 5 failures (`423`), Redis-backed fail-closed rate limiting (`429` / `503`).
- **Sanctions screening:** Runs at `CREATION` (rejects non-`CLEAR` with `422 LIMIT_EXCEEDED`) and `T0_PRE_DRAIN_RESCREEN` before wire dispatch after conjunction moratoriums.
- **Security hardening:** `GET /api/v1/transfers/{id}` and `/journey` enforce owner (`initiated_by`) or `OPS`/`ADMIN`/`AUDITOR` role (fixing BOLA), and `/journey` reads real `settlement_leg_events` history + live queue position.

### 2.3 Interplanetary Wire, Ed25519 PKI & Settlement Worker
- **Signed envelopes:** `WireEnvelope` carries `messageSeq`, `earthRef`, `direction`, `payloadSha256`, `keyId`, and Ed25519 signature.
- **KeyRing rotation (`GET /api/v1/admin/keyring`, `POST /api/v1/admin/keyring/rotate`):** `ADMIN`-only rotation demotes previous `ACTIVE` Mars keys to `VERIFY_ONLY` with `>= 21`-day overlap (plus 7d safety margin = 28d total) so queued messages signed before a 14-sol blackout still verify on drain.
- **Earth wire receiver (`EarthWireController.receive()`):** Rejects malformed JSON with `400 MALFORMED_ENVELOPE`, validates `MARS_TO_EARTH_PAYMENT` direction, delegates `earthRef`, `payloadSha256`, and Ed25519 signature verification (against `earth_signing_keys`, failing closed by default via `earth.require-known-key: true`) to `WireEnvelopeVerifier`, deduplicates `(origin_planet, message_seq)` and `earth_ref`, posts balanced gross clearing journals via `EarthLedgerService`, and honors fault-injector knobs (`extraLatencyMs`, `dropAckPct`, `failNextN`, `forceMoratorium`, `poisonPillRefs`).
- **Mars ACK receiver (`MarsWireAckController.receiveAck()`):** Uses the same `WireEnvelopeVerifier` to validate `earthRef`, `payloadSha256`, and Ed25519 signatures against Earth keys in `signing_keys`, failing closed by default (`mars.wire.require-known-key: true`).
- **Explicit HTTP timeouts:** `SettlementDispatchScheduler`, `EarthReconSyncController`, and `EarthFaultProxyController` share `EarthRestClientFactory` with explicit connect/read timeouts via `SimpleClientHttpRequestFactory`.

### 2.4 Governance, DLQ, Reconciliation & Mars24 Timekeeping
- **Four-eyes maker-checker (`ApprovalController` + `MakerCheckerService`):** `GET /api/v1/admin/approvals`, `POST /api/v1/admin/approvals/{id}/decide` (alias `/decision`). Enforces `checker_id != maker_id`, logs real `msdValueDate`, and executes registered `DLQ_RETRY` handlers on approval.
- **DLQ ops (`EarthQueueAdminController`):** `GET /api/v1/admin/dlq`, `POST /api/v1/admin/earth-queue/{id}/retry` (alias `/dlq/{id}/replay`, atomic via `IdempotentTxRunner`), `POST /api/v1/admin/earth-queue/{id}/abandon` (alias `/dlq/{id}/abandon`).
- **Gross bilateral reconciliation (`ReconAdminController` + `EarthReconSyncController` + `ReconciliationService`):** `POST /api/v1/admin/reconciliation/run` fetches `/internal/recon/snapshot` from Earth (returning `503` cleanly if unreachable) and compares `EARTH_CLEARING_OUT` and `EARTH_CLEARING_IN` separately.
- **Outbox & notifications (`OutboxAdminController` + `NotificationController`):** `GET /api/v1/admin/outbox` exposes unpublished/published events with trace IDs and attempt counts; `/api/v1/notifications` lists and marks caller notifications read.
- **Mars24 timekeeping (`time`):** Allison & McEwen (2000) `MSD`/`MTC`/`LMST` math (Gale, Hellas, Olympus), half-open `18:00:00 MTC` cut-off rule, and JPL conjunction calendar (`conjunction_calendar`).

### 2.5 Analytics, Structured Logging & Swagger UI
- **Analytics APIs (`/api/v1/analytics/**`, staff-only):** `/overview`, `/volume`, `/latency` (`percentile_cont` p50/p95/p99), `/colonies` (non-multiplying `LATERAL` aggregates), and `/statuses`.
- **Structured JSON logging & Ring Buffer:** `logback-spring.xml` emits single-line JSON on stdout with `timestamp`, `level`, `logger`, `service`, `thread`, `message`, `traceId`, `spanId`, `transferId`, `userId`, `colonyCode`, and optional `exception`. `RingBufferLogAppender` feeds a bounded **2,000-entry** ring buffer served at `GET /api/v1/logs`; immutable audit rows live at `GET /api/v1/audit`.
- **Interactive Swagger UI:**
  - **Mars Core:** `http://127.0.0.1:8080/swagger-ui.html` (`OpenApiConfig.java`, global `bearerAuth` scheme, **50 live paths**)
  - **Earth Correspondent:** `http://127.0.0.1:8081/swagger-ui.html` (`EarthOpenApiConfig.java`, **3 live paths**)
  - Raw specs at `/v3/api-docs` (disable in production with `SPRINGDOC_ENABLED=false`).
- **Dev/Demo Seeding (`DevDemoDataSeeder`):** Active only under `@Profile({"dev","demo"})` + `bom.demo.seed-enabled: true`:
  - `aria.vance@gale.mars` / `MarsDemoPass!2026` (`CUSTOMER`)
  - `kael.thorne@hellas.mars` / `MarsDemoPass!2026` (`CUSTOMER`)
  - `ops@bankofmars.local` / `MarsOpsPass!2026` (`OPS`)
  - `admin@bankofmars.local` / `MarsAdminPass!2026` (`ADMIN`/`OPS`/`AUDITOR`)

---

## 3. Observability Stack (`backend/infra/`)

### 3.1 Centralized Logging (Loki + Promtail)
- **`loki/loki-config.yaml`:** Loki **3.3.2**, single-binary TSDB schema v13, filesystem storage, `allow_structured_metadata: true`, **7-day (168h)** retention, compactor enabled.
- **`promtail/promtail-config.yaml`:** Scrapes `bom-*` Docker containers, unwraps Docker JSON envelopes, promotes low-cardinality labels (`level`, `service`, `colonyCode`, `env`, `container`), stores high-cardinality fields as Loki 3.x structured metadata, and drops healthcheck noise.

### 3.2 Datasource Correlation & 5 Grafana Dashboards (**91 Panels Total**)
- **Prometheus (`prometheus`)** ↔ **Tempo (`tempo`)** ↔ **Loki (`loki`)** linked via exemplars, `tracesToLogsV2`, and `derivedFields`.
- `bank-of-mars-executive.json` (`19` panels), `bank-of-mars-settlement.json` (`20` panels), `bank-of-mars-system.json` (`20` panels), `bank-of-mars-logs-audit.json` (`17` panels), and `bank-of-mars-load.json` (`15` panels).
- **20 Prometheus alert rules** in `backend/infra/prometheus/alerts.yml`.

---

## 4. Security, Stress & Verification Summary

See **[docs/TEST_STRATEGY.md](TEST_STRATEGY.md)** for full matrices.
- **294/294 backend tests passing** (`71` wire + `195` core unit/jqwik/ArchUnit + `22` Testcontainers ITs across Mars PG16, Earth PG16, and Redis 7 + `6` Earth correspondent tests).
- **7 real backend bugs caught & fixed** (incl. duplicate `phone_e164` anti-enumeration `500`, Ed25519 verification & Earth clearing postings, creation-time sanctions screening, BOLA on `GET /transfers/{id}` & `/journey`, hardcoded `msdValueDate`, HTTP client timeouts, and `AnalyticsService.colonies()` Cartesian fanout).
- **Measured benchmarks (`java-bench-measured.json`):** PG16 double-entry burst **118.14 TPS** (p95 `174.25 ms`, `0` errors, `0` imbalance) · Ed25519 sign/canonical/verify **1,716.63 ops/s** (p95 `9.69 ms`, `0` errors).

### Reproduce Commands
```powershell
# Backend full suite (unit + jqwik + ArchUnit + Mars PG16 / Earth PG16 / Redis 7 ITs + chaos)
mvn -f backend/pom.xml verify -Pit -B "-Dit.test=!StressBenchmarkHarnessIT" "-Dfailsafe.failIfNoSpecifiedTests=false"

# Local stress benchmark JSON (no k6 CLI needed)
.\backend\bom-load-harness\run-stress-bench.ps1 -Mode java-pg16

# Static OpenAPI Spectral lint
npx.cmd --yes @stoplight/spectral-cli lint docs/api/openapi.yaml --ruleset .spectral.yaml

# Docker Compose validation
docker compose -f backend/infra/docker-compose.yml config --quiet
docker compose -f backend/infra/docker-compose.yml -f backend/infra/docker-compose.load.yml config --quiet
docker compose -f backend/infra/docker-compose.yml -f backend/infra/docker-compose.chaos.yml --profile chaos config --quiet
```

---

## 5. Known Limitations & Recommended Future Work

1. **In-memory log ring buffer vs. Loki:** `GET /api/v1/logs` holds the latest **2,000** entries inside `bom-mars-core`; durable 7-day search across both services lives in **Loki + Grafana** when running Docker Compose.
2. **Pre-provisioning trusted peer public keys:** Both `earth.require-known-key` and `mars.wire.require-known-key` now **default to `true` (fail-closed)**; production deployments must pre-provision trusted peer public keys (`EARTH_TRUSTED_MARS_KEY_ID` / `EARTH_TRUSTED_MARS_PUBLIC_KEY_B64` and `signing_keys`).
3. **Hardware-backed signing:** Current Ed25519 key rotation generates keys in-app; production deployment should delegate private-key storage and signing to KMS/HSM.
4. **Phase-2 scope (deferred per [ADR-012](adr/ADR-012-offline-outpost-phase2.md)):** Cards, PAN vaulting, offline NFC/hardware-token EMV purses, `pain.001` batch payroll, merchant acquiring, external webhooks, ISO 20022 adapters, full KYC/OTP vendors, and `/sandbox/*` time-warp APIs.
