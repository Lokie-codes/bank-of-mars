# Bank of Mars
### Product & Engineering Design Document
**Version 2.0 (Pre-Implementation) · 24 December 2026**

> **Status:** Design-stage specification — zero application code exists yet. Companion artifacts: [OPERATIONS_AND_ECONOMICS.md](OPERATIONS_AND_ECONOMICS.md) · [TEST_STRATEGY.md](TEST_STRATEGY.md) · [adr/](adr/README.md) · [db/schema.sql](db/schema.sql) · [db/earth_correspondent.sql](db/earth_correspondent.sql) · [api/openapi.yaml](api/openapi.yaml) · [AUDIT_REPORT.md](AUDIT_REPORT.md).

---

## Executive Summary

**Bank of Mars is the bank for the first city on Mars — so a family in Birmingham can send money to their daughter in Gale Crater, and it arrives.**

The defining constraint is physical: Earth and Mars sit between **~3 min 02 s and ~22 min 18 s apart at the speed of light** (54.6–401 million km), and every ~26 months (**779.94 days**) solar conjunction imposes a ~2-week (**~14-sol**) communications moratorium when the Sun–Earth–Mars (`SEP`) angle drops below ~2°. Every payment between planets must cross that gap without losing a cent.

That constraint shapes everything in this design:
- Two **independent PostgreSQL 16 ACID databases** (Mars core + Earth correspondent) — no distributed-transaction fiction.
- An **immutable double-entry ledger** with full balance-sheet accounts, explicit normal-balance rules, and **gross** clearing separation (`EARTH_CLEARING_OUT` vs `EARTH_CLEARING_IN`).
- An **asynchronous Ed25519-signed settlement engine** (`202 Accepted`) treating interplanetary transfers as causally honest tracked journeys rather than fake spinners.
- A **Mars-local bank** that runs at full speed through a 14-sol blackout.

---

## Table of Contents
1. Vision & Positioning
2. Product Principles
3. Customers & Scope Realism
4. Currency — The Ares (`MRS`)
5. Timekeeping — Mars Time & Earth Time
6. Brand & Experience *(deferred to separate UI/UX track)*
7. Functional Scope (v1 MVP vs Phase 2)
8. Domain Model & Dual-Planet Database Design
9. API Design
10. System Architecture & Module Boundaries
11. The Earth Link & Bilateral Reconciliation
12. Trust, Security & Compliance
13. Observability & Data Architecture
14. Delivery Roadmap
15. Risks & Early Resolutions
16. Glossary

---

## 1. Vision & Positioning

- **One-liner:** *We're building the bank for the first city on Mars — so a family in Birmingham can send money to their daughter in Gale Crater, and it arrives.*
- **30-second pitch:** Permanent off-world communities need reliable clearing before they need hype. Because Earth sits 3 to 22 light-minutes away and drops into a ~14-sol solar conjunction moratorium every 26 months, synchronous cross-planet consensus is physically impossible. Bank of Mars engineers trust instead of assuming it: immutable double-entry ledgers, sequenced Ed25519 store-and-forward settlement, honest causality-respecting ETAs, and bilateral gross reconciliation.
- **Core promises:** (1) money is never lost, (2) every transfer tells the causal truth about where it is, and (3) local Mars banking never stops when Earth goes silent.

---

## 2. Product Principles

- **P1 · Money is never lost. Ever.** Every `MRS` sits in a named customer liability, gross clearing (`EARTH_CLEARING_OUT`/`IN`), or owned `SUSPENSE` account — enforced by DB-level double-entry triggers and bilateral reconciliation.
- **P2 · Instant where possible, causally honest where not.** Local M2M transfers settle in one ACID transaction. Cross-planet transfers return `202 Accepted` with quote-locked fees, FX, cut-off rollovers, and structured ETAs. We never emit faster-than-light notifications before a signed ACK physically arrives.
- **P3 · Time is a first-class citizen.** Store UTC instants (`TIMESTAMPTZ`); compute `MTC`, `MSD`, and colony `LMST` from Allison & McEwen (2000); assign immutable `msd_value_date` and Earth `value_date` once at creation via a single pure cut-off function.
- **P4 · Mars keeps banking when Earth goes silent.** Local payments run at full speed throughout a 14-sol moratorium. Cross-planet transfers queue safely with anti-starvation priority draining.
- **P5 · Every action leaves a trace a regulator could read.** Append-only `audit_log` with mandatory `reason`, `actor_role`, `trace_id`, and `msd_value_date` (no plaintext PII); privileged overrides enforce four-eyes maker-checker approval.
- **P6 · Show the truth, even when it's ugly.** Public unauthenticated `/status` reports link state, windowed non-moratorium p95, gross in-flight exposure, lag sols, and open suspense breaks — never claiming "both planets agree right now" during a blackout.
- **P7 · Earn trust before you earn interest.** Full-reserve currency board at launch with clear distinction between `DAILY_INTERNAL` attestations and independent `EXTERNAL_AUDIT` verification (see [ADR-004](adr/ADR-004-ledger-chart-of-accounts.md)).
- **P8 · Outpost resilience (Phase 2).** Patchy outpost/relay connectivity is designed into the roadmap via hardware-token/NFC offline purses with per-terminal quotas and EMV-grade chip counters (`ADR-012`) — deferred cleanly out of v1 MVP so core crypto is never half-baked.

---

## 3. Customers & Scope Realism

| Persona | Location | v1 MVP Support | Deferred to Phase 2+ |
|---|---|---|---|
| **Colonist** | Mars (Gale, Hellas, Olympus) | Register, account open, instant M2M, M2E `202`, quote, cancel-before-dispatch, ledger/notifications | Cards, NFC/outpost offline purse, PDF statements, disputes UI |
| **Earth family** | Earth (e.g., Solihull, UK) | Register, funding instrument, **E2M `202`** (`GBP → USD → MRS`), shareable read-only `/track/{shareToken}` | Recurring support, card checkout |
| **Colony ops** | Mars / Earth ops desk | Queue inspection, four-eyes DLQ retry & conjunction edits, recon & breaks view | Automated runbook UI, bulk triage |
| **Auditor / regulator** | Both | Read-only `AUDITOR` role, sequence-ordered ledger, recon runs & reserve attestations, `/status` | Statutory ISO 20022/SAR/CRS batch exports |
| **Earth employer / Mars business** | Earth / Mars | *Not in v1* (honestly scoped out) | Org/KYB entity, `pain.001` batch payroll, merchant acquiring, webhooks |

*Key external stakeholders explicitly accounted for in architecture:* Earth correspondent bank (`earth_correspondent.sql`), reserve custodian (segregated trust/SPV), DSN/orbital relay operator, habitat life-support authority (priority tier `10`), and terrestrial regulators/tax authorities ([OPERATIONS_AND_ECONOMICS.md](OPERATIONS_AND_ECONOMICS.md)).

---

## 4. Currency — The Ares (`MRS`)

- **Name:** **Ares** (singular and plural); subunit: **cent** (`1 MRS = 100 cents`). Stored/transmitted as `BIGINT` minor units (`15000` → **`MRS 150.00`**).
- **Ticker status ([ADR-001](adr/ADR-001-currency-mrs.md)):** **`MRS`** is an explicitly **non-ISO 4217 private/experimental currency code**, replacing baseline `ARS` (active ISO 4217 Argentine Peso `032`) and `₳` (`U+20B3`, Argentine Austral / Cardano `ADA`). Textual display uses ASCII-safe `MRS 150.00`; any decorative glyph is deferred to the UI/UX thread.
- **Peg & monetary policy:** **1 MRS = 1.00 USD** currency board (HKD-inspired: strong/weak convertibility spread bounds, bilateral mint **and** redemption/burn, >100% excess reserve buffer target in cash/short-duration T-bills, and conjunction-window redemption queue when Earth-side arbitrage pauses for 14 sols). UK senders convert explicitly via `GBP → USD → MRS` (`1 GBP = 1.27 USD` in seed data — never 1:1 GBP).
- **Account identifier note:** Mars internal identifiers (`MRS-GALE-0001-000001`) are internal clearing IDs, **not** ISO 13616 IBANs.

---

## 5. Timekeeping — Mars Time & Earth Time

Full math and justification in [ADR-007](adr/ADR-007-timekeeping-and-ephemeris.md).

### 5.1 Standards (verified)
- **Mean Martian solar day (sol):** **`88,775.244 s`** (`24h 39m 35.244s`; NOT sidereal `24h 37m 22.663s`). Daily UTC drift = **`39.5874 min/sol`** (12h shift in **`18.19 sols`**, 15:00 in **`22.73 sols`**, full 24h wrap in **`36.38 sols`**).
- **MTC & MSD:** Formalized by **Allison & McEwen (2000)** (*NASA GISS Mars24*).
  - **Airy-0 prime meridian (`0.0°E`):** located in **Sinus Meridiani** (chosen from Mariner 9 imagery, 1969) — **not** Gale Crater.
  - **Earth-to-Mars second ratio:** `1.0274912517` (`1` Mars minute = `61.649` SI seconds).
- **Colony LMST offsets (`LMST = MTC + east_lon_deg / 15` Mars hours):**
  - **Gale Crater** (`137.4417°E`, elev. `-4.5 km`): `MTC + 9h 10m`
  - **Hellas Planitia** (`70.5000°E`, elev. `-7.15 km`): `MTC + 4h 42m` *(4h 28m west of Gale)*
  - **Olympus Mons** (`226.2000°E`, elev. `+21.9 km`): `MTC + 15h 05m`
- **Relativistic clock drift:** Per **NIST (Ashby & Patla, 2025)**, Mars surface clocks tick **`+477 ± 226 µs/day`** faster than Earth geoid clocks (Shapiro delay near conjunction ~250 µs). Negligible compared to 3–22 min light time; documented honestly under `TCB/TDB` vs `TT/UTC`.

### 5.2 Engineering rules
1. Store UTC `TIMESTAMPTZ` only; compute MTC/MSD/LMST for display.
2. Assign immutable `msd_value_date` and Earth `value_date` once at creation using half-open cut-off: `mtc < 18:00:00.000` → current `floor(MSD)`; `mtc >= 18:00:00.000` → **`floor(MSD) + 1` (next sol)**.
3. Order ledger rows by `ledger_entries.sequence`, never timestamps.
4. Keep `conjunction_calendar` as JPL-seeded data (`2026-01-09`, `2028-03-21 UTC`, `~2030-05-25`; **no conjunction in 2029**).
5. Inject `java.time.Clock` everywhere for deterministic boundary/leap-second testing.

### 5.3 Canonical Worked Example — The Birthday Present (Earth → Mars, verified)
Date: **24 December 2026** (`0.979 AU` / **`146.46 million km`**; one-way light time = **`8m 08.5s`**, rounded **`8m 09s`**; `17:04 GMT` winter UK time — **not** BST).

**Maya's mum** in Solihull sends **`MRS 150.00`** to Maya in **Gale Crater**:

| Step | Event | Earth UTC / GMT | MSD | MTC | Gale LMST | State (Mars / Earth) |
|---|---|---|---|---|---|---|
| 1 | Mum requests quote & confirms (`POST /transfers/quote` → `POST /transfers/earth-to-mars`) | `17:04:00Z` | `54,382` (`.1750`) | `04:11:58` | `13:21:44` | `QUEUED_FOR_EARTH` (cancel window open until `17:15Z`) |
| 2 | Earth batch dispatches Ed25519-signed envelope (`seq`, `payloadSha256`) | `17:15:00Z` | `54,382` (`.1824`) | `04:22:40` | `13:32:26` | `IN_TRANSIT` *(Earth does NOT know Mars received yet!)* |
| 3 | Radio arrives on Mars (`+8m 09s` OWLT); Mars verifies sig + seq, debits `EARTH_CLEARING_IN`, credits Maya | `17:23:09Z` | `54,382` (`.1879`) | `04:30:36` | `13:40:22` | Mars credits Maya (irrevocable finality) |
| 4 | Mars signs ACK and transmits home | `17:23:39Z` | `54,382` (`.1883`) | `04:31:05` | `13:40:51` | ACK in flight (`+8m 09s`) |
| 5 | Earth receives ACK, verifies sig, marks `SETTLED`, closes `MARS_CLEARING_OUT` | `17:31:48Z` | `54,382` (`.1938`) | `04:39:01` | `13:48:47` | **`SETTLED`** (**27.8 Earth min** submit→settled; **16m 18s** RTT excl. 30s proc.) |

- **Cut-off honesty:** Had Mars submitted an outbound transfer at `18:00:00 MTC` (`2026-12-25T07:14:48Z` on MSD `54,382`), the quote explicitly discloses `afterCutoff: true` and **`msdValueDate: 54383`** (next sol — `24h 39m 35s` later, **never** "+1 hour").
- **Causality:** Mum's tracker shows `IN_TRANSIT` from `17:15:00Z` to `17:31:48Z` — never leaking `MARS_RECEIVED` before the return radio wave reaches Earth.
- **Failure vignette:** If Maya's mum mistyped a reference or Earth's ACK dropped mid-flight, the transfer enters `RETRYING` → `DEAD_LETTER` (never silently vanishing); funds remain visible in clearing, Ops investigates under maker-checker approval (`DLQ_RETRY`), and disputes pause their SLA clock automatically during a solar conjunction moratorium.

---

## 6. Brand & Experience

The v1 web showcase uses the **Slate monograph** visual system implemented in [web/](../web/) and documented in [PRODUCT.md](../PRODUCT.md) and [DESIGN.md](../DESIGN.md) (matte graphite-slate planes, self-hosted `Host Grotesk Variable` and `Source Code Pro`, twin-circle Earth/Mars brand mark, scrubbable `1,668 s` crossing axis, and NASA JPL-style orbital/astronaut relay scenes). Prior exploratory drafts (`docs/design/` and retired `docs/branding/logo.png`) have been removed. Currency text fallback remains ASCII **`MRS 150.00`** per [ADR-001](adr/ADR-001-currency-mrs.md).

---

## 7. Functional Scope (v1 MVP vs Phase 2)

**In v1 MVP (2–4 week focused backend vertical slice):**
1. Auth & RBAC (`Argon2id`, JWT + rotating refresh with family reuse detection, anti-enumeration register `202`, lockout `423`, roles `CUSTOMER`/`OPS`/`ADMIN`/`AUDITOR`).
2. Accounts & `funding_instruments` (MRS checking/savings, internal clearing IDs, tokenized Earth funding sources).
3. Double-entry ledger core (normal balances, `sequence`, deferred balance trigger, immutable trigger + `REVOKE`, `RESERVE`/`ISSUANCE` mint & burn).
4. Transfers (pre-confirm `POST /transfers/quote`, instant M2M, async M2E & E2M `202`, pre-dispatch `cancel`, ops-only compensating `reverse`, read-only `/track/{shareToken}`).
5. Interplanetary settlement engine (`earth_settlements`, `FOR UPDATE SKIP LOCKED`, leases, backoff/jitter, anti-Sybil priority tiers, Ed25519 + dual-key overlap, companion Earth correspondent DB, `conjunction_calendar`).
6. Compliance & governance (`sanctions_checks` at creation + T+0 pre-drain, `aml_alerts`, `maker_checker_approvals`, PII-free `audit_log`, erasable `transfer_notes`).
7. Bilateral gross reconciliation + unauthenticated `GET /status` proof + OpenTelemetry/Prometheus/Grafana + Testcontainers/`jqwik`/ArchUnit/`k6`.

**Deliberately deferred to Phase 2+ ([ADR-012](adr/ADR-012-offline-outpost-phase2.md)):**
- Virtual/physical cards, PAN vaulting, PINs, offline NFC/hardware-token purses (EMV `LCOL`/`UCOL`/`CTTA`/`ATC`/`TC`/`CDA`)
- Multi-persona React SPA, design system, logo SVG, animations *(separate UI/UX thread)*
- Batch payroll (`pain.001`), merchant acquiring, external Ed25519 webhooks, ISO 20022 adapters (`pacs.008`/`pacs.002`/`camt.053`)
- Full KYC/OTP vendor integration, PDF exports, FX trading, loans/credit, `/sandbox/*` time-warp API

---

## 8. Domain Model & Dual-Planet Database Design

- **Mars DB:** [docs/db/schema.sql](db/schema.sql) — **29 tables** across colonies, identity/RBAC, encrypted KYC, beneficiaries, full Chart of Accounts (`ASSET`/`LIABILITY`/`EQUITY`/`REVENUE`/`EXPENSE`), quotes, unified transfer state machine, erasable `transfer_notes`, sequence-ordered immutable `ledger_entries`, `signing_keys`, `earth_settlements`, `conjunction_calendar`, user-scoped `idempotency_keys`, `outbox_events`, `audit_log`, `maker_checker_approvals`, `sanctions_checks`, `aml_alerts`, `disputes`, `reconciliation_runs`/`reconciliation_breaks`, `reserve_attestations`, `daily_account_balances`, `settlement_leg_events`, and `notifications`.
- **Earth Correspondent DB:** [docs/db/earth_correspondent.sql](db/earth_correspondent.sql) — **5 tables** covering custodial reserves, Mars bank vostro liability, gross clearing accounts, immutable `earth_ledger_entries`, `mars_wire_inbox` (deduped `(origin_planet, message_seq)`), `mars_wire_outbox`, and `custodian_reserve_snapshots`.
- **Concurrency & hot-row rule:** Ordered pessimistic `SELECT ... FROM accounts WHERE id = ANY($1) ORDER BY id FOR UPDATE` covering **all** customer and system accounts ([ADR-005](adr/ADR-005-concurrency-and-locking.md)).

---

## 9. API Design

Canonical contract: **[docs/api/openapi.yaml](api/openapi.yaml)** (`2.0.0-design`, OpenAPI 3.0.3, 100% typed responses, `operationId`s, `required` arrays, scoped `security: []`, `ErrorResponse` `$ref`s, cursor envelopes, `Retry-After` / `X-RateLimit-*`).

Key conventions:
- Flat integer minor units (`amountMinor` int64), 8-decimal `fxRate` string, `Currency` enum `[MRS, USD, GBP]`.
- Structured `eta` (`earthUtc`, `marsMsd`, `marsMtc`, `confidence`).
- Mandatory `Idempotency-Key` (user-scoped, ≥30-day TTL, `IN_PROGRESS`/`COMPLETED`, [ADR-006](adr/ADR-006-idempotency-lifecycle.md)).
- Partner DX roadmap: RFC 8594 `Deprecation`/`Sunset` headers for frozen outpost firmware, Ed25519 webhooks, ISO 20022 mapping, and `/sandbox/*` time-warp endpoints ([ADR-012](adr/ADR-012-offline-outpost-phase2.md)).

---

## 10. System Architecture & Module Boundaries

**Mars Modular Monolith** (Java 21 virtual threads, Spring Boot 3, PostgreSQL 16 + JDBC/jOOQ on ledger hot path, Flyway, degradable Redis with fail-closed auth/money rate limiting, bounded HikariCP pool 20–30, `lock_timeout=3s`, `statement_timeout=5s`). Exact package tree & ArchUnit dependency rules in [ADR-002](adr/ADR-002-modular-monolith-boundaries.md).

**Money path (single ACID transaction):**
```text
1. Claim idempotency row (user_id, key) -> IN_PROGRESS (or replay COMPLETED / 409)
2. Validate ownership, KYC tier, quote expiry & sanctions (CREATION)
3. Lock ALL touched account rows (incl. system accounts) sorted by UUID FOR UPDATE
4. Validate status=ACTIVE & balance >= debit (unless allow_negative)
5. Insert transfer (+ optional encrypted transfer_notes), balanced ledger_entries (>=2 legs per currency, deferred trigger checks sum=0), earth_settlements (if M2E/E2M), outbox_events (with trace_id), audit_log (non-PII + mandatory reason)
6. Update cached balances + version, mark idempotency COMPLETED w/ response
7. COMMIT (release row locks)
```

---

## 11. The Earth Link & Bilateral Reconciliation

- **Physics:** `54.6–401M km` → `3m 02s–22m 18s` OWLT; **17.3 dB FSPL swing** (53.2× power); `SEP < ~2°` **uplink moratorium** (~14 sols, ~every 780 days; low-rate telemetry continues; total solar-disk occultation ~1–2 days). Mars orbital relay passes & dust-storm power constraints are documented in [OPERATIONS_AND_ECONOMICS.md §8](OPERATIONS_AND_ECONOMICS.md).
- **Wire protocol:** Ed25519-signed canonical envelope, `message_seq` + `earth_ref` dedupe, 21-day `VERIFY_ONLY` dual-key overlap ([ADR-008](adr/ADR-008-interplanetary-wire-protocol-and-pki.md)).
- **State machine, finality & anti-Sybil priority tiers:** [ADR-009](adr/ADR-009-settlement-finality-and-dlq.md).
- **Gross reconciliation:** Compares Mars `EARTH_CLEARING_OUT`/`IN` separately against Earth correspondent reported balances — never netted. Breaks land in `SUSPENSE` with taxonomy & SLA tracking (`reconciliation_breaks`).

---

## 12. Trust, Security & Compliance

Argon2id + short-lived JWT + rotating refresh families (`family_id` reuse revocation) + account lockout (`423`) + anti-enumeration register (`202`) + fail-closed rate limiting + strict RBAC (`user_roles`) & BOLA ownership checks + four-eyes `maker_checker_approvals` + KMS/HSM Ed25519 signing + PII-free immutable tables & `transfer_notes`/`kyc_profiles` crypto-shredding + `CREATION` & `T0_PRE_DRAIN_RESCREEN` sanctions checks + Outer Space Treaty Art. II/VI/VIII terrestrial anchor model + GDPR Art. 17(3)(b) retention ([ADR-010](adr/ADR-010-privacy-retention-and-compliance.md)).

---

## 13. Observability & Data Architecture

- **Metrics:** Prometheus/Micrometer with strict low-cardinality label allowlist + custom 180s–3,600s interplanetary buckets.
- **Leg events:** `settlement_leg_events` stores captured `distance_km`, `modelled_light_time_ms`, `link_status`, `is_spike`, `trace_id` (raw API metrics are **never** written to Postgres).
- **Analytics isolation:** OLAP, historical `as-of Sol N` reports, `dim_mars_sol` / `dim_earth_date` / `bridge_utc_to_msd` (many-to-many sol↔UTC bridge!), and reserve-proof queries run off a **read replica / CDC export**, never the hot primary ([ADR-011](adr/ADR-011-observability-and-public-status.md), [OPERATIONS_AND_ECONOMICS.md §6](OPERATIONS_AND_ECONOMICS.md)).

---

## 14. Delivery Roadmap (Backend Vertical Slice First)

| Phase | Deliverable | Exit Criteria |
|---|---|---|
| **0 · Foundations** | Spring Boot 3 / Java 21, Docker Compose (2 PG16 DBs + Redis), Flyway (`schema.sql` + `earth_correspondent.sql`), ArchUnit, CI, OTel | Both DBs migrate cleanly; CI lints OpenAPI + builds green |
| **1 · Ledger & Time Core** | `time` (Mars24 + injectable `Clock`), `ledger`, `auth`, `audit`, mint/burn, M2M instant, idempotency | 10 `jqwik` properties pass; deadlock & TOCTOU tests pass |
| **2 · Interplanetary Settlement** | `settlement` worker (`SKIP LOCKED`, leases, DLQ, anti-starvation), Ed25519 + dual-key, Earth correspondent simulator, `conjunction_calendar`, T+0 rescreen | M2E & E2M settle causally; 14-sol moratorium queues & drains cleanly |
| **3 · Recon, Status & Proof** | Bilateral gross reconciliation, `reserve_attestations`, `/status`, Grafana JSON, alerts, `k6` conjunction-drain | Recorded p50/p95/p99, clean recon certificate, 1-command demo `README.md` |
| **4 · UI/UX Track (separate)** | Design system, WCAG fixes, SVG logo, minimal journey + `/status` UI via generated OpenAPI client | Passed a11y + Playwright E2E |
| **5 · Phase-2 Extensions** | Cards, NFC/hardware-token offline purses (EMV/mTLS), batch payroll, webhooks, ISO 20022, sandbox time-warp | Per [ADR-012](adr/ADR-012-offline-outpost-phase2.md) |

---

## 15. Risks & Early Resolutions

| Risk | Resolution |
|---|---|
| `ARS`/`₳` live ISO 4217 & crypto collision | Non-ISO 4217 `MRS` + ASCII `MRS 150.00` ([ADR-001](adr/ADR-001-currency-mrs.md)) |
| Unbalanced minting / negative asset balances | Full balance-sheet CoA, `normal_side`, deferred trigger ([ADR-004](adr/ADR-004-ledger-chart-of-accounts.md)) |
| Netted clearing hides gross exposure | Separate `EARTH_CLEARING_OUT` & `EARTH_CLEARING_IN` |
| Hot-row deadlocks / optimistic retry storms | Sorted `FOR UPDATE` across ALL touched rows + sharding trigger ([ADR-005](adr/ADR-005-concurrency-and-locking.md)) |
| 14-sol blackout breaks idempotency / keys / sanctions | ≥30d TTL, ≥21d `VERIFY_ONLY` key overlap, `T0_PRE_DRAIN_RESCREEN` |
| Priority-queue starvation or Sybil smurfing | Verified tiers (`10/20/30/50`) + weighted round-robin drain ([ADR-009](adr/ADR-009-settlement-finality-and-dlq.md)) |
| PII trapped in immutable audit/ledger | Separate erasable `transfer_notes` + encrypted `kyc_profiles` + Art. 17(3)(b) ([ADR-010](adr/ADR-010-privacy-retention-and-compliance.md)) |
| Solo scope trap | Cards/ATM/SPA cut cleanly from v1 ([ADR-012](adr/ADR-012-offline-outpost-phase2.md)) |

---

## 16. Glossary

**Ares (`MRS`)** non-ISO 4217 private Martian currency (`1 MRS = 100 cents`) · **Sol** mean Martian solar day (`88,775.244 s` = `24h 39m 35.244s`) · **MTC** Mars Coordinated Time referenced to Airy-0 (`0.0°E`, Sinus Meridiani; Allison & McEwen 2000) · **MSD** Mars Sol Date continuous sol count · **LMST** local mean solar time (`MTC + east_lon_deg/15`) · **SEP angle** Sun–Earth–Mars elongation driving solar conjunction uplink moratorium (`< ~2°`) · **OWLT** one-way light time (`3m 02s–22m 18s`) · **FSPL** Free-Space Path Loss (`17.3 dB` swing across Mars orbit) · **Nostro** BoM's asset held at correspondent (`EARTH_NOSTRO_USD`) · **Vostro** correspondent's liability held for BoM (`BANK_OF_MARS_VOSTRO_USD`) · **Currency board** fully reserved bilateral peg regime with convertibility undertakings · **Maker-checker** four-eyes dual control requiring `checker_id != maker_id` · **SEU** radiation-induced single-event upset (bit flip).
