# Product

## Platform

Full-stack two-planet core banking platform pairing a **React 19 + TypeScript + Vite web portal** (`frontend/`), a **live Vercel interactive demo** ([https://bank-of-mars.vercel.app](https://bank-of-mars.vercel.app), `VITE_DEMO_MODE=true`), and a **Java 21 / Spring Boot 3.4.5** modular backend with interactive Swagger UI / OpenAPI 3 documentation.

- **Design System (Figma):** [https://www.figma.com/design/Oqa2jSaXvl4YkMEa6iwnJG](https://www.figma.com/design/Oqa2jSaXvl4YkMEa6iwnJG) · **Stitch reference:** [https://stitch.google.com/projects/5500838534077821192](https://stitch.google.com/projects/5500838534077821192) (*Obsidian Vault* Dark / *Regolith Parchment* Light)

## Stack

- **Web Portal (`frontend/`, `1.0.0`):** React 19, TypeScript, Vite, TanStack Query, React Router, Tailwind CSS v4, Zod, OpenAPI-generated TypeScript types, `bigint` minor-unit money math, Vitest + MSW + Playwright E2E, and optional `VITE_DEMO_MODE` in-browser simulation.
- **Mars Core (`bom-mars-core`, `0.1.0-SNAPSHOT`):** Java 21, Spring Boot 3.4.5, PostgreSQL 16 (`bom_app` non-owner role), Flyway, Redis 7, Nimbus JOSE+JWT, BouncyCastle Argon2id/Ed25519, Micrometer/Prometheus/OTel, `springdoc-openapi-starter-webmvc-ui:2.8.6` (runtime `OAS 3.1` from OpenAPI `3.0.3` contract `2.2.0`).
- **Earth Correspondent (`bom-earth-correspondent`, `0.1.0-SNAPSHOT`):** Independent Spring Boot 3.4.5 clearing bank simulator and PostgreSQL 16 database (`earth_app` non-owner role), Swagger UI.
- **Wire Contract (`bom-wire-contract`, `0.1.0-SNAPSHOT`):** Shared canonical JSON `WireEnvelope` v1 codec and Ed25519 key-ring library.
- **Observability (`backend/infra/`):** OpenTelemetry Collector, Tempo, Prometheus (20 alerts), Loki + Promtail, and 5 Grafana dashboards (69 visualization panels, 22 layout rows).

## Users & Roles

- **Colonist (`CUSTOMER` — Gale, Hellas, Olympus):** Local instant M2M transfers, async M2E transfers, quotes, pre-dispatch cancel, ledger statements, notifications.
- **Earth family (`CUSTOMER`):** Funding source, async E2M (`GBP → USD → UNI`) transfers, read-only `/api/v1/track/{shareToken}` journey lookup.
- **Colony ops (`OPS`):** Queue inspection, four-eyes DLQ retry/abandon and conjunction calendar edits, reconciliation sync & break resolution, analytics, structured logs.
- **Administrator (`ADMIN`):** All ops capabilities plus Ed25519 KeyRing rotation with `>= 21`-day overlap.
- **Auditor / regulator (`AUDITOR`):** Read-only sequence-ordered ledger, reconciliation runs, analytics, logs, audit trail, and public `GET /api/v1/status`.
- **Deferred (Phase 2+):** Earth employers / Mars businesses (KYB, batch payroll, merchant acquiring, webhooks).

## Product Purpose

Bank of Mars is a full-stack two-planet core banking platform built around a real physical constraint: Earth and Mars sit `3m 02s–22m 18s` apart at the speed of light (`54.6–401M km`), and solar conjunction (`SEP < ~2°` every ~780 days) forces a ~14-sol uplink moratorium.

## Positioning

- Two independent PostgreSQL 16 ACID databases with no distributed-transaction fiction.
- Immutable double-entry ledger with gross clearing separation (`EARTH_CLEARING_OUT` vs. `EARTH_CLEARING_IN`) and explicit `SUSPENSE`.
- Sequenced, Ed25519-signed asynchronous store-and-forward settlement (`202 Accepted`) with causal honesty (never confirming finality before the return ACK arrives).
- Local Mars banking that operates at full speed throughout a 14-sol solar conjunction blackout.
- Public unauthenticated `GET /api/v1/status` reporting real link state, queue/DLQ depth, gross in-flight exposure, and open breaks.

## Capabilities and Constraints

- **Implemented v1 API & portal capabilities:** Auth & RBAC (`Argon2id`, RS256 JWT + rotating refresh + reuse family revocation + opt-in `BOM_REFRESH_COOKIE_ENABLED` `HttpOnly` cookie, anti-enumeration registration for duplicate email and phone, lockout `423`), accounts & funding instruments, double-entry ledger, pre-confirm quotes, instant M2M, async M2E/E2M (`202 Accepted`), pre-dispatch cancel, ops-only reverse, shareable `/track/{shareToken}`, bilateral gross reconciliation, `conjunction_calendar`, maker-checker governance, DLQ replay/abandon, Ed25519 KeyRing rotation, analytics endpoints, structured JSON ring-buffer `/api/v1/logs`, immutable `/api/v1/audit`, interactive Swagger UI (`/swagger-ui.html`, disabled by default in `application-prod.yml`), and the full React portal covering Overview, Accounts & Ledger (CSV export), Transfers & FX, Notifications, Public `/status`, and `/track/:shareToken`.
- **Simulated Preview & Deferred to Phase 2+ (`docs/adr/ADR-012-offline-outpost-phase2.md`):** Portal routes for Colony Bonds (`/bonds`) and Cards & Credit (`/cards`) run on local typed mock adapters (`Simulated Preview`, zero impact on live balances). Real cards, PAN vaulting, PINs, offline NFC/hardware-token purses, batch payroll (`pain.001`), merchant acquiring, webhooks, ISO 20022 adapters, full KYC/OTP vendor integration, PDF exports, FX trading, loans, and `/sandbox/*` time-warp API remain deferred to Phase 2+.
- **Domain defaults:** Non-ISO 4217 ASCII currency code `UNI` (`Universal Credit`, subunit `cent`, `1 UNI = 1.00 USD`; seed FX `1 GBP = 1.27 USD`), Mars24 timekeeping (`Allison & McEwen 2000`, `18:00:00 MTC` half-open cut-off), JPL conjunction calendar (`2026-01-09`, `2028-03-21 UTC`, `~2030-05-25`).

## Product Principles

1. **Money is never lost.** Every unit sits in an explicitly owned liability, gross clearing, or suspense account backed by double-entry invariants and bilateral reconciliation.
2. **Tell the causal truth.** Instant locally where physics permits; honest asynchronous `202` tracking across planets with zero faster-than-light status claims.
3. **Mars keeps operating in silence.** Local payments and core ledgers remain independent of Earth link availability during 14-sol conjunction blackouts.
4. **Make real engineering legible.** Expose real failure states (`RETRYING`, `DEAD_LETTER`, `BREAK_DETECTED`), metrics, traces, and structured logs directly.
5. **No fake proof.** Distinguish clearly between `demo`-profile seeded data and real runtime/test verification.
