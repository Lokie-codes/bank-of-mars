# Bank of Mars
### Product & Engineering Design Document
**Version 1.0 · 24 December 2026 · Product concept & system design**

---

## Executive Summary

**Bank of Mars is the bank for the first city on Mars — so a family in Birmingham can send money to their daughter in Gale Crater, and it arrives.**

The first permanent Martian settlement will need a bank before it needs almost anything else. Money is how communities hold together — and for the first time in history, a community will be split across two planets. Bank of Mars serves that whole community: colonists who earn and spend on Mars, and their families, employers and institutions on Earth who need to move money to them — with certainty, not hope.

The defining constraint is physical: Earth is between **3 and 22 minutes away at the speed of light**, and roughly every 26 months the Sun blocks the link entirely for about two weeks (solar conjunction). Every payment between planets must cross that gap without losing a penny. This constraint shapes everything in this document: a double-entry core where money is never lost, a settlement engine that treats interplanetary transfers as tracked journeys rather than spinning loaders, and a Mars-side bank that keeps working at full speed even when Earth goes silent.

**This document presents the complete product and engineering design: vision and principles, customers on two planets, currency and timekeeping, brand identity, functional scope, data and API design, architecture, and delivery roadmap.** It is a design document; implementation follows the phased roadmap in §14.

---

## Table of Contents
1. Vision & Positioning
2. Product Principles
3. Customers — Two Planets, One Community
4. Currency — The Ares (ARS)
5. Timekeeping — Mars Time & Earth Time
6. Brand & Experience
7. Functional Scope
8. Domain Model & Database Design
9. API Design
10. System Architecture
11. The Earth Link — Life Between Two Planets
12. Trust, Security & Compliance
13. Observability & Performance
14. Delivery Roadmap
15. Risks & Early Resolutions
16. Glossary

---

## 1. Vision & Positioning

### 1.1 One-liner
> **We're building the bank for the first city on Mars — so a family in Birmingham can send money to their daughter in Gale Crater, and it arrives.**

### 1.2 The 30-second pitch
When the first permanent Martian town exists, the first thing its people will need isn't rockets — it's a bank. Not a tech demo: a real bank, where a miner in Hellas Planitia gets paid at dawn, and her mum in Solihull can send her birthday money from her kitchen. Bank of Mars is that bank. The twist — and the reason to build it — is that Earth sits between three and twenty-two minutes away at the speed of light. Every payment between planets has to cross that gap without losing a penny. That constraint forces engineering that most banking systems only aspire to: perfect ledgers, guaranteed delivery, and honest truth-telling when the link goes down.

### 1.3 The stakeholder paragraph
Bank of Mars is a two-sided bank serving one community split across two planets. On Mars: colonists earning and spending locally, instantly, around the sol. On Earth: the families, employers and institutions who need to move money to colonists and track it — with certainty, not hope, across a link that can take 44 minutes round-trip and disappears entirely when the Sun blocks it. The platform makes three promises: **money never gets lost, every transfer tells the truth about where it is, and Mars banking never stops even when Earth goes silent.** A double-entry core, an interplanetary settlement engine, and an operations console that proves, to the cent, that both planets agree.

### 1.4 Why this product must exist
No society has ever thrived without money; the first Martian town will be no different. Banks are promise-making machines — deposits, transfers, cards — and a colony two planets away from every existing regulator, deposit insurer and lender of last resort cannot outsource trust. It must **engineer** trust, and prove it continuously. That is the product opportunity: the first financial institution whose product *is* certainty.

---

## 2. Product Principles

These eight principles form the product constitution. Every feature in this document traces to at least one of them.

**P1 · Money is never lost. Ever.**
Every unit of currency has a complete, unbroken story from issuance to today. Nothing appears or disappears without a recorded, balanced cause. Every Ares is always in exactly one of: a named customer account, a named clearing account, or a named suspense account — and the customer can always see which.
*Built as:* immutable double-entry ledger · suspense/clearing accounts · continuous reconciliation · customer-visible state on every transfer.

**P2 · Instant where possible, honest where not — never a fake spinner.**
"Instant" is an engineered promise, not luck: local transfers are instant because the architecture removes every external call from the money path. And "eventual" never means "vague" — an interplanetary transfer is a **tracked journey with a published ETA**, like a parcel, not a loading bar. *We never hide latency; we narrate it.*
*Built as:* 202-Accepted semantics · transfer state machine with customer-visible states · ETA computed from live link conditions · journey timeline with light-time countdown · notification at every state change.

**P3 · Time is a first-class citizen, not a timestamp column.**
A sol is 24 hours 39 minutes; value dates, cut-offs and statement periods follow Mars time, while Earth's accounting world runs on UTC. Every moment in the system is expressed in **both clocks**, and every money movement knows its own date on both planets.
*Built as:* UTC instants + explicit Mars sol value dates · cut-off engine in MTC · dual-clock statements · conjunction calendar.

**P4 · Mars keeps banking when Earth goes silent.**
The colony's daily life never blocks on the remote planet. Payments between colonists, card payments, account management — all run at full speed through a two-week blackout. Only cross-planet money waits, and it waits **visibly, queued, and safe**.
*Built as:* full functional autonomy of the Mars deployment · store-and-forward queue sized for 14+ days of traffic · designed degraded-mode experience.

**P5 · Every action leaves a trace a regulator could read.**
Not merely a log — a story: who, what, when (both clocks), from where, why, before, after. The trace is append-only: even administrators cannot edit history, only add to it.
*Built as:* append-only audit log · reasoned ops actions · ledger immutability enforced at database permission level · per-account event timeline.

**P6 · Show the truth, even when it's ugly.**
If the link is degraded, the app says so. If an ETA moves, the customer is told before they have to ask. If there was a latency spike last sol, it is on the public status page. Honesty is a feature — and it is how a bank earns trust.
*Built as:* public status page · proactive ETA-change notifications · published service-level objectives · honest external copy.

**P7 · Earn trust before you earn interest.**
On Mars, with no deposit insurance or lender of last resort yet, trust cannot be borrowed from a regulator — it must be engineered. **We only promise what we can prove.** The currency is fully reserved and transparent; the reconciliation result is published — "both planets agree, as of sol 412" is a trust artifact no bank on Earth ships.
*Built as:* full-reserve currency, stated openly · fail-safe limits and velocity checks · published reconciliation proof.

**P8 · Everyone banks — the outpost rule.**
Connectivity on Mars will be patchy for decades: remote outposts, greenhouses in dust-storm season, a rover 40 km from the relay. A bank that only works with perfect network excludes exactly the people building the colony. Basic banking survives bad connectivity.
*Built as:* authorised offline card spend with quotas · ATM withdrawals against locally synced limits · locally signed transfer intent, replayed safely through idempotency · offline activity reconciled against the same ledger.

---

## 3. Customers — Two Planets, One Community

| Persona | Location | Needs | Signature flows |
|---|---|---|---|
| **Colonist** — miner, engineer, botanist | Mars (Gale, Hellas, Olympus) | Get paid, pay locally instantly, manage cards, withdraw cash | Salary in → instant local payments → ATM withdrawal |
| **Earth family** — parents, spouses, friends of colonists | Earth (anywhere) | Send money *to* Mars, track it like a parcel, know it arrived | Earth→Mars transfer with parcel-style tracking · recurring family support |
| **Earth employer / institution** | Earth | Pay staff on Mars, predictable settlement, statements for accounting | Batch payroll file → tracked settlement |
| **Mars business** | Mars | Get paid by colonists and Earth, reconcile across planets | Merchant payments, incoming Earth transfers |
| **Colony operations** | Mars (+ Earth ops desk) | Keep the queue healthy, prove the books balance on both planets | Earth queue console, reconciliation, dead-letter replay |
| **Auditor / regulator (simulated)** | Both | Prove every Ares is accounted for on both planets | Ledger export, cross-planet reconciliation report |

The **Earth-family** customer is central, not secondary: it makes the product human (a mother sending birthday money), doubles the traffic story (money flows Earth→Mars as well as Mars→Earth), and gives the experience its defining idea — *track money like a parcel.*

---

## 4. Currency — The Ares (ARS)

### 4.1 Decision
The Martian currency is the **Ares** (singular and plural; colloquially *"slot"* is discouraged to avoid time-unit confusion), code **ARS**, symbol **₳** (U+20B3, Austral sign — visually an A with a stroke; renders reliably in most fonts, with "ARS" as the fallback).

- **Subunit:** 1 Ares = 100 **cents** (colloquially *mils* discouraged — keep it simple: cents). Stored and transmitted as integer minor units: `amountMinor = 1050` displays as **₳ 10.50**.
- **Peg:** 1 ARS = 1.00 USD equivalent, fully reserved against Earth-held reserves, published daily. The mechanism is a **currency board** — the same regime as the Hong Kong dollar — not a floating token: Ares are issued only against reserves, one-for-one, and the reserve position is published.

### 4.2 Why Ares — and why not the alternatives
| Candidate | Origin | Why not chosen |
|---|---|---|
| **Ares (chosen)** | Greek form of the planet's namesake god (Ἄρης, Arēs) | — Chosen: classical institutional gravitas fitting a bank · unmistakable "A" symbol · no collisions with coins or other units · sounds like money ("three hundred Ares") · keeps the **sol** unambiguous as a *time* unit only |
| Sol | The Martian solar day (real NASA usage) | Strong thematically, but doubles as the day unit — "25 sols" becomes ambiguous between money and time. Precision beats poetry for a bank. Documented runner-up. |
| Mars Dollar (MRD) | Colonial-historical realism (kept the metropole's currency name) | Most realistic for a supply-chain colony, but flat as a product identity and confusable with USD in interfaces. The peg mechanics are identical; only the naming differs. |
| Olympus (OLY) | Olympus Mons | Grand, but clumsy as money ("twelve Olympus"); reserved as a product/tier name if ever needed. |

### 4.3 Monetary policy (honest and deliberate)
- **Full reserve at launch.** Fractional lending requires a central bank able to create liquidity in a crisis, deposit insurance, and a lender of last resort. None exist on Mars on day one. Launching fully reserved is a product statement (P7), not a limitation.
- **Issuance:** reserves deposited on Earth → Ares issued 1:1. Every issuance is a balanced ledger event. Publicly reconciled.
- **Evolution path:** when a Martian central bank and deposit insurance exist, lending and a managed float become possible. The design leaves room; the launch stays honest.

---

## 5. Timekeeping — Mars Time & Earth Time

### 5.1 The standards this product adopts (real, existing)
- **Sol** — the Martian solar day: **24 hours 39 minutes 35.244 seconds**. In operational and NASA usage today.
- **MTC — Mars Coordinated Time.** Mars's answer to UTC, referenced to the Martian prime meridian **Airy-0** (located at Gale Crater, in recognition of the Curiosity landing). An emerging, published standard for Mars time coordination.
- **MSD — Mars Sol Date.** A continuous count of sols from a defined epoch — to MTC what the Julian Date is to UTC. Ideal for computing sol boundaries, statement periods and value dates with integer arithmetic.
- **Colony local time (LMST)** — each settlement keeps local mean solar time as an offset from MTC by longitude, exactly as time zones work on Earth: "Gale 09:12 LMST" and "Hellas 08:47 LMST" derive from one stored instant.

### 5.2 Design rules for the codebase (and the failure each prevents)
1. **Store every instant in UTC.** Every timestamp is a timezone-aware instant (`TIMESTAMPTZ` / `java.time.Instant`); MTC, MSD and colony-local times are *computed for display*, never stored. *Prevents:* unorderable events between colonies, corrupted-looking timestamps on Earth systems, offset bugs multiplied by two planets. One stored truth, many projections.
2. **Every money movement carries an explicit value date in sols.** Beyond the creation instant, each transfer stores its Mars business date (`msdValueDate`), set once by the cut-off rule at creation. *Prevents:* history silently rewriting itself if time configuration changes — the back-dating risk real banks guard against.
3. **Cut-offs are defined in MTC and applied by a single, tested function.** "Interplanetary transfers after 18:00 MTC value next sol" is one pure function with its own test suite, not scattered conditionals. *Prevents:* wrong-value-day incidents, the classic banking operations failure.
4. **Never assume a day is 24 hours.** All scheduling uses sol-aware arithmetic (`plusSols`), and "monthly" for Mars customers means an explicit sol-based statement period. *Prevents:* the drifting-midnight bug — a "daily" limit reset anchored to 00:00 drifts 37 minutes later each sol, landing mid-afternoon within ~39 sols.
5. **Clocks are allowed to disagree; the ledger must not care.** Ordering is defined by **ledger sequence numbers**, not timestamps; reconciliation matches on IDs and hashes, and every cross-planet message carries a monotonic sequence. *Prevents:* phantom discrepancies — an Earth acknowledgement can legitimately appear "earlier" than the Mars send that caused it, and between planets, simultaneity is not defined.
6. **The conjunction calendar is data, not code.** Blackout windows live in a maintained calendar (seeded with astronomically predicted conjunction dates), and every ETA in the product is computed against it. *Prevents:* hard-coded outages that cannot plan ahead — and enables the product feature of warning customers weeks before a blackout so they can schedule payments.

### 5.3 A worked example — the birthday present
It is sol 412 at Gale Crater. **Maya Okafor**, a geological engineer, finishes her shift at 17:40 local mean time with dust on her visor and a promise to keep: her brother **Tobi turns 21 tomorrow**, in Solihull.

At **17:41 LMST** Maya opens Bank of Mars and sends **₳ 150** to Tobi's family account. The screen shows two clocks side by side — `Gale 17:41 · MSD 20,412` and `Earth (Solihull) 17:04 GMT` — so she can see exactly when her brother will see it. The app quotes the journey before she confirms: *"Departs 17:55 MTC · Arrives ~18:19 his time."* Had it been 18:05, it would say so before the click: *"After cut-off — values next sol, arrives ~19:19. Send anyway?"* Honesty before the action, never after.

The ledger debits her account and credits **EARTH_CLEARING** — the bank's between-planets account — in milliseconds. At **17:55** the signed transfer departs; today the planets are 214 million km apart, so light time is **14 minutes 11 seconds**, and the journey screen shows a point of light crossing the arc from Mars to Earth with a live countdown. In Solihull, the correspondent bank receives it at **18:09**, verifies it is new (sequence numbers make duplicates impossible), credits Tobi's account, and signs an acknowledgement. The acknowledgement flies home for 14 minutes. At **18:26 MTC** the ledger completes: **SETTLED**. Total: **44 minutes, two planets, zero reliance on luck.** The journey closes with the note Maya wrote, rendered on both sides: *"Happy birthday, Tobi. — from Mars."*

**Run the same story during solar conjunction and nothing is different except honesty:** the app does not spin. It says *"Earth link down — solar conjunction. You're #312 in the queue. Link resumes 21 Oct, 04:12 MTC. Estimated arrival: 21 Oct, 11:40 Earth time."* When the Sun moves aside, the queue drains in priority order and reconciliation proves, to the cent, that both planets agree.

---

## 6. Brand & Experience

### 6.1 Identity
- **Name:** Bank of Mars (BoM). Product alias: *"Your Ares, your bank."* Tagline: **"From here to there — and it arrives."**
- **Logo:** a shield-coin emblem: classical bank columns reimagined as a futuristic letter M, a Mars sphere with a single orbital ring, deep navy with burnished rust and a teal orbit line — *established yet futuristic* (see `branding/logo.png` in the project pack).
- **Voice:** calm mission-control warmth. Numbers always carry currency and both relevant dates. When something breaks, we say so first.

### 6.2 Colour system
| Token | Hex | Use |
|---|---|---|
| Space Navy | `#0B1026` | Primary background, headers |
| Mars Rust | `#C1440E` | Primary brand, calls to action |
| Olympus Orange | `#E65C2E` | Highlights, gradients |
| Regolith Sand | `#D9C5B0` | Cards on dark surfaces |
| Phobos Teal | `#2EC4B6` | Earth-link status, success, in-transit |
| Deimos Amber | `#F2A541` | Pending, degraded link |
| Alert Red | `#D64545` | Failed settlements |
| Ink / Paper | `#1A1A2E` / `#F7F3EE` | Light theme text / background |

Body text meets WCAG AA (≥ 4.5:1); brand rust is decorative, body copy uses sand/paper tones.

### 6.3 Typography & motifs
**Space Grotesk** (headlines, tabular numerals) · **Inter** (interface) · **JetBrains Mono** (identifiers, hashes). Motifs: Olympus Mons contour lines, orbital arcs, the moons Phobos and Deimos, dust particles, sol-ring progress indicators.

### 6.4 Motion & interaction
| Moment | Behaviour | Purpose |
|---|---|---|
| Dual-clock header | Mars local time and Earth time tick side by side, always visible | Makes P3 visible in every session |
| Interplanetary journey | A point of light crosses a Mars→Earth arc with live light-time countdown | The signature experience |
| Conjunction countdown | Within 30 days of a blackout, a sun-ring slowly closes on the link indicator | Foresight as a feature — customers plan payments |
| Local transfer | Instant arc, under 300 ms | Engineered speed you can feel |
| Blackout mode | Teal turns amber, queue position and honest ETA | P6 in motion |
| Card freeze | Flip with frost overlay | Tactile clarity |

All animation is transform/opacity only and respects `prefers-reduced-motion`.

### 6.5 Surfaces
- **Colonist app (Mars):** Dashboard · Accounts · Transfers (Local / To Earth / From Earth) · Cards · ATM & Cash · Earth Link · Statements · Settings
- **Earth family portal:** Send to Mars · Track (parcel-style journey) · Recurring support · Dual-dated statements
- **Operations console:** Earth queue, reconciliation, dead-letter replay, link health, conjunction calendar
- **Public status page:** link state, settlement p95, queue depth, "both planets agree as of sol N" — deliberately unauthenticated (P6, P7)

---

## 7. Functional Scope

### 7.1 In scope for first release
1. **Identity & onboarding (KYC-lite)** — two residence types (Mars resident; Earth resident sending to Mars), simulated verification, risk tiering.
2. **Accounts** — ARS checking and savings for colonists; mapped, fiat-funded sending facility for Earth families, converted at the published rate.
3. **Transfers** — Mars→Mars (instant) · Mars→Earth (tracked, asynchronous) · Earth→Mars (tracked, asynchronous) · scheduled and recurring (family support, payroll) · reversals and disputes via compensating entries.
4. **Cards** — virtual and physical, limits, freeze/unfreeze, transaction feed, offline spend quotas (P8).
5. **ATM & cash (simulated)** — withdrawal against a synced quota when offline; the debit signs locally, replays safely, and reconciles against the same ledger. Demonstrated end-to-end as a product flow.
6. **Statements** — dual-dated (MSD and UTC), PDF/CSV export.
7. **Notifications** — every state change, ETA shifts, conjunction warnings.
8. **Operations console** — queue management, dead-letter replay, reconciliation, conjunction calendar, audited overrides.

### 7.2 Deliberately deferred (with designed extension points)
Loans and credit (requires a central bank and deposit insurance — see §4.3), FX trading beyond the peg, investments, additional currencies, physical ATM hardware integration. Each is anticipated in the data model and API so later releases extend rather than rewrite.

### 7.3 The ATM story
Cash on Mars is not nostalgia: the people building the colony work where the network does not reach. The ATM does not call home to authorise — it holds a locally synced withdrawal quota, the card signs the withdrawal offline, and the transaction replays against the ledger when connectivity returns. Because every money API is idempotent, replay is safe by construction. The ATM is simply another channel into the same double-entry ledger — and offline authorisation quotas are exactly how card networks already work on Earth. The constraint of Mars did not require inventing a new pattern; it required finally understanding an existing one.

---

## 8. Domain Model & Database Design

### 8.1 The core: a double-entry ledger
Balances are **derived**, not decremented: `balance(account) = Σ credits − Σ debits` over immutable entries. A cached balance column exists for performance but must always reconcile to the ledger. Every transfer writes balanced entries that sum to zero, in one database transaction. System accounts — `EARTH_CLEARING`, `SUSPENSE`, `FEE_INCOME`, `CARD_CLEARING` — are how money in flight is held honestly and visibly, mirroring the nostro accounts of real correspondent banking.

### 8.2 Principal entities
| Entity | Purpose | Key attributes |
|---|---|---|
| `users` | Identity | residence (MARS/EARTH), status |
| `kyc_profiles` | KYC | identity data, document, risk tier, verified_at |
| `accounts` | Accounts | IBAN-style (`ARS-MARS-…`), type, currency ARS, cached balance, version |
| `ledger_entries` | **Immutable** money movements | side (DEBIT/CREDIT), amount_minor BIGINT > 0, sequence, created_at |
| `transfers` | Transfer & state machine | direction (M2M / M2E / E2M), status, idempotency key, msd_value_date, fx_rate snapshot |
| `earth_settlements` | Interplanetary queue | state, attempts, next_retry_at, earth_ref, priority |
| `conjunction_calendar` | Link windows | start, end, status, reason (seeded from real astronomy) |
| `cards` / `card_transactions` | Cards | tokenised PAN, limits, status; auth/capture feed |
| `atm_withdrawals` / `offline_quotas` | Offline cash | signed payload, quota snapshot, sync state |
| `idempotency_keys` | Duplicate protection | key, request hash, stored response |
| `outbox_events` | Reliable events | type, payload, published_at |
| `exchange_rates` | Peg snapshots | ARS/USD rate, effective_at, source |
| `latency_metrics` | Business-level latency | leg, latency_ms, recorded_at |
| `audit_log` | Append-only trace | actor, action, before/after JSON, reason |
| `notifications` | Customer inbox | type, payload, read_at |

### 8.3 Integrity rules
Integer minor units only (`BIGINT`); rates as `NUMERIC(18,8)`; instants as `TIMESTAMPTZ`; unique constraint on idempotency keys; `CHECK (amount_minor > 0)`; ledger entries immutable — no UPDATE/DELETE grants in production; append-only audit log; cursor-friendly indexes on `(account_id, created_at)` and `(state, next_retry_at)`.

---

## 9. API Design

**Conventions.** Base `/api/v1` · Bearer JWT (short-lived access, rotating refresh) · **`Idempotency-Key` header required on every money-moving POST** — same key + same body returns the original response; same key + different body returns 409 · money as `{ "amountMinor": 1050, "currency": "ARS" }` — integers only · time as ISO-8601 UTC plus explicit `valueDate` and `msdValueDate` · cursor pagination, not offset · errors as stable codes with a traceId, never stack traces · interplanetary transfers return **202 Accepted** — accepted for processing, not yet settled.

**Principal endpoints.**
| Area | Endpoints |
|---|---|
| Auth | `POST /auth/register` · `/login` · `/refresh` · `/logout` · `POST /auth/otp/verify` |
| Onboarding | `POST /onboarding/kyc` · `GET /onboarding/status` |
| Accounts | `GET|POST /accounts` · `GET /accounts/{id}` · `GET /accounts/{id}/ledger` |
| Transfers | `POST /transfers` (local) · `POST /transfers/earth` · `POST /transfers/earth-to-mars` · `GET /transfers/{id}` · `GET /transfers/{id}/journey` · `POST /transfers/{id}/reverse` |
| Time | `GET /time/now` — UTC, MTC, MSD, colony-local times |
| Cards | `GET|POST /cards` · `POST /cards/{id}/freeze` · `/unfreeze` · `GET /cards/{id}/transactions` |
| ATM | `POST /atm/withdrawals` (offline-signed) · `POST /atm/withdrawals/sync` |
| Earth link | `GET /earth-link/status` · `GET /earth-link/latency` · `GET /earth-link/conjunction` |
| Statements | `GET /statements` · `POST /statements/export` |
| Status | `GET /status` — public, unauthenticated |
| Operations | `GET /admin/earth-queue` · `POST /admin/earth-queue/{id}/retry` · `GET /admin/reconciliation` |

**Example — interplanetary transfer.**
```http
POST /api/v1/transfers/earth
Idempotency-Key: 550e8400-e29b-41d4-a716-446655440000

{ "fromAccountId": "acc_01", "toEarthAccount": "GB-****-1234",
  "amountMinor": 15000, "currency": "ARS", "note": "Birthday present" }

→ 202 Accepted
{ "transferId": "tr_01", "status": "QUEUED_FOR_EARTH",
  "amountMinor": 15000, "currency": "ARS",
  "fxRate": "1.000000", "msdValueDate": 20412,
  "eta": { "earth": "2026-12-24T18:19:00Z", "mars": "sol 412, 18:26 MTC" } }
```

---

## 10. System Architecture

### 10.1 Shape: a modular monolith
One deployable application with strictly enforced module boundaries — microservices are deliberately *not* used at this stage: distributed transactions would place money invariants at the mercy of network partitions, and a single team does not need the operational tax. Modules communicate through published interfaces and architectural tests that fail the build on boundary violations. The first extraction candidate is the Earth-link settlement engine, which is already asynchronous.

### 10.2 Technology choices
| Concern | Choice | Rationale |
|---|---|---|
| Language & runtime | **Java 21** (virtual threads) | Virtual threads suit thousands of in-flight interplanetary settlements; the language of production banking estates |
| Framework | **Spring Boot 3**, Spring Security | Security, Actuator, Micrometer — the production-banking standard |
| Ledger persistence | **PostgreSQL 16**; explicit SQL (JDBC/jOOQ) on the ledger hot path | ACID, row-level locking, timezone-aware instants; visible, controllable SQL where money moves |
| Other persistence | Spring Data JPA + **Flyway** migrations | Versioned schema from the first table |
| Cache / rate limiting | **Redis** (degradable: its absence reduces performance, never correctness) | Idempotency fast-path, token-bucket rate limits |
| Eventing | **Transactional outbox** (broker-ready interface; Kafka when consumer scale demands) | No lost events between commit and publish |
| Tracing | **OpenTelemetry** across the async boundary (trace carried inside outbox payloads) | One traceId from click to settlement, including through the queue |
| Metrics | **Micrometer → Prometheus → Grafana** | Latency histograms, queue depth, alerting |
| Testing | **Testcontainers** (real Postgres), **jqwik** property-based ledger tests, **ArchUnit** boundary tests, **Playwright** end-to-end | "For any interleaving of transfers, the ledger balances" is a property, not an example |
| Load | **k6**, including a named *conjunction-drain* scenario (14 days of queued settlements released at once) | Capacity proven, not assumed |
| Frontend | **React 18 + TypeScript + Vite**, generated OpenAPI client, Recharts | Contract-driven UI; typed end to end |
| Delivery | **Docker Compose**, GitHub Actions CI | Reproducible demo; one-command start |

### 10.3 The money path (the transaction that must never be wrong)
```
1. Idempotency check — same key returns the stored response
2. Lock both account rows in stable ID order (deadlock-free)
3. Validate status, limits, funds (ledger-derived)
4. Write transfer + balanced ledger entries (debit/credit, incl. fee and clearing accounts)
5. Update cached balances; append outbox event + audit entry; store idempotent response
6. Commit — all or nothing
```

### 10.4 The planetary question — answered honestly
*Why not a globally distributed database for a two-planet bank?* Because consensus across planets is not slow — it is **physically impossible** at these distances: the speed of light forbids synchronous replication. The honest architecture is therefore two independent ACID databases, one per planet, joined by asynchronous settlement and continuous reconciliation. The design did not choose eventual consistency; **the solar system chose it** — and the product is built to thrive under that constraint rather than pretend it away.

---

## 11. The Earth Link — Life Between Two Planets

### 11.1 The physics, honestly
- **Light time:** one way **~3 min 4 s** at closest approach (~55 million km) to **~22 min 17 s** near conjunction (~401 million km); round trip 6–44 minutes. The product models this from real orbital geometry, so displayed ETAs track astronomy, not guesses.
- **Solar conjunction:** roughly every **26 months** (the synodic period, ~780 days), Earth and Mars align on opposite sides of the Sun. The solar corona's plasma degrades deep-space radio, and — as space agencies do with Mars missions — communication is suspended for about **two weeks**. Crucially, conjunction is **predictable centuries ahead**; the product seeds its blackout calendar with real published windows and warns customers weeks in advance.
- **This is not a fault model — it is a schedule.** The system is designed around a known, published, astronomical event, which is what makes honesty (P2, P6) possible at all.

### 11.2 The settlement state machine
```
INITIATED → QUEUED_FOR_EARTH → IN_TRANSIT → EARTH_RECEIVED → SETTLED
                 ↓                 ↓              ↓
             (blackout)        (timeout)      (rejected)
                 └→ QUEUED        └→ RETRYING → DEAD_LETTER → ops retry / reverse
```
Transfers between planets never hold a request or transaction open across the link. A settlement worker drains the queue with exponential backoff and jitter; every message is signed and sequenced (replay-proof); the simulated Earth correspondent acknowledges after a realistically sampled light-time. Priority ordering on recovery: personal and family transfers before bulk payroll — a values statement expressed as a schema field.

### 11.3 Reconciliation — the trust engine
A scheduled reconciliation job compares the Mars-side `EARTH_CLEARING` position with the Earth correspondent's records and proves agreement to the cent. During blackouts the clearing account honestly holds money in flight; after recovery, the queue drains under rate limits and reconciliation certifies that **both planets agree**. That certificate is published (P7). If the two sides ever disagree, the discrepancy sits in a named suspense account — visible, owned, and worked — never lost (P1).

### 11.4 The conjunction runbook (summary)
1. **T−30 days:** warnings in-app; schedule-ahead prompts for recurring Earth payments.
2. **T−0:** link state flips to BLACKOUT automatically from the calendar; local Mars banking unaffected (P4).
3. **During:** queue grows within sized capacity (14 days × expected volume + margin, proven by the conjunction-drain load test); customers see queue position and a precise resume time.
4. **T+0 (resume):** controlled, priority-ordered drain; latency dashboards watched; DLQ reviewed.
5. **T+hours:** reconciliation runs; proof published; the incident report writes itself from the audit log (P5).

---

## 12. Trust, Security & Compliance

| Area | Approach |
|---|---|
| Authentication | Argon2id password hashing; JWT with short-lived access tokens and rotating refresh with reuse detection |
| Authorisation | Role-based: CUSTOMER, OPS, ADMIN; every privileged action requires a reason and writes to the audit log |
| Money safety | Integer minor units; immutable ledger; row-level locking; idempotency everywhere; fail-safe limits and velocity checks |
| Privacy & data | Defined PII inventory; retention policy; customer data export; GDPR-style erasure where the ledger's immutability permits (personal data lives in profile tables, not in ledger entries — by design) |
| Compliance (simulated) | KYC before account activation; AML velocity limits; sanctions screening hook; complete regulatory replay from the audit log |
| Transparency | Public status page; published reconciliation proof; published service objectives |

---

## 13. Observability & Performance

Every layer is instrumented from the first release, because the product's promise (P2, P6) *is* measurable honesty.

**Recorded per interplanetary transfer and per internal call:**
| Metric | Type | Purpose |
|---|---|---|
| `earth_leg_latency_ms` | Histogram | Queue→transit→received, against modelled light time — divergence *is* the spike signal |
| `queue_wait_ms` | Histogram | What blackouts cost customers |
| `settlement_total_ms` | Histogram | The user-visible promise: ETA vs actual |
| `transfer_api_ms`, `ledger_write_ms` | Histogram | Internal p50/p95/p99 |
| `queue_depth` | Gauge | Operations and the public status page |
| `attempts_total`, DLQ depth | Counter/Gauge | Settlement health |

**Practice.** Structured JSON logs with a traceId on every request, propagated into async workers via the outbox payload. Grafana dashboards for link latency, queue depth and API percentiles. Alerts when p95 earth-leg latency exceeds 2× the modelled baseline for five minutes — a recorded `LATENCY_SPIKE` event with context (distance, link state). Business-level latency is additionally written to a queryable table so customers' journey timelines and operations' analytics read the same truth. **Service objectives:** internal transfers p95 < 200 ms · interplanetary settlement within ETA ± 5 minutes outside blackout · reconciliation clean every sol · published on `/status`.

---

## 14. Delivery Roadmap

| Phase | Deliverable | Exit criteria |
|---|---|---|
| **0 · Foundations** | Repository, Docker Compose (Postgres, Redis), Flyway, auth, CI, tracing from the first endpoint | Login works; health checks green; a traced request end to end |
| **1 · Ledger core** | Accounts, double-entry, local transfers, idempotency, audit | Property tests prove the ledger balances under random transfer histories; concurrent-transfer tests pass |
| **2 · Earth link** | Queue, worker, simulated Earth correspondent, state machine, both directions, real conjunction calendar, latency metrics | A transfer settles Mars→Earth **and** Earth→Mars; blackout queues correctly and drains in order |
| **3 · Cards, ATM & statements** | Issuance, freeze, limits, offline quotas, ATM simulation flow, dual-dated exports | Card auth + offline ATM withdrawal reconcile against the ledger |
| **4 · Experience** | React application: colonist app, Earth family portal, journey timeline, dual-clock header, ATM simulation screen, public status page | End-to-end tests pass on every money path; reduced-motion and accessibility checks pass |
| **5 · Hardening & proof** | Grafana dashboards, alerts, conjunction-drain load test, runbook, live deployment | p95 numbers recorded; reconciliation report clean; demo runnable in one command |

**Definition of done for the first release:** a colonist can onboard, open an account, pay another colonist instantly, send Ares to Earth and watch the journey, withdraw cash at a simulated outpost ATM during a simulated blackout, freeze a card, and export a dual-dated statement — while a family member on Earth can send money the other way and track it like a parcel — every step audited, idempotent, and visible on a public status page.

---

## 15. Risks & Early Resolutions

| # | Risk | Consequence if ignored | Resolution, by design |
|---|---|---|---|
| 1 | Money as floating-point | Rounding drift, failed reconciliation | Integer minor units everywhere |
| 2 | Mutable balances, no ledger | Cannot prove where money went | Double-entry from day one; balances derived |
| 3 | No idempotency | Retries become double payments | Required key + unique constraint + stored response |
| 4 | Synchronous interplanetary calls | Hanging requests, lost money | Queue + state machine + outbox; nothing spans the link |
| 5 | Balance races | Overdrafts under concurrency | Ordered row locks + optimistic versioning |
| 6 | Timezone/sol confusion | Wrong value dates, drifting cut-offs | UTC instants + explicit MSD value dates + one cut-off function |
| 7 | Timestamp-based reconciliation | Phantom discrepancies across planets | Sequence-number ordering; ID/hash matching |
| 8 | Editing history | Destroyed audit trail | Corrections are compensating entries only |
| 9 | No reconciliation | Silent drift between planets | Scheduled reconciliation + published proof |
| 10 | Single-direction design | Half the product missing (families sending *to* Mars) | Direction modelled from the first schema |
| 11 | Trace lost at the async boundary | Blind exactly where it matters | traceId carried inside outbox payloads |
| 12 | Conjunction as an afterthought | Signature feature fails in its own demo | Calendar as data; queue sized and load-tested for 14 days |
| 13 | Offline/ATM as bolt-on | Excludes the people building the colony (P8) | Quotas, signed intent and replay designed into the ledger from the start |
| 14 | Big-bang distribution | Distributed-transaction complexity without need | Modular monolith with enforced boundaries |

---

## 16. Glossary

**Ares (ARS, ₳)** the Martian currency; 1 Ares = 100 cents · **Sol** the Martian solar day, 24 h 39 m 35 s — a *time* unit only · **MTC** Mars Coordinated Time, referenced to the Airy-0 prime meridian at Gale Crater · **MSD** Mars Sol Date, a continuous sol count · **LMST** local mean solar time; colony "time zone" · **Solar conjunction** Earth–Mars alignment behind the Sun; ~2-week communications blackout roughly every 26 months, astronomically predictable · **Synodic period** ~780 days between successive Earth–Mars alignments · **Currency board** fully-reserved peg regime (cf. Hong Kong dollar) · **Double-entry** every movement recorded as equal debit and credit · **Nostro/vostro** correspondent accounts held with another bank — the pattern `EARTH_CLEARING` follows · **Idempotency** the same request processed twice has the effect of once · **Outbox** database table guaranteeing an event is published if and only if the transaction committed · **Dead-letter queue** holding place for messages that repeatedly fail · **Reconciliation** independent comparison proving two ledgers agree · **Value date** the business date a money movement counts for · **Cut-off** the time after which value dating moves to the next business day · **p95** the 95th-percentile latency.

---

*Bank of Mars — from here to there, and it arrives.*
