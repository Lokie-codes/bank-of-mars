# Bank of Mars

[![Live Demo](https://img.shields.io/badge/demo-live%20on%20Vercel-E07148?style=flat-square)](https://bank-of-mars-demo.vercel.app)
[![Design](https://img.shields.io/badge/design-Google%20Stitch-56423C?style=flat-square)](https://stitch.google.com/projects/5500838534077821192)
[![Backend CI](https://github.com/Lokie-codes/bank-of-mars/actions/workflows/backend-ci.yml/badge.svg)](https://github.com/Lokie-codes/bank-of-mars/actions/workflows/backend-ci.yml)
[![Frontend CI](https://github.com/Lokie-codes/bank-of-mars/actions/workflows/frontend-ci.yml/badge.svg)](https://github.com/Lokie-codes/bank-of-mars/actions/workflows/frontend-ci.yml)
[![OpenAPI](https://img.shields.io/badge/OpenAPI-3.0.3%20(v2.2.0)-6FB39A?style=flat-square)](docs/api/openapi.yaml)
[![Java 21](https://img.shields.io/badge/Java-21%20%7C%20Spring%20Boot%203.4.5-3E665A?style=flat-square)](backend/)
[![React 19](https://img.shields.io/badge/React-19%20%7C%20TypeScript%20%7C%20Vite-9D3E1A?style=flat-square)](frontend/)
[![License: MIT](https://img.shields.io/badge/License-MIT-56423C?style=flat-square)](LICENSE)

**Live Interactive Demo:** **[https://bank-of-mars-demo.vercel.app](https://bank-of-mars-demo.vercel.app)** *(runs in `VITE_DEMO_MODE=true` with an in-browser simulated Mars Core API — sign in with `aria.vance@gale.mars` / any password; run Docker Compose locally for the live Java/PostgreSQL backend).*

**Design (Google Stitch):** **[https://stitch.google.com/projects/5500838534077821192](https://stitch.google.com/projects/5500838534077821192)**

**Bank of Mars** is a full-stack, two-planet core banking platform built around one real physical constraint: Earth and Mars sit **3 to 22 minutes apart at the speed of light** (`54.6–401M km`), and every ~26 months (**779.94 days**) solar conjunction forces a ~**14-sol** uplink communications moratorium.

It pairs a **Java 21 / Spring Boot 3.4.5** modular banking backend (`backend/`) with a **React 19 + TypeScript + Vite** customer portal (`frontend/`) designed in the **Obsidian Vault (Dark)** and **Regolith Parchment (Light)** visual system.

## Core Invariants

- **Zero lost money:** Immutable double-entry ledger with explicit balance-sheet accounts (`RESERVE`, `ISSUANCE`, `EARTH_NOSTRO_USD`, separate gross `EARTH_CLEARING_OUT`/`IN`, `SUSPENSE`, `FEE_INCOME`) enforced by PostgreSQL 16 triggers and non-owner `bom_app` privileges.
- **Exact integer money math:** API payloads use `int64` minor units (`*Minor`) and fixed-scale decimal FX strings; the frontend computes exclusively with `bigint` (zero floating-point math).
- **No distributed-transaction fiction:** Two independent PostgreSQL 16 ACID databases (`bom-mars-core` + `bom-earth-correspondent`) joined by Ed25519-signed, sequenced, store-and-forward async settlement (`202 Accepted`) and bilateral gross reconciliation.
- **Mars never stops:** Local Mars-to-Mars transfers settle atomically throughout a 14-sol conjunction blackout while cross-planet transfers queue safely with honest ETAs, priority draining, and `>= 21`-day dual-key Ed25519 rotation overlap.
- **Safe auth & retries:** RS256 JWT + rotating refresh tokens with single-flight frontend refresh (preventing `TOKEN_REUSE_DETECTED` family revocation) and intent-scoped `Idempotency-Key` UUIDs across retries.

---

## Status & Verified Results

| Area | State | Verified Output |
|---|---|---|
| Backend (`bom-mars-core`, `bom-earth-correspondent`, `bom-wire-contract`) | **Implemented & verified** | `mvn test -B` → **281 passed, 0 failed, 0 skipped** (unit, `jqwik`, ArchUnit) · prior `mvn verify -Pit -B` baseline: **294 passed** (`StressBenchmarkHarnessIT` excluded from default/CI verification runs to avoid noisy shared-runner benchmarks) |
| Frontend Portal (`frontend/`) | **Implemented & verified** | `typecheck` `0` · `lint` `0` · `build` `0` (non-demo & demo) · **44/44 Vitest passed** (14 files) · **Live Chrome Playwright E2E passed** (0 console/HTTP/page errors) |
| OpenAPI Contract ([docs/api/openapi.yaml](docs/api/openapi.yaml)) | **v2.2.0** | **49 paths, 53 operations** · spec is **OpenAPI `3.0.3`** · Spectral lint exit `0` (`0` errors) · runtime Swagger UI renders **OAS `3.1`** via `springdoc 2.8.6` (Mars: `50` paths, Earth: `3` paths) |
| Observability (`backend/infra/`) | **Configured & live-captured** | **5 Grafana dashboards (69 visualization panels, 22 layout rows)**, **20 Prometheus alerts**, Loki 3.3.2 + Promtail + Tempo 2.6.1 (**`6/6` Prometheus targets `UP`**) |
| Live Demo Deployment | **Deployed (Vercel)** | [https://bank-of-mars-demo.vercel.app](https://bank-of-mars-demo.vercel.app) (`VITE_DEMO_MODE=true` static SPA; all deep links verified HTTP `200`) |
| Stress Benchmark (`backend/bom-load-harness/`) | **Measured** | PG16 burst: **118.14 TPS**, p95 **174.25 ms**, **0 errors** · Ed25519: **1,716.63 ops/s** *(from local run; `results/java-bench-measured.json` is not committed)* |

---

## Architecture at a Glance

```mermaid
flowchart LR
    WEB["React 19 Portal<br/>(frontend/ · :5173)"] -->|"/api/v1/** proxy<br/>(JWT + Idempotency-Key)"| MARS["bom-mars-core<br/>Spring Boot 3 · Java 21"]
    CLIENT["Swagger UI / API Clients<br/>(:18080/swagger-ui.html)"] -->|"/api/v1/**"| MARS
    MARS --> MPG[("Mars PostgreSQL 16<br/>Ledger + Outbox + Audit")]
    MARS --> REDIS[("Redis 7<br/>Rate Limits")]
    MARS -->|"Ed25519-signed WireEnvelope<br/>seq + OWLT 3-22 min"| EARTH["bom-earth-correspondent<br/>Spring Boot 3 · Fault Injector"]
    EARTH --> EPG[("Earth PostgreSQL 16<br/>Vostro + Gross Clearing")]
    EARTH -.->|"/internal/wire/ack<br/>/internal/recon/snapshot"| MARS
    MARS -->|"OTLP / Metrics / JSON Logs"| OBS["OTel + Prometheus + Tempo + Loki/Promtail"]
    EARTH -->|"OTLP / Metrics / JSON Logs"| OBS
    OBS --> GRAF["Grafana<br/>5 Dashboards · 69 Viz Panels (+22 Rows)"]
```

---

## Repository Layout

| Directory | Contents |
|---|---|
| [frontend/](frontend/README.md) | React 19 + TypeScript + Vite portal, OpenAPI-generated types, Obsidian Vault/Regolith Parchment tokens, Vitest + MSW + Playwright E2E |
| [backend/bom-mars-core/](backend/bom-mars-core/) | Core banking modular monolith (auth, ledger, transfers, quotes, settlement worker, recon, analytics, audit, Swagger UI) |
| [backend/bom-earth-correspondent/](backend/bom-earth-correspondent/) | Independent Earth clearing bank simulator, wire receiver, recon snapshot, and fault injector |
| [backend/bom-wire-contract/](backend/bom-wire-contract/) | Shared canonical JSON `WireEnvelope` v1 codec and Ed25519 key-ring library |
| [backend/bom-load-harness/](backend/bom-load-harness/) | `k6` scripts, PowerShell/Bash runners, and local Java PG16 stress benchmark harness (generates uncommitted `results/java-bench-measured.json`) |
| [backend/infra/](backend/infra/) | Docker Compose (`base`, `load`, `chaos`), Prometheus alerts, Loki/Promtail, Tempo, OTel Collector, 5 Grafana dashboards |
| [docs/](docs/) | Implementation guide, OpenAPI `2.2.0` spec, 12 ADRs, DB reference DDL, test strategy, product & ops docs |

---

## Quickstart

### 1. Start Core Backend (`demo` profile)

> Local dev/demo only — `docker-compose.yml` binds all host ports to loopback (`127.0.0.1`) and seeds demo accounts. `MARS_APP_HOST_PORT` defaults to `18080`.

**PowerShell (Windows):**
```powershell
$env:SPRING_PROFILES_ACTIVE = "demo"
$env:MARS_APP_HOST_PORT = "18080"
docker compose -f backend/infra/docker-compose.yml up -d --build mars-pg earth-pg redis earth-app mars-app
```

**Bash (macOS/Linux):**
```bash
SPRING_PROFILES_ACTIVE=demo MARS_APP_HOST_PORT=18080 \
  docker compose -f backend/infra/docker-compose.yml up -d --build mars-pg earth-pg redis earth-app mars-app
```

### 2. Start Frontend Portal

`.env.example` defaults to `VITE_API_TARGET=http://127.0.0.1:18080` (matching Docker Compose and Playwright). For a standalone browser-only demo without Docker, set `VITE_DEMO_MODE=true` in `.env.local`.

**PowerShell (Windows):**
```powershell
cd frontend
Copy-Item .env.example .env.local
npm install
npm run dev
```

**Bash (macOS/Linux):**
```bash
cd frontend
cp .env.example .env.local
npm install
npm run dev
```
Open **`http://127.0.0.1:5173/`**. Requests to `/api/**` proxy directly to `bom-mars-core`.

### 3. Full Stack + Observability (Optional)
```bash
docker compose -f backend/infra/docker-compose.yml up -d --build
```
Validate Compose overrides:
```bash
docker compose -f backend/infra/docker-compose.yml config --quiet
docker compose -f backend/infra/docker-compose.yml -f backend/infra/docker-compose.load.yml config --quiet
docker compose -f backend/infra/docker-compose.yml -f backend/infra/docker-compose.chaos.yml --profile chaos config --quiet
```

### Local Ports

| Service | Host Port | Purpose |
|---|---:|---|
| Frontend Portal (`frontend/`) | `5173` | React 19 dev server (preview: `4173`) |
| Mars Core API (`mars-app`) | `18080` *(default; override via `MARS_APP_HOST_PORT`)* | Core banking REST API (`/api/v1/**`, `/swagger-ui.html`, `/actuator/**`) |
| Earth Correspondent (`earth-app`) | `8081` | Wire receiver, recon snapshot, fault injector, `/swagger-ui.html` |
| Mars PostgreSQL 16 (`mars-pg`) | `15432` | Mars ledger, settlements, outbox, audit |
| Earth PostgreSQL 16 (`earth-pg`) | `15433` | Earth vostro, gross clearing, wire inbox/outbox |
| Redis (`redis`) | `6379` | Fail-closed auth/money rate limiting |
| Grafana (`grafana`) | `3000` | Dashboards (`admin` / `admin`) |
| Prometheus (`prometheus`) | `9090` | Metrics scrape & 20 alert rules |
| Loki / Promtail | `3100` / `9080` | Structured JSON logs (7d retention) |
| Tempo / OTel Collector | `3200` / `4317`, `4318` | Distributed tracing & telemetry fan-out |

> **Demo seeded logins (`demo` / `dev` profiles only):**
> - `aria.vance@gale.mars` / `MarsDemoPass!2026` (`CUSTOMER`, Gale)
> - `kael.thorne@hellas.mars` / `MarsDemoPass!2026` (`CUSTOMER`, Hellas)
> - `ops@bankofmars.local` / `MarsOpsPass!2026` (`OPS`)
> - `admin@bankofmars.local` / `MarsAdminPass!2026` (`ADMIN`, `OPS`, `AUDITOR`)

---

## Frontend Module Backing Status

- **Live `bom-mars-core` API:** Auth (`/login`, `/register`, single-flight refresh), Overview (consolidated net worth, accounts, recent settlements, Light-Delay Queue), Accounts & Funding (open account, tokenized funding sources, sequence-cursor ledger, formula-safe CSV export), Transfers & FX (`M2M` instant, `M2E` / `E2M` async, live quotes, cut-off/moratorium warnings, idempotent submit, Journey Drawer, pre-dispatch cancel), Notifications, Public `/status`, and `/track/:shareToken`.
- **Phase 2 Mock Adapters (`Simulated Preview`):** Colony Bonds (`/bonds`) and Cards & Credit Controls (`/cards`, deferred per [ADR-012](docs/adr/ADR-012-offline-outpost-phase2.md)) use typed local adapters (`bondsService.ts`, `cardsService.ts`) and do not touch live balances. Set `VITE_ENABLE_PHASE2_MOCKS=true` to show the simulated Helium-3 Vault card on Overview.

See [frontend/README.md](frontend/README.md) for frontend scripts and CORS setup.

---

## Testing & Verification

**PowerShell (Windows):**
```powershell
# Frontend: typecheck, lint, Vitest unit/MSW integration, build, and live Chrome Playwright E2E
cd frontend
npm run typecheck
npm run lint
npm run test
npm run build
npm run e2e   # expects backend running on VITE_API_TARGET (default http://127.0.0.1:18080)

# Backend: unit, jqwik property, ArchUnit, Testcontainers PG16 + Redis 7 ITs & chaos tests
mvn -f backend/pom.xml verify -Pit -B "-Dit.test=!StressBenchmarkHarnessIT" "-Dfailsafe.failIfNoSpecifiedTests=false"

# Backend: compile & unit tests only (no Docker needed)
mvn -f backend/pom.xml test -B

# Runnable local stress benchmark (generates uncommitted results/java-bench-measured.json)
.\backend\bom-load-harness\run-stress-bench.ps1 -Mode java-pg16

# Static OpenAPI contract lint (Spectral)
npx.cmd --yes @stoplight/spectral-cli lint docs/api/openapi.yaml --ruleset .spectral.yaml
```

**Bash (macOS/Linux):**
```bash
# Frontend: typecheck, lint, Vitest unit/MSW integration, build, and live Chrome Playwright E2E
cd frontend
npm run typecheck
npm run lint
npm run test
npm run build
npm run e2e   # expects backend running on VITE_API_TARGET (default http://127.0.0.1:18080)

# Backend: unit, jqwik property, ArchUnit, Testcontainers PG16 + Redis 7 ITs & chaos tests
mvn -f backend/pom.xml verify -Pit -B "-Dit.test=!StressBenchmarkHarnessIT" "-Dfailsafe.failIfNoSpecifiedTests=false"

# Backend: compile & unit tests only (no Docker needed)
mvn -f backend/pom.xml test -B

# Runnable local stress benchmark (generates uncommitted results/java-bench-measured.json)
./backend/bom-load-harness/run-stress-bench.sh --mode java-pg16

# Static OpenAPI contract lint (Spectral)
npx --yes @stoplight/spectral-cli lint docs/api/openapi.yaml --ruleset .spectral.yaml
```

---

## Screenshots & Live Metrics

All screenshots below were captured against the running local stack after a live mixed traffic burst (`311` HTTP requests across auth, accounts, quotes, reversible `M2M` transfers, analytics, and logs).

### Web Portal (`frontend/`)

| Obsidian Vault (Dark) | Regolith Parchment (Light) |
|---|---|
| ![Overview Dark](docs/screenshots/portal-overview-dark.png) | ![Overview Light](docs/screenshots/portal-overview-light.png) |

| Earth–Mars Transfers & FX | Accounts & Immutable Ledger |
|---|---|
| ![Transfers FX](docs/screenshots/portal-transfers-dark.png) | ![Accounts Ledger](docs/screenshots/portal-accounts-dark.png) |

| Colony Bonds (`Simulated Preview`) | Cards & Credit (`Simulated Preview`) |
|---|---|
| ![Colony Bonds](docs/screenshots/portal-bonds-dark.png) | ![Cards Credit](docs/screenshots/portal-cards-dark.png) |

| Public Network Status (`/status`) | Mobile Overview (`390×844`) |
|---|---|
| ![Public Status](docs/screenshots/portal-status-dark.png) | ![Mobile Overview](docs/screenshots/portal-overview-mobile.png) |

### Grafana Dashboards (`backend/infra/grafana/`)

| Platform & Infrastructure Health | Load & Settlement Telemetry |
|---|---|
| ![Grafana System](docs/screenshots/grafana-system.png) | ![Grafana Load](docs/screenshots/grafana-load.png) |

| Interplanetary Wire & Settlement Ops | Centralized Logs & Security / Audit (Loki) |
|---|---|
| ![Grafana Settlement](docs/screenshots/grafana-settlement.png) | ![Grafana Logs Audit](docs/screenshots/grafana-logs-audit.png) |

| Executive & Business Analytics |
|---|
| ![Grafana Executive](docs/screenshots/grafana-executive.png) |

### Prometheus & OpenAPI / Swagger UI

| Prometheus Targets (`6/6 UP`) | Prometheus Alert Rules |
|---|---|
| ![Prometheus Targets](docs/screenshots/prometheus-targets.png) | ![Prometheus Alerts](docs/screenshots/prometheus-alerts.png) |

| Mars Core Swagger UI (`v2.2.0` · runtime `OAS 3.1` via `springdoc 2.8.6`) |
|---|
| ![Swagger UI](docs/screenshots/swagger-ui.png) |

---

## Grafana Dashboards & Alerts

All 5 dashboards auto-provision under `backend/infra/grafana/dashboards/` (`69` visualization panels + `22` layout rows = `91` total JSON entries, linked via Prometheus exemplars, Tempo `tracesToLogsV2`, and Loki `derivedFields`):

| Dashboard | UID | Viz Panels | Rows | Focus |
|---|---|---:|---:|---|
| [bank-of-mars-executive.json](backend/infra/grafana/dashboards/bank-of-mars-executive.json) | `bom-executive-v1` | 15 | 4 | Volume, fee revenue, active accounts, colony activity, sanctions funnel, SLA |
| [bank-of-mars-settlement.json](backend/infra/grafana/dashboards/bank-of-mars-settlement.json) | `bom-settlement-v1` | 15 | 5 | Earth link state, queue/DLQ depth, OWLT, drain rate, leg p50/p95/p99, recon breaks |
| [bank-of-mars-system.json](backend/infra/grafana/dashboards/bank-of-mars-system.json) | `bom-system-v1` | 16 | 4 | Scrape health, HTTP RPS/latency, 4xx/5xx, JVM heap/GC/CPU, HikariCP, Redis |
| [bank-of-mars-logs-audit.json](backend/infra/grafana/dashboards/bank-of-mars-logs-audit.json) | `bom-logs-audit-v1` | 12 | 5 | Loki ERROR/WARN streams, auth/brute-force spikes, rate limits, maker-checker |
| [bank-of-mars-load.json](backend/infra/grafana/dashboards/bank-of-mars-load.json) | `bom-load-v1` | 11 | 4 | Load test KPIs, M2M latency vs SLOs, HikariCP saturation, priority drain |
| **Total** | **5 dashboards** | **69** | **22** | — |

20 alert rules live in [backend/infra/prometheus/alerts.yml](backend/infra/prometheus/alerts.yml) across `bank_of_mars_financial_integrity`, `bank_of_mars_settlement_ops`, `bank_of_mars_api_and_infra`, and `bank_of_mars_security_and_logs`.

---

## Security Posture, Local-Dev Scope & Non-Goals

- **Local dev/demo only:** `backend/infra/docker-compose.yml` is strictly for local development and demos — all host ports bind to loopback (`127.0.0.1`), and seeded credentials belong solely to the `demo`/`dev` profiles.
- **Production profile (`application-prod.yml`):** Fails fast if required DB credentials or secrets are unset (no dev fallbacks), disables Swagger/OpenAPI UI by default (`SPRINGDOC_ENABLED=false`), isolates Actuator/Prometheus onto internal management ports (`9091` Mars, `9092` Earth; `bom.security.expose-prometheus-publicly=false`), and enforces fail-closed rate limiting and known Ed25519 keys. See [backend/README.md](backend/README.md).
- **Refresh-token transport (`BOM_REFRESH_COOKIE_ENABLED`):** Opt-in flag (`false` default for dev/cross-origin `sessionStorage` + JSON body flow; `true` in `application-prod.yml`). When enabled, `bom-mars-core` sets an `HttpOnly; Secure; SameSite=Strict; Path=/api/v1/auth` `bom_refresh` cookie and clears it on logout.
- **Component versioning:** Independently versioned by artifact — `backend/` Maven modules `0.1.0-SNAPSHOT`, `frontend/` portal `1.0.0`, and `docs/api/openapi.yaml` `2.2.0`.
- **Non-goals:** No live banking-rail connectivity, no KMS/HSM key custody baked into the repo, and no production cloud IaC/Terraform. Cards, PAN vaulting, offline EMV/NFC terminals, batch payroll (`pain.001`), merchant acquiring, webhooks, KYC/OTP vendor integrations, and PDF exports remain deferred to Phase 2 per [ADR-012](docs/adr/ADR-012-offline-outpost-phase2.md).
- **Policies & governance:** [SECURITY.md](SECURITY.md) · [CONTRIBUTING.md](CONTRIBUTING.md) · [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md) · [CHANGELOG.md](CHANGELOG.md) · [backend/README.md](backend/README.md).

---

## Documentation Map

- **[backend/README.md](backend/README.md)** — Backend modules, `application-prod.yml`, management ports, and `bom_refresh` cookie flag.
- **[docs/IMPLEMENTATION_GUIDE.md](docs/IMPLEMENTATION_GUIDE.md)** — Backend modules, security, observability, Swagger UI, and tests.
- **[frontend/README.md](frontend/README.md)** — React portal scripts, env variables (`VITE_API_TARGET`, `VITE_DEMO_MODE`), API codegen, and CORS notes.
- **[docs/api/openapi.yaml](docs/api/openapi.yaml)** — Canonical OpenAPI `3.0.3` contract (`2.2.0`, 49 paths / 53 operations); runtime Swagger UI renders `OAS 3.1` via `springdoc 2.8.6`.
- **[docs/api/CONTRACT_FREEZE.md](docs/api/CONTRACT_FREEZE.md)** — Historical v1 baseline freeze (`2.0.0-design`, 31 operations / 28 paths).
- **[docs/TEST_STRATEGY.md](docs/TEST_STRATEGY.md)** — Backend/IT/chaos coverage and measured stress benchmarks.
- **[docs/PRODUCT_DESIGN.md](docs/PRODUCT_DESIGN.md)** — Vision, P1–P8 principles, `MRS` currency, Mars24 timekeeping.
- **[docs/OPERATIONS_AND_ECONOMICS.md](docs/OPERATIONS_AND_ECONOMICS.md)** — Conjunction queue math, window-based SLOs, DR/PITR, runbooks, unit economics.
- **[docs/adr/README.md](docs/adr/README.md)** — 12 Architecture Decision Records (`ADR-001` through `ADR-012`).
- **[docs/AUDIT_REPORT.md](docs/AUDIT_REPORT.md)** — Pre-implementation 26-perspective audit scorecard.
- **[PRODUCT.md](PRODUCT.md)** — Full-stack product purpose, domain rules, and scope commitments.
- **[CONTRIBUTING.md](CONTRIBUTING.md)** — Local setup, quality gates, and PR conventions.
- **[SECURITY.md](SECURITY.md)**, **[CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md)**, **[CHANGELOG.md](CHANGELOG.md)** — Security reporting, community standards, and release notes.
- **[docs/db/schema.sql](docs/db/schema.sql)** & **[docs/db/earth_correspondent.sql](docs/db/earth_correspondent.sql)** — **Reference DDL snapshots only**; Flyway migrations under `backend/**/db/migration/` (`backend/bom-mars-core/src/main/resources/db/migration/` and `backend/bom-earth-correspondent/src/main/resources/db/migration/`) are authoritative.

---

## License

[MIT](LICENSE)
