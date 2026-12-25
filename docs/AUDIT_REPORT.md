# Bank of Mars — Baseline 26-Perspective Audit Report

**Audit Date:** 2026-12-24  
**Audited Baseline Commit:** `82f0e91` (`master`, pre-fix state — original files recoverable via `git show 82f0e91:<path>`)  
**Audited Scope:** Pre-implementation design pack only (`docs/BANK_OF_MARS_BRAINSTORM.md`, `docs/BANK_OF_MARS_PRODUCT_DESIGN.md`, `docs/docs/decisions.md`, `docs/api/openapi.yaml`, `docs/db/schema.sql`, `docs/branding/logo.png`). Zero app code, README, CI, tests, Docker Compose, or wireframes existed at audit time.

> **How to use this document:**
> - **All 26 perspectives** (21 requested + 5 bonus) are preserved here with raw vs. calibrated **1–10** scores, verified evidence, flaws, and "to reach 8/10+" checklists.
> - **Non-UI/UX design issues** are being resolved across `README.md`, `docs/PRODUCT_DESIGN.md`, `docs/OPERATIONS_AND_ECONOMICS.md`, `docs/TEST_STRATEGY.md`, `docs/adr/`, `docs/db/`, and `docs/api/openapi.yaml`.
> - **UI / UX / Branding / Motion / Accessibility visual items** are intentionally untouched and consolidated in [Section 7 — UI/UX Handoff](#uiux-handoff) for a dedicated conversation thread.

---

## 1. Scoring Rubric (Brutal Honesty)

| Score | Meaning |
|---|---|
| `1–2` | Absent, placeholder, or fundamentally broken |
| `3–4` | Surface-level; major gaps, contradictions, or factual errors |
| `5–6` | Competent draft; solid concepts, incomplete rigor or unvalidated |
| `7–8` | Strong, concrete, internally consistent, production-grade spec |
| `9–10` | Exceptional; proven in shipped artifacts, benchmarks, or real users |

---

## 2. Master Calibrated Scorecard

**21 Requested Perspectives:** Raw mean **`3.10 / 10`** → Calibrated mean **`2.71 / 10`** *(9 downgrades by verifier where polished prose masked broken artifacts or parity gaps; 12 held).*

| # | Perspective | Raw | Cal. | Status After Design Pass | Primary Verdict |
|---|---|---:|---:|---|---|
| 1 | Product Designer | 5 | **4** | Partial *(non-UI fixed; research/wireframes deferred)* | Strong framing & principles, zero research/KPIs/pricing/wireframes, Sol-vs-Ares drift |
| 2 | UI Perspective | 3 | **2** | **UI/UX Thread** | 9 raw hexes (most fail AA), 3 font names; zero screens, scales, or semantic tokens |
| 3 | UX Perspective | 4 | **4** | **UI/UX Thread** *(API quote/states fixed)* | Strong journey metaphor; missing flows, error/DEAD_LETTER states, undo/CoP, dual-clock UX |
| 4 | Art Designer (`logo.png`) | 4 | **4** | **UI/UX Thread** | Solid hero concept, but AI artifacts, dirty alpha, hex drift, unreadable at 16px |
| 5 | Senior Animator | 2 | **2** | **UI/UX Thread** | 6 one-liners; zero durations/easings/prototypes; perf rule contradicts effects |
| 6 | Story Builder | 5 | **4** | **Design Fixed** | Memorable hook; baseline had 6 math/astronomy/causality errors in flagship story |
| 7 | Major Stakeholders | 4 | **3** | **Design Fixed** *(MVP honestly scoped)* | 3 of 6 baseline personas were token rows; Earth→Mars couldn't persist in SQL |
| 8 | PM / Business Model & Incentives | 2 | **2** | **Design Fixed** | \$0 stated revenue (no NIM), unaddressed conjunction float, gameable priority queue |
| 9 | Senior Architect | 4 | **4** | **Design Fixed** *(code pending P1)* | Sound macro shape; lacked module map, dual-async ownership, Earth schema, 7 ADRs |
| 10 | Backend Developer | 3 | **2** | **Design Fixed** *(code pending P1)* | Zero code; JWT on `/login`, 19/26 untyped ops, dead `Error`, 9 missing routes, drift |
| 11 | Frontend Developer | 2 | **2** | **API Unblocked; UI/UX Thread + P3** | Zero code/FE spec; broken OpenAPI broke typed codegen; no offline/clock/kiosk spec |
| 12 | DB Designer (`schema.sql`) | 3 | **3** | **Design Fixed** *(run PG16 check w/ Docker)* | 3 fatal PG16 errors; missing `sequence`, `RESERVE`, `note`, indexes, constraints |
| 13 | Data / Analytics & Reporting | 2 | **2** | **Design Fixed (architecture)** | Zero OLAP/CDC/bitemporal/reserve-proof design; promoted OLTP query anti-pattern |
| 14 | Security & Fraud (Red Team) | 3 | **2** | **Design Fixed** *(impl pending P1)* | Double-spend schema, symmetric HMAC, BOLA, no maker-checker, PII trapped in logs |
| 15 | Treasury / Finance / CFO | 3 | **2** | **Design Fixed** | Couldn't mint ₳1 in double-entry; wrong global `CR−DR`; GBP/USD gap; \$0 P&L |
| 16 | SRE / Production Operations | 3 | **3** | **Design Fixed** *(infra pending P1–P2)* | Good vocabulary; zero capacity math, leases, DR/PITR, error budgets, or runbooks |
| 17 | QA / Adversarial Test | 2 | **2** | **Design Fixed** *(tests pending P2)* | Zero tests/CI/matrix; baseline `jqwik` `sum=0` rule contradicted missing issuance |
| 18 | Hiring Manager / Interviewer | 2 | **2** | **Hygiene Fixed** *(code pending P1–P2)* | Stray `分布式`, LLM transcript, no README, zero code — career risk if sent raw |
| 19 | Scientist | 3 | **2** | **Design Fixed** | 8 factual errors (Airy-0, offsets, 2024 MTC, 2025/2029 ephemeris, dust/RF, SEU) |
| 20 | Physicist | 3 | **3** | **Design Fixed** | Bounds right; `214M km`, MSD, sidereal/solar, `100,000×` GR drift, FSPL wrong |
| 21 | Veteran Banker | 3 | **3** | **Design Fixed** | Broken `CR−DR`, single-leg settle, nostro netting, HKD gaps, ISO/EMV/AML gaps |
| B1 | Human Factors / A11y / i18n | 3 | **2** | **Ticker Fixed; Visuals → UI/UX Thread** | Light/sand AA failures, CVD collapse, `ARS`/`₳` collision, unverified glyphs, no i18n |
| B2 | CX & Dispute Ops | 2 | **2** | **Design Fixed** | Zero break-glass, wrong-recipient recall, lockouts, chargeback clocks, or estate plan |
| B3 | Partner / External DX | 2 | **2** | **Design Fixed (spec)** | Zero webhooks, ISO 20022 mapping, batch payroll API, firmware versioning, sandbox |
| B4 | Legal, Standards & Cross-Jurisdiction | 2 | **2** | **Design Fixed** | `ARS`/`₳` Argentina collision; zero OST, finality, licensing, or GDPR Art. 17(3)(b) |
| B5 | Repo Onboarding / Hygiene | 2 | **2** | **Fixed** | No README/`.gitignore`/`LICENSE`, `docs/docs/`, 96 KB divergent docs |

---

## 3. Baseline Findings by Domain

### A. Design, Visual Craft & Motion

#### 1. Product Designer — Raw `5` → Calibrated **`4/10`**
- **Strengths:** Human two-sided model (Earth family + colonist), 8 principles (P1–P8), full-reserve honesty (P7), predictable conjunction turned into a T−30d planning feature, offline ATM reframing.
- **Flaws:** Zero user research/JTBD interviews, zero product KPIs/funnels (only infra SLOs), zero wireframes/service blueprints/IA, zero pricing/fee model despite `FEE_INCOME`, GBP-vs-USD rail confusion (`GB-****-1234` with `fxRate: "1.000000"` on a `1:1 USD` peg), Sol/`MCR` vs Ares/`ARS` drift across docs.
- **To reach 8/10+:** One canonical spec *(done)*, unit economics & dispute policies *(done)*, user research evidence, measurable product KPIs, and service blueprint *(partially done; visual blueprint → UI/UX thread)*.

#### 2. UI Perspective — Raw `3` → Calibrated **`2/10`** *(UI/UX Thread)*
- **Strengths:** Clear aesthetic lane (navy/rust/teal, Space Grotesk tabular numerals + Inter + JetBrains Mono).
- **Flaws:** Only 9 raw hexes, 3 font names, and 4 surface bullets — zero screens, wireframes, Figma, grids, spacing/radii/elevation/type scales, icon specs, breakpoints, interactive states, dark/light semantic tokens, or Recharts data-viz rules. Claims `"brand rust is decorative"` while assigning `#C1440E` to CTAs; labels `#D9C5B0` Regolith Sand `"Cards on dark surfaces"` where every accent/status fails AA.
- **To reach 8/10+:** Full Figma/CSS design system, semantic light/dark tokens with passing contrast per surface, scales, responsive mocks, component state sheet, and data-viz spec.

#### 3. UX Perspective — **`4/10`** *(UI/UX Thread; API blockers fixed)*
- **Strengths:** Parcel-tracking mental model, pre-click cut-off warnings, T−30d planning, unauthenticated `/status`.
- **Flaws:** Zero flow diagrams, empty/error/offline/KYC-reject/`DEAD_LETTER` remediation states, Confirmation of Payee, or undo/cancel grace window (unused 13-min pre-departure gap). Dual-clock overload (`LMST`/`MTC`/`MSD`/`sol`/`GMT`/`BST`). Missing API support at baseline (no pre-confirm quote/cut-off endpoint, missing `residence` on register, omitted `RETRYING`, missing `queuePosition`/`eta.confidence`).
- **To reach 8/10+:** Full flow & state matrices, quote endpoint *(fixed in OpenAPI)*, cancel-before-departure UX, progressive dual-clock disclosure, moderated usability tests (Earth parents reading dual clocks).

#### 4. Art Designer (`docs/branding/logo.png`) — **`4/10`** *(UI/UX Thread)*
- **Measured properties:** `1254×1254` `Format32bppArgb` PNG (`730,933 B`). Zero SVG/vector master, monochrome mark, light-mode variant, or wordmark.
  - Emblem bbox (`A > 128`): `(227,175)–(1025,1043)` = **`44.0%`** canvas coverage (**`56.0%`** wasted transparent padding; asymmetric vertical margins `T=175`, `B=210`).
  - Dirty alpha noise: **`0.30%`** pixels carry `A=1..10` (corner `(0,0)` is `(0,0,0,1)`) — typical AI background-removal export.
  - Sampled means vs. spec tokens: navy `#070F29` vs `#0B1026` (`1.01:1`, crest vanishes on dark headers); rust `#C74603` vs `#C1440E` (drops Paper `#F7F3EE` contrast to **`4.41:1` FAIL**); teal `#30B8B2` vs `#2EC4B6` (`2.00:1` against `#C74603`, chromostereopsis); white `#FCFAF6` vs `#F7F3EE`.
- **Visual flaws:** Unreadable mush at **16px** (flutes smear, teal orbit vanishes, rust rim shrinks to ~0.15–0.22px); crude at **32px**; legible at **64–96px+**. AI artifacts: jagged black diagonal slash near orbit, flat cow-print craters, broken teal orbit terminating flat inside left `M` diagonal, L/R asymmetry (`29.06` mean RGB diff/px), zero knockout buffer where Mars meets `M` vertex. Calls a pointed heater shield a `"shield-coin emblem"`.
- **To reach 8/10+:** Rebuild as clean geometric SVG on exact passing hexes, remove slash/blobs, fix orbit wrap & knockout buffer, add simplified 16/32px favicon glyph, light/dark/monochrome variants, and wordmark lockups.

#### 5. Senior Animator — **`2/10`** *(UI/UX Thread)*
- **Strengths:** Signature concept (light crossing Mars→Earth arc, closing sun-ring).
- **Flaws:** Six 1-line blurbs. Zero duration tokens (only vague `"under 300 ms"`), zero easing/spring physics, zero time-scale mapping (44 min / 14 days → animation?), zero loading/error/`RETRYING`/`409`/`DEAD_LETTER`/ATM/reversal motion, zero prototypes. **Perf contradiction:** claims `"transform/opacity only"` while prescribing color shift (`"Teal turns amber"`), backdrop blur (`"frost overlay"`), and stroke/clip-path closing ring. No per-moment `prefers-reduced-motion` table.
- **To reach 8/10+:** Motion token spec, per-state transition table, GPU-only recipes, reduced-motion fallback matrix, interactive prototype.

#### B1. Bonus — Human Factors, Accessibility & i18n — Raw `3` → Calibrated **`2/10`** *(Ticker fixed; visuals → UI/UX Thread)*
- **Verified WCAG 2.1 contrast ratios:**
  - **On Space Navy `#0B1026`:** `mars-rust #C1440E` **`3.67:1`** (AA-lg only); **`alert-red #D64545` `4.30:1` (FAIL normal error text)**; `olympus-orange` `5.32:1` (AA); `phobos-teal` `8.68:1` (AAA); `deimos-amber` `9.17:1` (AAA); `regolith-sand` `11.25:1` (AAA); `paper` `17.03:1` (AAA).
  - **On Paper `#F7F3EE`:** **Every status fails AA text** — `phobos-teal` **`1.96:1`**, `deimos-amber` **`1.86:1`**, `regolith-sand` **`1.51:1`**, `olympus-orange` **`3.20:1`**, `alert-red` **`3.96:1`**, logo rust `#C74603` **`4.41:1`**; `mars-rust` `4.64:1`; `ink` `15.44:1`.
  - **On Regolith Sand `#D9C5B0`:** `teal` **`1.30:1`**, `amber` **`1.23:1`**, `paper` **`1.51:1`**, `white` **`1.67:1`**, `orange` **`2.12:1`**, `red` **`2.62:1`**, `rust` **`3.06:1`** — only `space-navy` (`11.25:1`) and `ink` (`10.21:1`) pass.
  - **CTAs:** `#FFFFFF` on `#C1440E` = `5.12:1` (AA); `#FFFFFF`/`#F7F3EE` on `#E65C2E` = **`3.54:1` / `3.20:1` (FAIL)**.
- **CVD simulation (Viénot 1999):** Teal→Amber blackout shift is **isoluminant (`1.06:1`)** (deut `1.21:1`, prot `1.19:1`, trit `1.03:1`); Rust vs Alert Red collapses across all vision types (Oklab ΔE `0.046–0.064`). Zero redundant icon/shape/text encoding.
- **Currency glyph & i18n:** Baseline `ARS`/`₳` collided with Argentine Peso/Austral/Cardano (`U+20B3` announced as `"austral sign"` by screen readers; `Space Grotesk` coverage unverified). UK/US English mix (`colour`/`DRIVER_LICENCE` vs `cents`/`USD`), zero RTL/`Intl`, zero EVA/gloved touch targets (`≥56px`), decorative dust particles & frost blur hurt dusty-visor readability.

---

### B. Narrative, Stakeholders, Business & CX

#### 6. Story Builder — Raw `5` → Calibrated **`4/10`**
- **Baseline flaws:** Flagship Maya/Tobi story contained 6 fatal errors: `214M km ≠ 14m 11s` (real `11m 53.8s`); dropped 37-min offset; quoted `~18:19` vs arrived `18:09`; `17:41→18:26` = 45 min not 44; post-cut-off *"values next sol, arrives ~19:19"* added +1h not +1 sol; `MSD 20,412` = 1931-06-02 (not 2026-12-24 = `MSD 54,382`); **causality violations** (`EARTH_RECEIVED` pushed to Mars at `18:12` when ack just left Earth; Tobi tracking incoming 9 min before radio arrival); false **14 Oct 2029** conjunction; `BST` in December vs `GMT`; pitch Earth→Mars vs demo Mars→Earth; past-tense `"I built"` with zero code.
- **Fixed in v2:** Regenerated canonical **Earth→Mars** worked example on `2026-12-24T17:04:00Z` (`146.46M km`, OWLT `8m 09s`, `MSD 54,382`, `MTC 04:11:58`, `Gale LMST 13:21:44`, `SETTLED` at `17:31:48Z` = 27.8 Earth min) + causal honesty + failure/dispute vignette.

#### 7. Major Stakeholders — Raw `4` → Calibrated **`3/10`**
- Baseline persona scores: Colonist `6/10` · Earth Family `4/10` (schema-broken) · Earth Employer `2/10` (token) · Mars Business `2/10` (token) · Colony Ops `5/10` (partial) · Auditor/Regulator `2/10` (token). Missing: Earth correspondent bank, card network, DSN operator, habitat authority, tax authorities.
- **Fixed in v2:** Honest v1 vs Phase-2 scoping; added `funding_instruments`, `note`, `users.role`, `AUDITOR` role, `RESERVE`/`ISSUANCE`, `ledger_entries.sequence`, `reconciliation_runs`, scoped tracking token, `reason` fields, and `earth_correspondent.sql`.

#### 8. PM / Business Model & Incentives — **`2/10`**
- Baseline had zero business-sense discussion of pricing, reserve yield, conjunction float, CAC/LTV, retention, North Star KPIs, or switching moat (`margin`/`float`/`retention` appeared only in unrelated technical/legal contexts). Contradictory priority queue (`payroll+family` vs `family before bulk payroll`) with zero anti-Sybil guard.
- **Fixed in v2:** [OPERATIONS_AND_ECONOMICS.md](OPERATIONS_AND_ECONOMICS.md) adds revenue model (reserve yield + FX spread + remittance fees + payroll SaaS), conjunction-float ownership policy, anti-Sybil priority tiers (medical/life-support → payroll → family → commercial), North Star KPIs, switching moat, and disciplined v1 MVP cut.

#### B2. Bonus — CX & Dispute Operations — **`2/10`**
- Baseline had zero business/CX design for break-glass during conjunction, wrong-recipient recall, account recovery/lockouts, dispute/chargeback clocks, or estate/death handling.
- **Fixed in v2:** Documented in `OPERATIONS_AND_ECONOMICS.md` (Mars-local dual-custody break-glass quorum, confirmation-of-payee + pre-dispatch cancel window, formal dispute/clock-pause state machine, offline recovery, beneficiary/estate freeze schema plan).

---

### C. Architecture, Backend, Frontend, DB & Data

#### 9. Senior Architect — **`4/10`**
- **Baseline flaws:** Phantom module boundaries (no package tree for ArchUnit); concurrency contradiction (ordered row locks vs optimistic `version`, locking only `from`/`to` and omitting hot system rows); uncoordinated dual async tables (`outbox_events` vs `earth_settlements`, no leases/max attempts); single schema despite claiming 2-planet ACID DBs; shallow CAP framing; 7 missing ADRs; double-nested `docs/docs/decisions.md`.
- **Fixed in v2:** Package tree + ArchUnit ruleset in `PRODUCT_DESIGN.md`; 12 full ADRs in `docs/adr/`; resolved locking strategy + hot-row sharding path; single ownership between `outbox_events` and `earth_settlements` + `SKIP LOCKED` leases; companion `docs/db/earth_correspondent.sql` + Mars↔Earth wire envelope.

#### 10. Backend Developer — Raw `3` → Calibrated **`2/10`**
- **Baseline `openapi.yaml` defects (23 paths / 26 ops):** 19/26 ops lacked response schemas; `operationId`=0; `Error` `$ref`=0; `required` only at `L328`; global `bearerAuth` leaked onto `/register` & `/login`; `/atm/withdrawals*` inherited short-lived JWT and lacked `Idempotency-Key`; zero `400/401/403/404/429/500/503`; 9 promised endpoints missing; no `refreshToken`, `cursor`/`limit`, or `reason` bodies; idempotency lacked `IN_PROGRESS` state, user-scoping, and ≥30d TTL; 3 conflicting state enums; doc/schema/API drift (nested vs flat money, `tr_01` vs UUID, 6dp vs 8dp FX).
- **Fixed in v2:** Rebuilt `docs/api/openapi.yaml` cleanly for v1 MVP with full schemas, `operationId`s, `required` arrays, `security: []` on public routes, `Error` `$ref`s, `4xx/5xx`, cursor envelope, quote/cut-off endpoint, `refreshToken`, `reason` bodies, unified state machine, flat money & consistent UUID/8dp FX, and explicit Phase-2 roadmap notes.

#### B3. Bonus — Partner / External DX — **`2/10`**
- Zero webhooks, ISO 20022 mapping, batch payroll API, versioning/`Sunset` policy, or sandbox/time-warp API.
- **Fixed in v2 (spec):** Documented webhook event catalog + Ed25519 delivery signatures, ISO 20022 mapping (`pacs.008`, `pacs.002`, `camt.053`, `pain.001`), batch payroll contract design, `Sunset`/`Deprecation` versioning policy, and `/sandbox/*` time-warp spec in `PRODUCT_DESIGN.md` & `OPERATIONS_AND_ECONOMICS.md`.

#### 11. Frontend Developer — **`2/10`** *(API unblocked; FE build → UI/UX Thread & P3)*
- Zero React/TS code, broken OpenAPI codegen (73% untyped), zero offline-first/IndexedDB/persisted-idempotency spec, zero optimistic vs authoritative rules, zero RTT clock calibration, zero kiosk wipe/security spec, zero TanStack Query/SSE/polling spec.
- **Partially unblocked:** `openapi.yaml` is now 100% typed for codegen (`operationId`, `required`, schemas). Frontend implementation & visual spec remain deferred to the UI/UX thread / P3.

#### 12. DB Designer (`schema.sql`) — **`3/10`**
- **Baseline fatal PG16 errors:** Missing `citext` extension (`S:5,10`); forward FKs `offline_quotas.card_id`/`atm_withdrawals.card_id -> cards(id)` (`S:128,137` before `S:162`).
- **Baseline defects:** Missing `ledger_entries.sequence`, `journal_id`, `msd_value_date`, immutability trigger/`REVOKE`, deferred `sum=0` trigger, composite currency FK; `transfers.from_account_id NOT NULL` broke `EARTH_TO_MARS`, missing `from_funding_instrument_id`, `note`, `UNIQUE(reversal_of)`, secondary indexes; missing `RESERVE`/`ISSUANCE`/`VAULT_CASH`; missing `users.role`; broken `idx_outbox_unpublished` (`S:206`); `idx_earth_worker` lacked `priority` (`S:104`); stale `-- 500.00 Sols` (`S:170`); missing `updated_at` triggers, UUIDv4 bloat, zero partitioning, ~13 missing tables.
- **Fixed in v2:** Rewrote `docs/db/schema.sql` (plus companion `docs/db/earth_correspondent.sql`) fixing every single defect for the v1 scope, with Phase-2 extensions documented cleanly.

#### 13. Data / Analytics & Reporting Engineer — **`2/10`**
- Baseline celebrated querying `latency_metrics` in hot OLTP PG16; zero read replica/CDC/OLAP isolation, zero bitemporal late-arrival handling, zero `daily_account_balances` / `dim_mars_sol` / `bridge_utc_to_msd`, mixed grains in `latency_metrics`, missing `distance_km`/`modelled_light_time_ms` context, zero reserve-proof or regulatory export schemas.
- **Fixed in v2 (architecture):** Read-replica/CDC/warehouse isolation, bitemporal offline adjustment policy, `daily_account_balances` & `settlement_leg_events` (split from Prometheus raw API), dual-calendar bridge model, and conjunction-aware reserve-proof certificate schema.

---

### D. Security, Treasury & Legal

#### 14. Security & Fraud (Red Team) — Raw `3` → Calibrated **`2/10`**
- Baseline flaws: multi-ATM offline double-spend (`UNIQUE(card_id, sol_date)`), symmetric **HMAC** (`B:221`) instead of asymmetric PKI, forged/replayed `signed_payload`, JWT on `/login` & offline ATM, missing `refresh_tokens` & `user_roles`, BOLA/IDOR, single-actor admin overrides, PII trapped in immutable `memo`/`note`/`audit_log`/`outbox`, zero HSM/KMS/dual-key overlap, no login/PIN lockout, fail-open Redis rate limit, user enumeration (`409` on register), T−24h AML evasion, global idempotency key oracle, zero TLS 1.3/CCSDS SDLS/BPSec.
- **Fixed in v2 (design):** Full STRIDE threat summary, Ed25519 + dual-key 14-day rotation ADR, `user_roles` + `refresh_tokens` + `maker_checker_approvals` + `aml_alerts`/`sanctions_checks` tables, user-scoped idempotency, PII-free immutable tables + crypto-shredding/DEK boundary, fail-closed rate limit, anti-enumeration registration design, and Phase-2 EMV/ATC/terminal mTLS spec.

#### 15. Treasury / Finance / CFO — Raw `3` → Calibrated **`2/10`**
- Baseline couldn't mint ₳1 (`RESERVE`/`ISSUANCE`/`EQUITY` missing), used global `CR−DR` (making assets negative), dropped credit leg (`B:227`), mismatched UK GBP vs `ARS/USD`, omitted fee schedule/rounding/quote-lock/reserve yield/conjunction float/custody/reconciliation break tables/double-reversal guard/overdraft `BAD_DEBT`/\$0 revenue model.
- **Fixed in v2:** Explicit `ASSET/LIABILITY/EQUITY/REVENUE/EXPENSE` normal-balance Chart of Accounts, full T-account journal entries for every flow (mint, burn, M2M, M2E, E2M, fee, reversal, suspense break, write-off), separate `EARTH_CLEARING_OUT`/`IN` (never netted!), `GBP↔USD↔MRS` leg, `reconciliation_runs`/`reconciliation_breaks`/`reserve_attestations` tables, `UNIQUE(reversal_of)`, and P&L / unit economics sheet.

#### B4. Bonus — Legal, Standards & Cross-Jurisdiction — **`2/10`**
- Baseline `ARS` = live ISO 4217 Argentine Peso (`032`); `₳` (`U+20B3`) = Argentine Austral / Cardano `ADA`; invalid ISO 13616 IBAN; undefined settlement finality; zero Outer Space Treaty (Art. II/VI/VIII), licensing (FCA/FinCEN/MiCA), T+0 sanctions re-screening, FATF Travel Rule, tax/CRS, estate probate, or GDPR Art. 17(3)(b).
- **Fixed in v2:** Replaced `ARS`/`₳` with explicitly non-ISO 4217 private ticker **`MRS`** (ASCII-safe; noting ISO 4217 only reserves `XTS`/`XXX`), internal clearing account format clearly separated from ISO 13616 IBAN, OST Art. II/VI/VIII + Earth anchor licensing model, settlement finality rule, T+0 sanctions re-screening, Travel Rule fields, and GDPR Art. 17(3)(b) + Ch. V retention schedule.

---

### E. Science, Physics & Banking

#### 19. Scientist — Raw `3` → Calibrated **`2/10`**
- Baseline 8 errors: Airy-0 placed in Gale Crater (actually **Sinus Meridiani**, 0.0°E, Mariner 9, 1969 — Gale is ~137.4–137.8°E, +9h 10–11m); Hellas offset 25 min instead of ~4h 29m (`70.5°E`); Olympus altitude ignored; MTC attributed to "2024 paper" instead of **Allison & McEwen (2000)**; wrong 2025 closest approach (`12 Jan 2025, 0.642 AU`); non-existent **2029 conjunction** (real: `9 Jan 2026`, `20–21 Mar 2028`, `~25 May 2030`); dust blamed for RF attenuation (kills solar power & optical, `<0.01 dB` X-band); 40 km rover LOS needs `236 m` mast (no orbital relay windows); zero SEU/radiation protection; paper cash ATMs vs NFC tokens; orbital eccentricity (`e=0.0934`) omitted.
- **Fixed in v2:** Every factual error corrected in `PRODUCT_DESIGN.md`, `ADR-007`, and `OPERATIONS_AND_ECONOMICS.md`.

#### 20. Physicist — **`3/10`**
- Baseline accurate bounds (`3m 03.5s`/`22m 17.6s`, `~780 d`) vs errors: `214M km = 11m 53.8s` (not `14m 11s`), `2026-12-24 = 146.46M km (8m 08.5s)`, `MSD 20,412 = 1931` (not `54,382`), sidereal `24h 37m` vs solar `24h 39m 35.244s` (`39.59 min/sol` → noon `18.2 sols`, 15:00 `22.7 sols`, 24h wrap `36.4 sols`), Earth-min vs Mars-min mix, `100,000×` GR drift contradiction (`ns` vs NIST Ashby & Patla 2025 **`+477 ± 226 µs/day`**), misframed relativity of simultaneity (missing `TCB/TDB` vs `TT/UTC` + ~250 µs Shapiro delay), binary blackout vs SEP<2° uplink moratorium, missing `17.3 dB` FSPL swing & DSN scheduling.
- **Fixed in v2:** All numbers verified by Python ephemeris script and updated consistently across all docs.

#### 21. Veteran Banker — **`3/10`**
- Baseline sound instincts vs errors: global `CR−DR`, missing asset/equity/expense accounts, single-leg settlement, mislabelled nostro netting outbound+inbound in one `EARTH_CLEARING`, incomplete HKD currency-board mechanics (CU bands, 2-way burn, >100% buffer, T-bill duration, 14-day arbitrage break), attestation ≠ external audit, missing finality/Herstatt/bank-run plan, missing ISO 20022/bank holidays, toy EMV offline model, missing FATF Travel Rule & stale sanctions policy, `ARS`/`₳`/non-mod-97 IBAN.
- **Fixed in v2:** Full bank-accounting model, gross clearing separation, HKD-accurate currency-board mechanics, external audit vs attestation, finality/Herstatt/run-gate rules, ISO 20022 mapping, and Phase-2 EMV chip spec (`ADR-012`).

---

### F. SRE, QA, Hiring Manager & Repo Onboarding

#### 22. SRE / Production Ops — **`3/10`**
- Baseline lacked error budgets (`"every sol"` = 100% SLO vs `"99.9%"`), worker leases, `max_attempts`, partial composite worker index, anti-starvation cap, capacity math, Redis fail-open/closed policy, HikariCP/PgBouncer sizing, Mars-local DR/PITR, terminal clock-skew bounds, expand-and-contract migration rules, executable runbooks, `SIGTERM` drain, Prometheus cardinality allowlist, and CI/CD.
- **Fixed in v2 (design):** Full capacity sheet (`1k`/`50k` pax, `10 TPS`, `1,000 TPS` across **14 sols** = 1,242,853 s), window-based SLOs & error budgets, lease/DLQ/anti-starvation schema, DR/PITR, HikariCP/Redis policies, cardinality allowlist, and executable conjunction/DLQ/recon runbooks.

#### 23. QA / Adversarial Test — **`2/10`**
- Baseline named tools with zero test matrix, crash/TOCTOU/deadlock/ack/boundary/skew tests, virtual `Clock` design, or consistent `jqwik` properties.
- **Fixed in v2 (spec):** [TEST_STRATEGY.md](TEST_STRATEGY.md) defines the 10 mathematically consistent `jqwik` properties (with `RESERVE`/`ISSUANCE`), crash/TOCTOU/deadlock/duplicate-ack/T−1m blackout/skew matrix, golden Mars24 vectors, Schemathesis contract gate, and `k6` conjunction-drain plan.

#### 24. Hiring Manager / Interviewer — **`2/10`** *(borderline `1/10` raw)*
- Baseline had stray `分布式` (`BRAINSTORM.md:359`), `publishedorizons` (`:369`), raw LLM coaching transcript, past-tense `"I built"`, no README, zero code, and a 4–6 month solo scope trap.
- **Fixed in v2 (hygiene/scope):** Removed `BRAINSTORM.md` from `main`, added crisp root `README.md`, honest design-stage status, and ruthless v1 vertical-slice cut (no cards/ATMs/full SPA in v1). *(Next real jump to `8/10` requires building P1–P2 working code + tests + measured benchmarks.)*

#### B5. Bonus — Repo Onboarding / Hygiene — **`2/10`**
- **Fixed in v2:** Added root `README.md`, `.gitignore`, `LICENSE`, flattened `docs/docs/decisions.md` → `docs/adr/`, removed duplicate 96 KB doc divergence, fixed all relative paths.

---

## 4. Additional Perspectives Still Lightly Noted
1. **AI/ML & Risk Explainability** — adverse-action reasons & 14-day model drift (noted in `OPERATIONS_AND_ECONOMICS.md`).
2. **Open-Source / IP & Supply-Chain Hygiene** — `LICENSE` added; SBOM, signed releases & trademark clearance noted for Phase 0+.
3. **Habitat Energy / Datacenter Power Budget** — dust-storm solar drop powering Mars nodes (noted in `OPERATIONS_AND_ECONOMICS.md`).
4. **Org BCP Tabletop** — key-person loss / solar-flare multi-node loss (noted in `OPERATIONS_AND_ECONOMICS.md`).
5. **Deep Multi-Agency Localization** — ESA/CNSA/ISRO/JAXA multi-script KYC names & calendars (deferred to UI/UX + Phase 2).

---

## 5. Cross-Cutting Root Causes (Baseline)
1. Unreviewed LLM coaching prose committed as canon (`分布式`, `publishedorizons`, `"I built"`, 96 KB divergent docs).
2. Zero machine-verified feedback loop (SQL, OpenAPI, astronomy/light-time math, WCAG contrast, logo never executed/linted).
3. Root currency/accounting defect (`ARS`/`₳` collision + missing `RESERVE`/`ISSUANCE`/gross `OUT`/`IN`).
4. 14-day conjunction treated as narrative flavor rather than engineering driver.
5. Dual-clock & causality confusion (`LMST`/`MTC`/`MSD`/`GMT`/`BST`, missing `sequence`, FTL pushes).
6. Solo scope trap + missing repo hygiene.

---

## 6. Inter-Auditor Notes
- **Debit vs. Credit sign convention:** DB Designer (#15) initially praised the baseline `Σcredits − Σdebits` formula; Security/CFO (#13) and Banker (#16) caught that it breaks debit-normal asset accounts. **Resolved in v2** via explicit `normal_side` (`DEBIT`/`CREDIT`) per account class.
- **Build-vs-Cut audience split:** Hiring Manager optimizes for a tight backend vertical slice; Design/UI optimizes for complete Figma/motion artifacts. Keep the UI/UX thread separate and scope visual build to match your target role.
- **Drift-to-mid-afternoon math:** `39.59 min/sol` → `12:00` noon in **`18.19 sols`**, `15:00` mid-afternoon in **`22.73 sols`**, full `24h` wrap in **`36.38 sols`**.

---

<a id="uiux-handoff"></a>
## 7. Dedicated UI/UX Handoff (Copy Into Your Separate UI/UX Thread)

Everything below was **intentionally NOT modified** in this pass (except replacing the colliding currency ticker `ARS`/`₳` with **`MRS`** in backend/data/product specs — visual glyph design is open for you!):

1. **Product Designer (`4/10` remaining):**
   - Run lightweight JTBD interviews / persona validation (especially Earth-family senders).
   - Design end-to-end service blueprints across Mars colony, Earth family, and Ops desks.
   - Define visual glyph/symbol for **`MRS`** (ASCII fallback `MRS 150.00` must always work on receipts, screen readers, and PDFs; avoid `₳` `U+20B3`).
2. **UI Perspective (`2/10`):**
   - Create semantic dark & light theme tokens (`--bg-surface`, `--text-primary/secondary`, `--status-*`, `--border`, `--focus-ring`).
   - Resolve `#C1440E` decorative-vs-CTA contradiction and stop placing status/accent/light text on Regolith Sand `#D9C5B0`.
   - Define type scale (incl. `font-variant-numeric: tabular-nums`), spacing/radius/elevation scales, breakpoints, icon library, Recharts data-viz spec, and interactive states (`hover`/`focus-visible`/`disabled`/`loading`/`error`).
   - Produce responsive mocks for: Colonist Dashboard, Earth-Family Send & Quote Preview, Parcel-Style Journey Arc, Blackout Banner, Ops Queue/Recon Console, and Public `/status` (plus Phase-2 Outpost ATM).
3. **UX Perspective (`4/10`):**
   - Design missing flows: empty, loading, degraded, blackout, KYC reject/retry, `DEAD_LETTER` remediation, `RETRYING`, pre-dispatch cancel/undo window, Confirmation of Payee, dual-clock progressive disclosure (primary clock per persona!).
   - Use the now-fixed `POST /transfers/quote` endpoint for the pre-confirm honesty modal (fees, FX `GBP→USD→MRS`, cut-off rollover, conjunction warning).
   - Plan frontend offline-first state machine, RTT-calibrated `/time/now` clock sync, shared-kiosk auto-lock/cache-wipe, and TanStack Query / SSE / polling invalidation.
4. **Art Designer — `docs/branding/logo.png` (`4/10`):**
   - Recreate as a clean vector **SVG** (crop 56% wasted padding, eliminate `0.30%` alpha noise, remove diagonal black slash & cow-print craters, fix broken teal orbit terminating into `M`, balance L/R asymmetry, add Mars–`M` knockout buffer, align colors to passing palette hexes).
   - Create a simplified **16px/32px favicon glyph** (drop fluting/craters, thicken rim), light/dark/monochrome variants, and horizontal/stacked wordmark lockups.
5. **Senior Animator (`2/10`):**
   - Define duration scale, easing/spring curves, and time-scale mapping (how 8–44 min light time & 14-sol blackout read visually).
   - Fix perf contradiction (replace paint/color/backdrop-blur animations with GPU-composited `transform`/`opacity` or explicitly document exceptions).
   - Add loading/error/`RETRYING`/`409`/`DEAD_LETTER` motion, ticking-clock fatigue mitigation, and a per-moment `prefers-reduced-motion` fallback matrix + 1 prototype.
6. **Human Factors, Accessibility & i18n (`2/10`):**
   - Fix **all** failing WCAG 2.1 contrast pairs listed in §3.B1 above (especially **every** status token on Paper `#F7F3EE` and Regolith Sand `#D9C5B0`, `alert-red` `#D64545` on navy `4.30:1`, and `#E65C2E` CTA text `3.54:1`/`3.20:1`).
   - Fix isoluminant teal→amber (`1.06:1`) and rust-vs-red CVD collapse (`ΔE 0.046–0.064`); pair **every** state with distinct icon + shape + text label (WCAG 1.4.1).
   - Verify self-hosted `.woff2` glyphs (incl. PDF export), `aria-live` policies (`off` on ticking clocks, `polite` on state transitions), UK/US copy consistency, `Intl` formatting, RTL plan, and optional Outpost Harsh-Environment profile (`≥56px` gloved targets, glare/dust contrast mode, zero blur/particle clutter, low-bandwidth fallback).
