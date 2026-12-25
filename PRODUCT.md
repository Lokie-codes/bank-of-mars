# Product

<!-- impeccable:product-schema 1 -->

## Platform

web

## Stack

React + TypeScript + Vite SPA consuming a generated OpenAPI client (matching `docs/PRODUCT_DESIGN.md` Phase 4). Planned backend is a Java 21 / Spring Boot 3 modular monolith with two independent PostgreSQL 16 databases and Redis. Zero application code exists yet; the repository is currently pre-implementation (specs, schemas, OpenAPI contract, and standalone HTML design drafts).

## Users

- **Primary audience (who this product is built for first):** Engineering/product reviewers and hiring managers evaluating Bank of Mars as a portfolio and engineering showcase, while following the Solihull → Gale Crater transfer story credibly.
- **Modeled in-product personas (v1 scope in `docs/PRODUCT_DESIGN.md`):**
  - **Colonist (Mars — Gale, Hellas, Olympus):** Local instant M2M transfers, async M2E transfers, quotes, pre-dispatch cancel, ledger/notifications.
  - **Earth family (e.g., Solihull, UK):** Funding source, async E2M (`GBP → USD → MRS`) transfers, shareable read-only `/track/{shareToken}` journey link.
  - **Colony ops (Mars / Earth desk):** Queue inspection, four-eyes DLQ retry and conjunction calendar edits, reconciliation breaks.
  - **Auditor / regulator:** Read-only sequence-ordered ledger, reconciliation runs, reserve attestations, and public `/status`.
- **Deferred personas (Phase 2+):** Earth employers / Mars businesses (KYB, batch payroll, merchant acquiring, webhooks).

## Product Purpose

Bank of Mars is a two-planet core banking concept and system architecture built around a real physical constraint: Earth and Mars sit `3m 02s–22m 18s` apart at the speed of light (`54.6–401M km`), and solar conjunction (`SEP < ~2°` every ~780 days) forces a ~14-sol uplink moratorium. Success means clearly demonstrating credible banking/distributed-systems engineering alongside an honest, understandable Solihull → Gale transfer story.

## Positioning

Unlike generic fintech demos or mock banks that pretend cross-network settlement is instant, Bank of Mars treats light-speed latency and communications blackouts as first-class product and ledger realities:
- Two independent PostgreSQL 16 ACID databases with no distributed-transaction fiction.
- Immutable double-entry ledger with gross clearing separation (`EARTH_CLEARING_OUT` vs. `EARTH_CLEARING_IN`) and explicit `SUSPENSE`.
- Sequenced, Ed25519-signed asynchronous store-and-forward settlement (`202 Accepted`) with causal honesty (never showing receipt confirmation before the return ACK arrives).
- Local Mars banking that operates at full speed throughout a 14-sol solar conjunction blackout.
- Public unauthenticated `/status` reporting real link state, non-moratorium windows, gross in-flight exposure, and open breaks.

## Operating Context

- **Evaluation context:** Primarily desktop web browsers reviewed during portfolio, architecture, and hiring evaluations.
- **Modeled operational contexts:** Earth households sending funds (`GMT`/`BST`), Mars colonies running local solar time (`LMST`), Mars/Earth ops desks handling reconciliation and conjunction drains, and (Phase 2) constrained/high-glare outpost kiosks.
- **Repository workflow:** Specs and API contracts live in `docs/`; UI will eventually consume `docs/api/openapi.yaml` via a generated TypeScript client.

## Capabilities and Constraints

- **v1 MVP capabilities (from `docs/PRODUCT_DESIGN.md` & `docs/api/openapi.yaml`):** Auth & RBAC (`Argon2id`, JWT + rotating refresh, lockout `423`, `CUSTOMER`/`OPS`/`ADMIN`/`AUDITOR`), accounts and funding instruments, double-entry ledger with `RESERVE`/`ISSUANCE` mint & burn, pre-confirm quotes, instant M2M, async M2E/E2M (`202 Accepted`), pre-dispatch cancel, ops-only compensating reverse, shareable `/track/{shareToken}`, bilateral gross reconciliation, public `GET /status`, `conjunction_calendar`, compliance/maker-checker governance, and PII-free audit trail with erasable `transfer_notes`.
- **Proposed API gaps (not yet in `openapi.yaml`; typed as `@proposed` in `web/src/types/banking.ts`):** Confirmation of Payee verification, sender-visible `shareToken`, structured cancel `reasonCode`, `queueTotal`/`priorityTier`, expanded quote FX/cutoff fields, and `sepAngleDeg`/conjunction banner fields on `PublicStatus`.
- **Deferred to Phase 2+ (`docs/adr/ADR-012-offline-outpost-phase2.md`):** Cards, PAN vaulting, PINs, offline NFC/hardware-token purses, batch payroll (`pain.001`), merchant acquiring, webhooks, ISO 20022 adapters, full KYC/OTP vendor integration, PDF exports, FX trading, loans, and `/sandbox/*` time-warp API.
- **Current domain specs (non-binding defaults unless re-confirmed):** Non-ISO 4217 ASCII currency code `MRS` (`Ares`, subunit `cent`, `1 MRS = 1.00 USD`; seed FX `1 GBP = 1.27 USD`), Mars24 timekeeping (`Allison & McEwen 2000`, `18:00:00 MTC` half-open cut-off), JPL conjunction calendar (`2026-01-09`, `2028-03-21 UTC`, `~2030-05-25`; none in 2029), and `en-GB` prose.
- **Honesty constraint:** Zero fabricated testimonials, press, customer counts, external audit claims, or live production telemetry.

## Brand Commitments

No binding brand, logo, or visual constraints are locked. Prior visual drafts and branding assets (`docs/design/` and `docs/branding/`) were discarded; only the project name (`Bank of Mars`) is currently in use across the repository.

## Evidence on Hand

- **Specs & Architecture:** `README.md`, `docs/PRODUCT_DESIGN.md`, `docs/OPERATIONS_AND_ECONOMICS.md`, `docs/TEST_STRATEGY.md`, `docs/AUDIT_REPORT.md`, `docs/adr/ADR-001` through `ADR-012`.
- **Database DDL:** `docs/db/schema.sql` (29 Mars tables), `docs/db/earth_correspondent.sql` (5 Earth correspondent tables).
- **API Contract & Domain Types:** `docs/api/openapi.yaml` (`2.0.0-design`, OpenAPI 3.0.3); prior UI/API feedback (formerly in `docs/design/OPENAPI_UI_FEEDBACK.md`) is already reflected as `@proposed` extensions in `web/src/types/banking.ts`.
- **Discarded Visual Artifacts:** Prior visual drafts (`docs/design/`) and branding assets (`docs/branding/`) were removed.
- **Explicit absences (do not fabricate):** No running backend or live API server, no verified user interviews/research, no testimonials or press, no real financial balances or live telemetry, no external audit reports, and no committed self-hosted font binaries.

## Product Principles

1. **Money is never lost.** Every unit sits in an explicitly owned liability, gross clearing, or suspense account backed by double-entry invariants and bilateral reconciliation.
2. **Tell the causal truth.** Instant locally where physics permits; honest asynchronous `202` tracking across planets with zero faster-than-light status claims.
3. **Mars keeps operating in silence.** Local payments and core ledgers remain independent of Earth link availability during 14-sol conjunction blackouts.
4. **Make real engineering legible.** Showcase actual architectural constraints, trade-offs, and failure states (`RETRYING`, `DEAD_LETTER`, `BREAK_DETECTED`) rather than hiding behind marketing gloss.
5. **No fake proof.** Distinguish clearly between seeded/illustrative scenario figures, internal attestations, and external verification; never invent testimonials, uptime claims, or live status data.

## Accessibility & Inclusion

No statutory accessibility certification is locked yet. Repository drafts target standard web accessibility practices: sufficient text/UI contrast, non-color-alone status signaling, keyboard operability, screen-reader clarity for non-ISO currency codes (e.g., speaking `"Ares"` rather than `"Mrs."`), reduced-motion support, and future Phase 2 high-glare/gloved-hand considerations for outpost kiosks.
