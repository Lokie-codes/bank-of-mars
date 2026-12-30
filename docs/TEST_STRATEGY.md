# Bank of Mars — Test Strategy & Measured Verification Report

This document maps architectural invariants directly to the **implemented and executed** backend test suites across Maven unit/property/ArchUnit tests, Testcontainers PostgreSQL 16 + Earth PostgreSQL 16 + Redis 7 integration/chaos suites, and the stress benchmark harness.

---

## 1. Latest Verified Summary

| Layer | Command | Result | Duration |
|---|---|---|---|
| **Backend full verify (`-Pit`)** | `mvn -f backend/pom.xml verify -Pit -B "-Dit.test=!StressBenchmarkHarnessIT" "-Dfailsafe.failIfNoSpecifiedTests=false"` | **294 passed, 0 failed, 0 errors, 0 skipped** (`StressBenchmarkHarnessIT` excluded to avoid noisy shared-runner benchmarks) | `~59 s` |
| — `bom-wire-contract` | (included above) | **71 / 71 passed** | — |
| — `bom-mars-core` unit / `jqwik` / ArchUnit | (included above) | **195 / 195 passed** | — |
| — `bom-mars-core` Testcontainers `*IT.java` | (included above) | **22 / 22 passed** (excl. `StressBenchmarkHarnessIT`) | — |
| — `bom-earth-correspondent` | (included above) | **6 / 6 passed** | — |
| **Backend unit suite (surefire)** | `mvn -f backend/pom.xml test -B` | **272 passed, 0 failed, 0 errors, 0 skipped** | — |
| **Live Swagger UI / OpenAPI 3** | HTTP checks on Mars (`:8080` direct JVM; `:18080` is Compose default) and Earth (`:8081`) | Mars: **50 live paths** · Earth: **3 live paths** (`HTTP 200`; runtime `OAS 3.1` via `springdoc 2.8.6`) | — |
| **Static OpenAPI lint (Spectral)** | `npx.cmd --yes @stoplight/spectral-cli lint docs/api/openapi.yaml --ruleset .spectral.yaml` | **0 errors** (exit `0`, OpenAPI `3.0.3` spec `2.2.0`) | — |
| **Observability config validation** | `docker compose config`, `promtool`, `tempo -config.verify`, dashboard JSON validator | **All PASS** (5 dashboards: 69 viz panels + 22 layout rows; 20 alert rules) | — |

---

## 2. Backend Foundations & Determinism

- **Virtual `Clock` injection:** Domain logic consumes `java.time.Clock` (no direct `Instant.now()` / `LocalDate.now()` in domain packages), enforced by ArchUnit.
- **Real PostgreSQL 16 & Redis 7 (Testcontainers):** All `*IT.java` tests boot Flyway migrations (`V1`–`V2` on Mars, `V1`–`V3` on Earth) and execute queries as restricted non-owner roles (`bom_app` / `earth_app`) — verifying `citext`, `FOR UPDATE SKIP LOCKED`, `DEFERRABLE` balance triggers, and `REVOKE`/immutability triggers.
- **Expanded ArchUnit boundaries (`ArchitectureRulesTest` + `LedgerBoundarySourceTest`):** Covers all packages including `analytics` and `observability`.

---

## 3. Unit, Property-Based (`jqwik`) & Security Tests

### `bom-wire-contract` (**71 / 71 passed**)
- Ed25519 key codec, signing, verification, canonical JSON determinism, `KeyRing` overlap (`>= 21` days).
- **`WireEnvelopeVerifierTest`:** shared integrity (`earthRef`, `payloadSha256`) and Ed25519 signature checks (`ACTIVE`, `VERIFY_ONLY` overlap, fail-closed `UNKNOWN_KEY_ID`, expired/retired `KEY_NOT_VALID_FOR_TIME`, `MISSING_SIGNATURE`, `INVALID_SIGNATURE`).
- **`WireSecurityPropertiesTest`:** `jqwik` property tests covering envelope round-trip, tamper detection, canonical JSON invariance, injected PII/trailing token rejection, unknown/retired/expired key rejection, flipped signature byte, SQLi/XSS/oversized metadata.

### `bom-mars-core` (**195 / 195 passed**)
- **Domain, time & ledger:** Mars24/MSD/MTC/LMST math, half-open `18:00:00 MTC` cut-off rollover, double-entry ledger balancing, currency/money conservation, transfer state machine, quotes, `LedgerUnitComponentsTest`.
- **Auth, security & audit:** `AuthUnitComponentsTest` (Argon2id hashing, JWT issuing/parsing, refresh rotation helpers, ownership checks, rate limiter).
- **Observability:** `LogRingBufferAndLayoutTest` (bounded 2,000-entry ring buffer eviction, filtering by level/logger/service/traceId/transferId/search, single-line JSON layout output).
- **Extended `jqwik` properties (`ExtendedPropertiesTest`):** zero-sum ledger invariants, rounding/conservation, cursor codec round-trips.
- **ArchUnit (`ArchitectureRulesTest` + `LedgerBoundarySourceTest`):** enforces module boundaries across `analytics`, `observability`, `ledger`, `transfer`, `settlement`, `auth`, `audit`, `recon`, `time`, `outbox`, `status`, `compliance`, and `shared`.

### `bom-earth-correspondent` (**6 / 6 passed**)
- **`EarthWireChaosTest`:** malformed/blank/injected JSON → `400`, poison-pill isolation, concurrent atomic `failNextN`, forced moratorium `503` + clamp.

---

## 4. Testcontainers Integration, User-Journey, Chaos & Destructive Suites (**22 / 22 passed** + `StressBenchmarkHarnessIT`)

| Test Class | Tests | What It Verifies |
|---|---:|---|
| `FullStackApiJourneyIT` | 2 | `@SpringBootTest` + `MockMvc` + Mars PG16 (`bom_app`) + Redis 7: public endpoints, `401` (`$.error.code`), forged JWT, duplicate email **and** duplicate phone anti-enumeration `202`, full Customer journey (register → login → `/me` → accounts → funding → `M2M` → idempotency replay & conflict → search/journey/ledger → `M2E` quote lock → submit → cancel → double-cancel), BOLA cross-user denial, RBAC `403`, quote hijack, sanctions hit `422`, self-transfer/zero/insufficient funds, malformed JSON, SQLi search, Ops/Admin journey (DLQ replay approval, four-eyes `403`, approve, abandon, KeyRing rotate `>= 21d`, outbox, live recon `503` when Earth down, analytics, logs, audit), refresh rotation & token-reuse family revocation |
| `DualPlanetReconciliationIT` | 1 | Spans **both** independent PG16 Testcontainers (`bank_of_mars` as `bom_app` + `earth_correspondent` as `earth_app`): Ed25519 sign/verify, tampered-amount rejection, pre-Earth `BREAK_DETECTED` vs matched gross `IN_FLIGHT_ONLY`, Earth `mars_wire_inbox` replay rejection, ACK closing `EARTH_CLEARING_OUT` to `RESERVE_BACKING_MRS`, duplicate ACK idempotency, global zero-sum ledger invariant, break resolution & double-resolve rejection |
| `RedisRateLimiterIT` | 4 | Real Redis 7 Testcontainer: fixed-window remaining countdown, `429 RATE_LIMITED` + `Retry-After` + metric increment, bucket/subject isolation, window rollover reset, 30-thread concurrent burst (`10` allowed / `20` rejected), fail-closed `503 DEPENDENCY_UNAVAILABLE` when Redis is unreachable |
| `PostgresTestContainerIT` | 1 | Flyway migrations + `bom_app` immutability triggers (`ledger_entries`, `audit_log`) |
| `AnalyticsServiceIT` | 1 | `overview`, `volume`, `latency`, `statuses`, `colonies` + regression assertion guarding against Cartesian join fanout in `colonies()` |
| `AuthFlowIT` | 2 | Anti-enumeration `POST /auth/register`, `MARS` `colonyCode` validation, login, account lockout after 5 failures + expiry, refresh rotation, token-reuse family revocation, logout |
| `ConcurrencyAndIdempotencyIT` | 2 | 50-thread opposite-direction zero-deadlock balanced ledger; 10-thread concurrent idempotency claim isolation |
| `DoubleSpendAndConflictIT` | 5 | 30-thread double-spend drain race (exactly 9 succeed, 21 `INSUFFICIENT_FUNDS`, residual balance `550`, imbalance `0`); idempotency conflict & stale lease recovery; quote ownership/single-use/expiry; maker-checker four-eyes & immutable `audit_log`; AES-256-GCM `transfer_notes` + GDPR erasure |
| `InterplanetaryWireAndChaosIT` | 4 | Poison-pill `DEAD_LETTER` isolation vs healthy queue drain; expired lease reaper; `T+0` pre-drain sanctions hit + `aml_alerts`; verified ACK closing gross clearing + duplicate ACK idempotency + recon `BREAK_DETECTED`/`CLEAN`/`IN_FLIGHT_ONLY`; conjunction moratorium gate |
| `StressBenchmarkHarnessIT` | 1 | Excluded from default/CI verification runs to avoid noisy shared-runner benchmarks; run locally to execute concurrent PG16 double-entry + Ed25519 sign/verify stress benchmarks and write uncommitted `backend/bom-load-harness/results/java-bench-measured.json` |

---

## 5. Measured Stress Benchmark (Local Run — `results/java-bench-measured.json`)

> `backend/bom-load-harness/results/java-bench-measured.json` is **generated locally and not committed** to git. `StressBenchmarkHarnessIT` is excluded from default and CI verification runs to avoid noisy shared-runner benchmark variance. The table below records results from a local execution.

| Workload | Ops | Concurrency | Errors | Throughput | p50 | p95 | p99 | Invariants |
|---|---:|---:|---:|---:|---:|---:|---:|---|
| **PG16 Double-Entry Burst** | 200 | 16 virtual threads | **0** | **118.14 TPS** | `136.79 ms` | `174.25 ms` | `197.91 ms` | `netLedgerImbalanceMinor = 0`, `negativeNonOverdraftAccounts = 0` |
| **Ed25519 Sign + Canonical JSON + Verify** | 500 | 8 virtual threads | **0** | **1,716.63 ops/s** | `3.24 ms` | `9.69 ms` | `34.49 ms` | All verified |

Additional load-harness assets under `backend/bom-load-harness/`:
- `run-stress-bench.ps1` (PowerShell) and `run-stress-bench.sh` (Bash) — support `java-pg16` mode (no `k6` CLI needed) and `http` mode (concurrent HTTP runner).
- `k6/lib/common.js` and `k6/ops-and-analytics.js` — Dockerized `k6` scripts exercising `/status`, `/time/now`, `/earth-link/status`, `/analytics/overview`, `/logs`, and `/audit`.

---

## 6. Bugs Found & Fixed During Verification

1. **`AuthService.register()` duplicate `phone_e164` anti-enumeration leak:** Registering a fresh email with an already-registered phone threw an unhandled `DuplicateKeyException` (`HTTP 500`). Fixed via `UserRepository.existsByPhone()` pre-check plus `DuplicateKeyException` race catch returning uniform `202 Accepted`.
2. **`EarthWireController.receive()`:** malformed JSON returned `500` instead of `400`, missing Ed25519 signature/`keyId` verification, missing `EarthLedgerService` clearing postings (`V3__earth_clearing_contra.sql` added), ignored `extraLatencyMs`/`dropAckPct`.
3. **`TransferService.createMarsToEarth()` / `createEarthToMars()`:** ignored non-`CLEAR` sanctions screening result at `CREATION` (now returns `422 LIMIT_EXCEEDED`).
4. **`TransferController.getTransfer()` / `getJourney()`:** BOLA vulnerability (missing owner/staff check) + synthetic single-event journey (now enforces owner or `OPS`/`ADMIN`/`AUDITOR` and returns real `settlement_leg_events` timeline).
5. **`ApprovalController.decideApproval()`:** previously hardcoded `msdValueDate = 0L` (now computes real MSD via `TimeAndLinkService`).
6. **`SettlementDispatchScheduler` / `EarthReconSyncController` / `EarthFaultProxyController`:** missing HTTP connect/read timeouts (now explicit via `SimpleClientHttpRequestFactory`).
7. **`AnalyticsService.colonies()`:** outer `SUM()` around `LATERAL` aggregates caused Cartesian fanout multiplication (fixed + PG16 regression test in `AnalyticsServiceIT`).

---

## 7. Remaining Coverage Gaps

- Running the full Dockerized `k6` conjunction-drain spike (100,000 queued rows + 0.5% poison pills) once CI runners allocate the load-compose profile.
- Delegating Ed25519 private-key storage and signing to KMS/HSM for production deployments (both `EarthWireController` and `MarsWireAckController` already verify Ed25519 signatures via `WireEnvelopeVerifier` and fail closed by default).
