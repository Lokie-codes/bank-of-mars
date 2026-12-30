# Product

## Platform

Backend API (Java 21 / Spring Boot 3 modular monolith with interactive Swagger UI / OpenAPI 3 docs).

## Stack

- **Mars Core (`bom-mars-core`):** Java 21, Spring Boot 3.4.5, PostgreSQL 16 (`bom_app` non-owner role), Flyway, Redis 7, Nimbus JOSE+JWT, BouncyCastle Argon2id/Ed25519, Micrometer/Prometheus/OTel, `springdoc-openapi-starter-webmvc-ui:2.8.6`.
- **Earth Correspondent (`bom-earth-correspondent`):** Independent Spring Boot 3.4.5 clearing bank simulator and PostgreSQL 16 database (`earth_app` non-owner role), Swagger UI.
- **Wire Contract (`bom-wire-contract`):** Shared canonical JSON `WireEnvelope` v1 codec and Ed25519 key-ring library.
- **Observability (`backend/infra/`):** OpenTelemetry Collector, Tempo, Prometheus (20 alerts), Loki + Promtail, and 5 Grafana dashboards (91 panels).

## Users & Roles

- **Colonist (`CUSTOMER` — Gale, Hellas, Olympus):** Local instant M2M transfers, async M2E transfers, quotes, pre-dispatch cancel, ledger statements, notifications.
- **Earth family (`CUSTOMER`):** Funding source, async E2M (`GBP → USD → MRS`) transfers, read-only `/api/v1/track/{shareToken}` journey lookup.
- **Colony ops (`OPS`):** Queue inspection, four-eyes DLQ retry/abandon and conjunction calendar edits, reconciliation sync & break resolution, analytics, structured logs.
- **Administrator (`ADMIN`):** All ops capabilities plus Ed25519 KeyRing rotation with `>= 21`-day overlap.
- **Auditor / regulator (`AUDITOR`):** Read-only sequence-ordered ledger, reconciliation runs, analytics, logs, audit trail, and public `GET /api/v1/status`.
- **Deferred (Phase 2+):** Earth employers / Mars businesses (KYB, batch payroll, merchant acquiring, webhooks).

## Product Purpose

Bank of Mars is a two-planet core banking backend built around a real physical constraint: Earth and Mars sit `3m 02s–22m 18s` apart at the speed of light (`54.6–401M km`), and solar conjunction (`SEP < ~2°` every ~780 days) forces a ~14-sol uplink moratorium.

## Positioning

- Two independent PostgreSQL 16 ACID databases with no distributed-transaction fiction.
- Immutable double-entry ledger with gross clearing separation (`EARTH_CLEARING_OUT` vs. `EARTH_CLEARING_IN`) and explicit `SUSPENSE`.
- Sequenced, Ed25519-signed asynchronous store-and-forward settlement (`202 Accepted`) with causal honesty (never confirming finality before the return ACK arrives).
- Local Mars banking that operates at full speed throughout a 14-sol solar conjunction blackout.
- Public unauthenticated `GET /api/v1/status` reporting real link state, queue/DLQ depth, gross in-flight exposure, and open breaks.

## Capabilities and Constraints

- **Implemented v1 API capabilities:** Auth & RBAC (`Argon2id`, RS256 JWT + rotating refresh + reuse family revocation, anti-enumeration registration for duplicate email and phone, lockout `423`), accounts & funding instruments, double-entry ledger, pre-confirm quotes, instant M2M, async M2E/E2M (`202 Accepted`), pre-dispatch cancel, ops-only reverse, shareable `/track/{shareToken}`, bilateral gross reconciliation, `conjunction_calendar`, maker-checker governance, DLQ replay/abandon, Ed25519 KeyRing rotation, analytics endpoints, structured JSON ring-buffer `/api/v1/logs`, immutable `/api/v1/audit`, and interactive Swagger UI (`/swagger-ui.html`).
- **Deferred to Phase 2+ (`docs/adr/ADR-012-offline-outpost-phase2.md`):** Cards, PAN vaulting, PINs, offline NFC/hardware-token purses, batch payroll (`pain.001`), merchant acquiring, webhooks, ISO 20022 adapters, full KYC/OTP vendor integration, PDF exports, FX trading, loans, and `/sandbox/*` time-warp API.
- **Domain defaults:** Non-ISO 4217 ASCII currency code `MRS` (`Ares`, subunit `cent`, `1 MRS = 1.00 USD`; seed FX `1 GBP = 1.27 USD`), Mars24 timekeeping (`Allison & McEwen 2000`, `18:00:00 MTC` half-open cut-off), JPL conjunction calendar (`2026-01-09`, `2028-03-21 UTC`, `~2030-05-25`).

## Product Principles

1. **Money is never lost.** Every unit sits in an explicitly owned liability, gross clearing, or suspense account backed by double-entry invariants and bilateral reconciliation.
2. **Tell the causal truth.** Instant locally where physics permits; honest asynchronous `202` tracking across planets with zero faster-than-light status claims.
3. **Mars keeps operating in silence.** Local payments and core ledgers remain independent of Earth link availability during 14-sol conjunction blackouts.
4. **Make real engineering legible.** Expose real failure states (`RETRYING`, `DEAD_LETTER`, `BREAK_DETECTED`), metrics, traces, and structured logs directly.
5. **No fake proof.** Distinguish clearly between `demo`-profile seeded data and real runtime/test verification.
