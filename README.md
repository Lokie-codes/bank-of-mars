<div align="center">

# Bank of Mars

**Two-planet core banking built for 3–22 min light-speed latency and 14-sol solar conjunction blackouts.**

[![Backend CI](https://github.com/Lokie-codes/bank-of-mars/actions/workflows/backend-ci.yml/badge.svg)](https://github.com/Lokie-codes/bank-of-mars/actions/workflows/backend-ci.yml)
[![Frontend CI](https://github.com/Lokie-codes/bank-of-mars/actions/workflows/frontend-ci.yml/badge.svg)](https://github.com/Lokie-codes/bank-of-mars/actions/workflows/frontend-ci.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-56423C?style=flat-square)](LICENSE)

[**Live Demo**](https://bank-of-mars.vercel.app) · [**Design (Figma)**](https://www.figma.com/design/Oqa2jSaXvl4YkMEa6iwnJG) · [**OpenAPI Spec**](docs/api/openapi.yaml) · [**ADRs**](docs/adr/README.md) · [**Docs**](#documentation)

<br />

<img src="docs/screenshots/portal-overview-dark.png" alt="Bank of Mars Portal — Obsidian Vault Dark Mode" width="100%" />

<sub><em>Standalone demo runs in <code>VITE_DEMO_MODE=true</code> — sign in with <code>aria.vance@gale.mars</code> and any password. Run Docker Compose locally for the live Java/PostgreSQL backend.</em></sub>

</div>

<br />

Earth and Mars sit 54.6–401M km apart (3–22 minutes one-way light time), and every ~26 months solar conjunction cuts direct uplink for ~14 sols. Bank of Mars models that physical reality directly inside a **Java 21 / Spring Boot 3.4.5** modular backend and a **React 19 + TypeScript + Vite** portal — without pretending distributed transactions work across planets.

## Core Design

- **Immutable double-entry ledger** — explicit balance-sheet accounts (`RESERVE`, `ISSUANCE`, `EARTH_NOSTRO_USD`, separate gross `EARTH_CLEARING_OUT`/`IN`, `SUSPENSE`, `FEE_INCOME`) guarded by PostgreSQL 16 triggers and non-owner app roles.
- **Exact integer money math** — `int64` minor units and fixed-scale decimal FX strings over the wire; `bigint` with banker's rounding across the frontend. Zero floating-point arithmetic.
- **Store-and-forward settlement** — two independent PostgreSQL 16 ACID databases joined by sequenced, Ed25519-signed `WireEnvelope` messages (`202 Accepted`), bilateral gross reconciliation, and `>= 21`-day dual-key rotation overlap.
- **Mars stays online in silence** — local Mars-to-Mars transfers settle atomically through 14-sol conjunction blackouts while cross-planet transfers queue with honest ETAs, priority draining, idempotent retries (`Idempotency-Key`), and single-flight RS256 refresh rotation.

## Architecture

```mermaid
flowchart LR
    WEB["React 19 Portal<br/>frontend/ · :5173"] -->|"/api/v1/**<br/>JWT + Idempotency-Key"| MARS["bom-mars-core<br/>Spring Boot 3 · Java 21"]
    API["API Clients / Swagger UI<br/>:18080/swagger-ui.html"] -->|"/api/v1/**"| MARS
    MARS --> MPG[("Mars PostgreSQL 16<br/>Ledger + Outbox + Audit")]
    MARS --> REDIS[("Redis 7<br/>Rate Limits")]
    MARS -->|"Ed25519 WireEnvelope<br/>seq + OWLT 3–22 min"| EARTH["bom-earth-correspondent<br/>Spring Boot 3 · Fault Injector"]
    EARTH --> EPG[("Earth PostgreSQL 16<br/>Vostro + Gross Clearing")]
    EARTH -.->|"/internal/wire/ack<br/>/internal/recon/snapshot"| MARS
    MARS -->|"OTLP / Metrics / Logs"| OBS["OTel · Prometheus · Tempo · Loki"]
    EARTH -->|"OTLP / Metrics / Logs"| OBS
    OBS --> GRAF["Grafana"]
```

## Product Tour

| Earth–Mars Transfers & FX | Accounts & Immutable Ledger |
|---|---|
| ![Transfers and FX](docs/screenshots/portal-transfers-dark.png) | ![Accounts and Ledger](docs/screenshots/portal-accounts-dark.png) |

| Regolith Parchment (Light) | Public Network Status (`/status`) |
|---|---|
| ![Overview Light](docs/screenshots/portal-overview-light.png) | ![Public Status](docs/screenshots/portal-status-dark.png) |

*Live-backed: Auth, Overview, Accounts & Funding, Transfers & FX, Journey Drawer, Notifications, `/status`, and `/track/:shareToken`. Simulated Phase 2 previews (no live balance impact): Colony Bonds (`/bonds`) and Cards & Credit (`/cards`, deferred per [ADR-012](docs/adr/ADR-012-offline-outpost-phase2.md)).*

## Quickstart

Start the backend (`demo` profile — loopback-only, seeded accounts) and frontend portal:

```bash
# 1. Core backend + PostgreSQL 16 + Redis (defaults to port 18080)
SPRING_PROFILES_ACTIVE=demo MARS_APP_HOST_PORT=18080 \
  docker compose -f backend/infra/docker-compose.yml up -d --build mars-pg earth-pg redis earth-app mars-app

# 2. React portal (proxies /api to http://127.0.0.1:18080)
cd frontend
cp .env.example .env.local
npm install
npm run dev
```

Open `http://127.0.0.1:5173/`. To skip Docker and run the portal standalone, set `VITE_DEMO_MODE=true` in `frontend/.env.local`. To bring up Grafana, Prometheus, Loki, Tempo, and the OTel Collector too, omit the service list in step 1.

<details>
<summary><strong>Windows (PowerShell) commands</strong></summary>

```powershell
# Core backend
$env:SPRING_PROFILES_ACTIVE = "demo"
$env:MARS_APP_HOST_PORT = "18080"
docker compose -f backend/infra/docker-compose.yml up -d --build mars-pg earth-pg redis earth-app mars-app

# Frontend portal
cd frontend
Copy-Item .env.example .env.local
npm install
npm run dev
```

</details>

<details>
<summary><strong>Local ports &amp; seeded demo logins</strong></summary>

All host ports bind to `127.0.0.1` only.

| Service | Port | Purpose |
|---|---:|---|
| Frontend Portal | `5173` | React dev server (preview: `4173`) |
| `mars-app` | `18080` | REST API, `/swagger-ui.html`, `/actuator/**` |
| `earth-app` | `8081` | Wire receiver, recon snapshot, fault injector |
| `mars-pg` / `earth-pg` | `15432` / `15433` | PostgreSQL 16 ledgers & outbox |
| `redis` | `6379` | Rate limiting |
| `grafana` / `prometheus` | `3000` / `9090` | Dashboards (`admin`/`admin`) & alerts |
| `loki` / `promtail` | `3100` / `9080` | Structured JSON logs (7d retention) |
| `tempo` / `otel-collector` | `3200` / `4317`, `4318` | Traces & OTLP fan-out |

Seeded logins (`demo` / `dev` profiles only):

| Email | Password | Roles |
|---|---|---|
| `aria.vance@gale.mars` | `MarsDemoPass!2026` | `CUSTOMER` (Gale · live & static demo) |
| `kael.thorne@hellas.mars` | `MarsDemoPass!2026` | `CUSTOMER` (Hellas · local backend only) |
| `elena.rossi@london.earth` | `MarsDemoPass!2026` | `CUSTOMER` (Earth · `GBP`/`USD` · live & static demo) |
| `ops@bankofmars.local` | `MarsOpsPass!2026` | `OPS`, `CUSTOMER` *(Olympus · live & static demo)* |
| `admin@bankofmars.local` | `MarsAdminPass!2026` | `ADMIN`, `AUDITOR`, `CUSTOMER` *(Gale · live & static demo)* |

</details>

## Repository Layout

| Path | Role |
|---|---|
| [frontend/](frontend/README.md) | React 19 + TypeScript + Vite portal, generated OpenAPI types, Vitest + MSW + Playwright |
| [backend/bom-mars-core/](backend/bom-mars-core/README.md) | Modular monolith (auth, ledger, transfers, quotes, settlement, recon, analytics, audit) |
| [backend/bom-earth-correspondent/](backend/bom-earth-correspondent/README.md) | Independent Earth clearing bank simulator and fault injector |
| [backend/bom-wire-contract/](backend/bom-wire-contract/README.md) | Shared canonical JSON `WireEnvelope` codec and Ed25519 key-ring library |
| [backend/bom-load-harness/](backend/bom-load-harness/README.md) | `k6` scripts, Bash/PowerShell runners, and local PG16 stress benchmark |
| [backend/infra/](backend/infra/) | Docker Compose (`base`, `load`, `chaos`), Prometheus, Loki/Promtail, Tempo, OTel, Grafana |
| [docs/](docs/) | Implementation guide, OpenAPI spec, 12 ADRs, reference DDL, test strategy, ops docs |

## Deep Dives

<details>
<summary><strong>Observability, API &amp; preview screenshots</strong></summary>

Captured against the running local stack after a 311-request mixed traffic burst.

| Mobile (`390×844`) | Colony Bonds (Simulated) | Cards &amp; Credit (Simulated) |
|---|---|---|
| ![Mobile Overview](docs/screenshots/portal-overview-mobile.png) | ![Colony Bonds](docs/screenshots/portal-bonds-dark.png) | ![Cards Credit](docs/screenshots/portal-cards-dark.png) |

| Platform Health (Grafana) | Interplanetary Settlement (Grafana) |
|---|---|
| ![Grafana System](docs/screenshots/grafana-system.png) | ![Grafana Settlement](docs/screenshots/grafana-settlement.png) |

| Load &amp; Settlement Telemetry (Grafana) | Centralized Logs &amp; Audit (Loki) |
|---|---|
| ![Grafana Load](docs/screenshots/grafana-load.png) | ![Grafana Logs Audit](docs/screenshots/grafana-logs-audit.png) |

| Executive Analytics (Grafana) | Prometheus Targets (`6/6 UP`) |
|---|---|
| ![Grafana Executive](docs/screenshots/grafana-executive.png) | ![Prometheus Targets](docs/screenshots/prometheus-targets.png) |

| Prometheus Alert Rules | Swagger UI (`springdoc 2.8.6`) |
|---|---|
| ![Prometheus Alerts](docs/screenshots/prometheus-alerts.png) | ![Swagger UI](docs/screenshots/swagger-ui.png) |

</details>

<details>
<summary><strong>Grafana dashboards &amp; Prometheus alerts (69 visualization panels, 20 alerts)</strong></summary>

Provisioned under `backend/infra/grafana/dashboards/` (69 visualization panels + 22 layout rows = 91 total JSON entries), linked via Prometheus exemplars, Tempo `tracesToLogsV2`, and Loki `derivedFields`.

| Dashboard | UID | Panels | Rows | Focus |
|---|---|---:|---:|---|
| [executive](backend/infra/grafana/dashboards/bank-of-mars-executive.json) | `bom-executive-v1` | 15 | 4 | Volume, fee revenue, active accounts, sanctions funnel, SLA |
| [settlement](backend/infra/grafana/dashboards/bank-of-mars-settlement.json) | `bom-settlement-v1` | 15 | 5 | Link state, queue/DLQ depth, OWLT, drain rate, recon breaks |
| [system](backend/infra/grafana/dashboards/bank-of-mars-system.json) | `bom-system-v1` | 16 | 4 | Scrape health, HTTP latency, 4xx/5xx, JVM, HikariCP, Redis |
| [logs-audit](backend/infra/grafana/dashboards/bank-of-mars-logs-audit.json) | `bom-logs-audit-v1` | 12 | 5 | Loki ERROR/WARN, auth spikes, rate limits, maker-checker |
| [load](backend/infra/grafana/dashboards/bank-of-mars-load.json) | `bom-load-v1` | 11 | 4 | Load KPIs, M2M latency vs SLOs, pool saturation, drain |

20 alert rules live in [alerts.yml](backend/infra/prometheus/alerts.yml) across financial integrity, settlement ops, API/infra, and security/logs.

</details>

<details>
<summary><strong>Testing, verification &amp; benchmarks</strong></summary>

```bash
# Frontend (typecheck, lint, Vitest, production build, and live Chrome E2E)
cd frontend
npm run typecheck && npm run lint && npm run test && npm run build
npm run e2e   # expects backend on VITE_API_TARGET (default http://127.0.0.1:18080)

# Backend unit, jqwik property & ArchUnit tests (no Docker needed)
mvn -f backend/pom.xml test -B

# Backend full suite with Testcontainers PG16 + Redis 7 & chaos tests
mvn -f backend/pom.xml verify -Pit -B "-Dit.test=!StressBenchmarkHarnessIT" "-Dfailsafe.failIfNoSpecifiedTests=false"

# Local stress benchmark (Windows: .\backend\bom-load-harness\run-stress-bench.ps1 -Mode java-pg16)
./backend/bom-load-harness/run-stress-bench.sh --mode java-pg16

# OpenAPI contract lint & Compose config checks
npx --yes @stoplight/spectral-cli lint docs/api/openapi.yaml --ruleset .spectral.yaml
docker compose -f backend/infra/docker-compose.yml config --quiet
docker compose -f backend/infra/docker-compose.yml -f backend/infra/docker-compose.load.yml config --quiet
docker compose -f backend/infra/docker-compose.yml -f backend/infra/docker-compose.chaos.yml --profile chaos config --quiet
```

Latest verified snapshot (full breakdown in [docs/TEST_STRATEGY.md](docs/TEST_STRATEGY.md)):

- **Backend:** 281 passed, 0 failed (`mvn test -B`); prior `mvn verify -Pit` baseline: 294 passed (`StressBenchmarkHarnessIT` excluded from default/CI runs).
- **Frontend:** 44/44 Vitest passed (14 files); `typecheck`, `lint`, non-demo & demo builds, and Chrome Playwright E2E all pass.
- **OpenAPI:** [docs/api/openapi.yaml](docs/api/openapi.yaml) is `3.0.3` (`v2.2.0`, 49 paths / 53 ops, Spectral 0 errors); runtime Swagger UI serves `OAS 3.1` via `springdoc 2.8.6` (Mars: 50 paths, Earth: 3 paths).
- **Benchmarks:** PG16 burst at 118.14 TPS (p95 174.25 ms, 0 errors); Ed25519 at 1,716.63 ops/s (local run; `results/java-bench-measured.json` is not committed).

</details>

## Security & Scope

- **Local dev vs. production:** `docker-compose.yml` is strictly for local dev/demo (loopback ports, seeded accounts). Production deploys use `application-prod.yml` — fail-fast env vars (no dev credential fallbacks), Swagger disabled by default, internal Actuator/Prometheus ports (`9091` Mars, `9092` Earth), fail-closed rate limits, and known Ed25519 keys.
- **Auth cookie mode:** `BOM_REFRESH_COOKIE_ENABLED=true` (default in prod) switches refresh tokens to an `HttpOnly; Secure; SameSite=Strict` cookie (`bom_refresh`); dev and cross-origin demo modes use `sessionStorage` + JSON body.
- **Versioning & non-goals:** Artifacts are versioned independently (`backend/` `0.1.0-SNAPSHOT`, `frontend/` `1.0.0`, OpenAPI `2.2.0`). No live banking rails, KMS/HSM custody, or cloud Terraform IaC are included; cards, offline EMV/NFC, batch payroll, merchant acquiring, webhooks, KYC/OTP vendors, and PDF exports are deferred per [ADR-012](docs/adr/ADR-012-offline-outpost-phase2.md).

## Documentation

| Area | Links |
|---|---|
| Setup & Guides | [Backend](backend/README.md) · [Frontend](frontend/README.md) · [Implementation Guide](docs/IMPLEMENTATION_GUIDE.md) · [Load Harness](backend/bom-load-harness/README.md) |
| API & Schema | [OpenAPI 2.2.0](docs/api/openapi.yaml) · [Contract Freeze](docs/api/CONTRACT_FREEZE.md) · Reference DDL ([Mars](docs/db/schema.sql), [Earth](docs/db/earth_correspondent.sql)) — Flyway migrations in `backend/**/db/migration/` are authoritative |
| Architecture & Product | [ADRs (001–012)](docs/adr/README.md) · [Product Spec](PRODUCT.md) · [Product Design](docs/PRODUCT_DESIGN.md) · [Audit Report](docs/AUDIT_REPORT.md) |
| Quality & Ops | [Test Strategy](docs/TEST_STRATEGY.md) · [Operations & Economics](docs/OPERATIONS_AND_ECONOMICS.md) |
| Governance | [Contributing](CONTRIBUTING.md) · [Security](SECURITY.md) · [Code of Conduct](CODE_OF_CONDUCT.md) · [Changelog](CHANGELOG.md) |

## Contributing

Contributions, bug reports, and architecture discussions are welcome — see [CONTRIBUTING.md](CONTRIBUTING.md) for local setup, quality gates, and PR conventions, and [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md) for community expectations. Report security issues privately per [SECURITY.md](SECURITY.md).

## License

Released under the [MIT License](LICENSE) — Copyright © 2026 Lokesh Sinduluri.
