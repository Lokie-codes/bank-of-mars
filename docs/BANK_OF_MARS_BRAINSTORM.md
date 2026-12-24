# Bank of Mars — Product & Engineering Brainstorm

> **One-line pitch (use this in interviews):** *"Bank of Mars is a core-banking platform for a Mars colony that stays correct when Earth is 22 minutes away — double-entry ledger, async Earth settlement with store-and-forward, and full observability of latency spikes."*
>
> **Your stack:** Java 21 + Spring Boot 3 (backend) · React + TypeScript (frontend) · PostgreSQL (ledger) · Redis (idempotency/cache) · Docker Compose (demo) · Prometheus + Grafana (metrics)
>
> **Your role story (3 years exp):** Backend engineer who owns the money path — ledger correctness, idempotent payments, and a simulated interplanetary link. Not a CRUD app.

---

## Table of Contents
1. [Product vision & positioning](#1-product-vision--positioning)
2. [Currency decision](#2-currency-decision)
3. [Time: Mars time vs Earth time](#3-time-mars-time-vs-earth-time)
4. [Branding, design & thematics](#4-branding-design--thematics)
5. [Functional scope — Core banking only](#5-functional-scope--core-banking-only)
6. [Domain model & database design](#6-domain-model--database-design)
7. [API contracts](#7-api-contracts)
8. [Backend architecture (Spring Boot)](#8-backend-architecture-spring-boot)
9. [Earth-link: deep latency simulation](#9-earth-link-deep-latency-simulation)
10. [Frontend architecture (React)](#10-frontend-architecture-react)
11. [Non-functionals: security, compliance, observability](#11-non-functionals-security-compliance-observability)
12. [Early problems — resolve NOW or struggle later](#12-early-problems--resolve-now-or-struggle-later)
13. [Questions to answer before you code](#13-questions-to-answer-before-you-code)
14. [Roadmap & MVP definition of done](#14-roadmap--mvp-definition-of-done)
15. [Interview playbook](#15-interview-playbook)
16. [Glossary](#16-glossary)

---

## 1. Product vision & positioning

### 1.1 Why a bank on Mars is a great CV project
Real banks fail in boring ways: duplicate payments, lost audit trails, balances that don't reconcile, and synchronous calls to systems that are down. Mars makes those failures *visible* — you cannot pretend Earth is a fast API call. Interviewers will ask about exactly these things.

### 1.2 Who uses it (personas)
| Persona | Needs | Key flows |
|---|---|---|
| **Colonist (retail customer)** | Get paid, pay others, manage cards, see Earth transfers | Onboard → open account → transfer → track Earth settlement |
| **Colony ops / admin** | Oversee accounts, limits, disputes, Earth queue | Review queue, retry failed settlements, audit |
| **Earth correspondent (simulated)** | Receive/confirm Mars→Earth payments | Simulated webhook/ack from "Earth bank" |
| **Auditor / regulator (simulated)** | Prove every Sol is accounted for | Ledger export, reconciliation report |

### 1.3 Product principles
1. **Money is never lost, only moved.** Every movement is a balanced double-entry. If in doubt, money sits in a suspense/clearing account — never vanishes.
2. **Mars is instant, Earth is eventual.** Internal transfers settle in ms. Earth transfers are *promises with a timeline*, not instant payments.
3. **Every action is auditable.** Who, what, when (both Mars & Earth time), before/after balance, idempotency key.
4. **Offline-first mindset.** During solar conjunction (blackout), Mars banking keeps working; Earth settlement queues.

### 1.4 Out of scope for MVP (say this in interviews — shows product sense)
Loans/credit, investments, FX trading, crypto, multi-currency wallets, physical branches. Design extension points, don't build them.

---

## 2. Currency decision

### Decision: **Martian Sol — code `MCR`, symbol `S◉`**
- **Name:** Sol (plural: Sols). Why: a *sol* is a Martian day (24h 37m 22s) — instantly thematic, memorable, and ties currency to time.
- **ISO-style code:** `MCR` (Mars Credit). Avoid `SOL` — collides with Solana in every search/interview.
- **Subunit:** 1 Sol = 100 **centi-sols** (like cents). Store money as integer minor units (`amount_minor = 1050` = 10.50 Sols). **Never float/double for money.**
- **Earth peg (MVP):** 1 Sol = 1.00 USD equivalent at the *Earth clearing rate*, published daily. Mars accounts are denominated in MCR; Earth transfers convert at the rate locked at initiation. This gives you an FX story without building a trading desk.
- **Supply (theoretical, for interview depth):** Mars Central Bank issues MCR backed by an Earth reserve (e.g. 100% reserve ratio at MVP). No fractional lending at MVP — that's a loan product. Mention this explicitly: *"We avoided fractional reserve because it needs a lender-of-last-resort and deposit insurance, which don't exist on Mars yet."*

**Alternatives considered & rejected:**
| Option | Why rejected |
|---|---|
| Use USD/EUR directly | No Martian monetary sovereignty; Earth latency makes USD settlement weird; boring for CV |
| Crypto token | Regulatory + volatility story distracts from core banking; interviewers will derail into blockchain |
| "Mars Dollar" | Confusing with USD; Sol is more distinctive |

**FX / rates table:** `exchange_rates(base=MCR, quote=USD, rate, effective_at, source)` — rate is versioned, never overwritten. Every Earth transfer stores the rate snapshot used.

---

## 3. Time: Mars time vs Earth time

This is where most "Mars bank" projects get sloppy. Get it right and interviewers notice.

### 3.1 The two clocks
- **Earth:** UTC (ISO-8601). All Earth-facing timestamps in UTC.
- **Mars:** **MTC (Mars Coordinated Time)** — mean solar time at the prime meridian (Airy-0, Gale Crater). **MSD (Mars Sol Date)** counts sols since J2000.
- **Sol length:** 24h 37m 22.663s = 88,775.244 s. A sol is *not* a day. Business logic must never assume 24h.

### 3.2 Rules for the codebase
1. **Store instants in UTC** (`timestamptz` in Postgres, `Instant` in Java). Display in MTC/MSD in the UI. Never store "Mars local time" as a naive timestamp.
2. **Business dates are explicit:** every transaction has `value_date` (Mars sol date, e.g. `2027-03-14`) + `created_at_utc`. Cut-off times are defined in MTC (e.g. Earth transfers after 18:00 MTC value next sol).
3. **Clock sync:** Mars clocks drift vs Earth. Model `clock_offset_ms` per node in metrics; reconciliation uses *logical* sequence numbers (ledger entry IDs) not just timestamps.
4. **Blackout calendar:** Solar conjunction ≈ every 26 months, ~2 weeks of no Earth comms. Store as `earth_link_windows(start, end, status)` — the settlement worker pauses, queue grows, UI shows "Earth link down — transfers queued".

### 3.3 Worked example (use in interviews)
> Colonist sends 100 Sols to Earth at 17:55 MTC. Cut-off is 18:00 MTC, so it values today. One-way light time is 12 min, so Earth receives it at ~18:07 MTC-equivalent. Earth bank acks 3 min later. Mars marks SETTLED at ~18:10. Total user-visible time: ~15 min — *if* no blackout. If blackout, it queues for up to 14 days. The UI must show this timeline, not a spinner.

---

## 4. Branding, design & thematics

### 4.1 Brand identity
- **Name:** Bank of Mars · short: **BoM** · domain-style: `bankofmars.example`
- **Tagline:** *"Banking at the speed of Mars."* (Alt: *"Instant on Mars. Certain on Earth."*)
- **Logo concept:** A minimalist "M" formed by two orbital arcs + a small planet dot (Phobos). Works as favicon, app icon, and watermark. See `branding/logo.png` (generated options in this pack).
- **Voice:** Calm, precise, mission-control tone. No hype. Numbers always shown with currency + sol date.

### 4.2 Colour palette (Mars + space, accessible)
| Token | Hex | Use |
|---|---|---|
| `space-navy` | `#0B1026` | Primary background (dark theme), headers |
| `mars-rust` | `#C1440E` | Primary brand, CTAs, Mars accents |
| `olympus-orange` | `#E65C2E` | Highlights, gradients (rust → orange) |
| `regolith-sand` | `#D9C5B0` | Secondary surfaces, cards on dark |
| `phobos-teal` | `#2EC4B6` | Earth-link status, success, "in transit" |
| `deimos-amber` | `#F2A541` | Warnings, pending states |
| `alert-red` | `#D64545` | Errors, failed settlements |
| `ink` | `#1A1A2E` | Text on light surfaces |
| `paper` | `#F7F3EE` | Light theme background |

Contrast: body text ≥ 4.5:1. Rust on navy is decorative only; body text is sand/paper.

### 4.3 Typography
- **Display / numbers:** `Space Grotesk` (headings, balances — tabular numbers)
- **Body / UI:** `Inter`
- **Mono (IDs, hashes, API):** `JetBrains Mono`
- Numbers: always tabular-nums, right-aligned in tables, `S◉ 1,250.00` format.

### 4.4 Thematics & graphics
- **Motifs:** Olympus Mons contour lines, orbital paths, dust-storm particles, Phobos/Deimos moons, sol-cycle rings.
- **Imagery:** Generated Mars-surface hero (dark, rust horizon, colony lights), subtle starfield. No stock-photo clichés.
- **Icons:** Lucide-style line icons, 1.5px stroke, rounded.

### 4.5 Animation & interaction (React)
| Moment | Animation | Why |
|---|---|---|
| App load | Orbital ring draws in, balance counts up | Brand + delight, 600ms, respects `prefers-reduced-motion` |
| Internal transfer | Money dot travels sender → receiver on a Mars arc | Instant feedback, <300ms |
| Earth transfer | Dot travels Mars → Earth with live "light-time" countdown + pulse | *Teaches* the latency model — your differentiator |
| Earth link down | Teal pulse turns amber, queue counter ticks up | Honest status, no fake spinners |
| Latency spike | Mini sparkline in header flashes amber | Connects UI to your metrics story |
| Card freeze | Card flips, frost overlay | Tactile, clear state change |

All animations: transform/opacity only, `prefers-reduced-motion` fallback, no layout thrash.

### 4.6 Layout (React SPA)
- **Left nav:** Dashboard · Accounts · Transfers · Cards · Earth Link · Statements · Settings
- **Header:** Balance (S◉), Earth-link status pill (● Connected / ● Delayed / ● Blackout), latency sparkline, user menu
- **Dashboard:** Balance cards, recent activity, Earth queue widget, latency chart
- **Transfers:** Tabs (Internal / To Earth / Scheduled), journey timeline for Earth transfers
- **Earth Link page:** Live latency chart, blackout calendar, queue depth, reconciliation status — *this page is your interview demo*

---

## 5. Functional scope — Core banking only

### 5.1 In scope (MVP)
1. **Identity & onboarding (KYC-lite):** Register, verify email/phone (simulated OTP), KYC profile (name, DOB, address, ID doc type/number — simulated verification), risk tier.
2. **Accounts:** Open checking/savings (MCR), list, balances, account details (IBAN-like: `MCR-MARS-XXXX-XXXX`), close (with zero balance).
3. **Ledger & transfers:**
   - Internal (Mars→Mars): instant, 24/7
   - To Earth: async settlement (see §9)
   - Scheduled & standing orders (recurring)
   - Reversal / dispute (creates compensating entry, never edits history)
4. **Cards:** Virtual + physical (simulated issuance), PAN (tokenised display), limits (daily/monthly), freeze/unfreeze, PIN (hashed), card transactions feed.
5. **Statements:** Filtered history, PDF/CSV export (generate async), monthly summary.
6. **Notifications:** In-app + email (simulated), transfer status changes, Earth settlement updates.
7. **Admin/ops console:** View Earth queue, retry/DLQ, reconciliation report, user/account lookup, limit overrides (audited).

### 5.2 User stories (sample — write 15–20 like these)
- As a colonist, I can open a checking account in <2 min so I can receive my salary in Sols.
- As a colonist, I can send 50 Sols to another colonist and see it instantly.
- As a colonist, I can send 200 Sols to Earth and see exactly where it is (queued → in transit → received → settled).
- As a colonist, I can freeze my card from the app and unfreeze it later.
- As ops, I can see Earth queue depth and retry a failed settlement without touching the database.

### 5.3 Money movement rules (domain invariants — enforce in code + tests)
- Amount > 0, ≤ per-transfer & daily limits, account ACTIVE, currency MCR.
- Sender balance (ledger-derived) ≥ amount + fees.
- Every transfer creates **balanced** ledger entries: debit sender, credit receiver (or clearing/suspense).
- Fees (if any) are separate ledger entries to a fee-income account — never netted silently.
- No negative balances. No editing/deleting ledger entries. Corrections = new reversing entries.

---

## 6. Domain model & database design

Full DDL: [`db/schema.sql`](../db/schema.sql) · ER diagram below.

### 6.1 Core idea: double-entry ledger
You do **not** store `balance` as a mutable column you increment. Balance is *derived*:
```
balance(account) = SUM(credit entries) − SUM(debit entries)
```
A cached `balance_minor` column is allowed for performance but must be reconcilable to the ledger. Every transfer is one DB transaction inserting 2+ entries that sum to zero.

**Account types:** `CUSTOMER_ASSET` (checking/savings), `EARTH_CLEARING`, `SUSPENSE`, `FEE_INCOME`, `CARD_CLEARING`. Suspense/clearing accounts are how you handle "money in flight" honestly.

### 6.2 Tables (summary)
| Table | Purpose | Key fields |
|---|---|---|
| `users` | Identity | id, email, phone, password_hash, status |
| `kyc_profiles` | KYC | user_id, full_name, dob, address, doc_type, doc_number, risk_tier, verified_at |
| `accounts` | Customer accounts | id, user_id, iban, type, currency, status, balance_minor (cache) |
| `ledger_entries` | **Immutable** money movements | id, account_id, transfer_id, debit/credit, amount_minor, currency, created_at |
| `transfers` | Transfer header/state machine | id, from_account, to_account, amount_minor, fee_minor, status, idempotency_key, value_date |
| `earth_settlements` | Earth-link queue | transfer_id, state, attempts, next_retry_at, earth_ref, last_error |
| `cards` | Cards | id, account_id, pan_token, last4, status, daily_limit_minor |
| `card_transactions` | Card auth/capture | id, card_id, amount_minor, status, auth_code |
| `idempotency_keys` | Duplicate protection | key, user_id, request_hash, response_body, created_at |
| `outbox_events` | Reliable events | id, aggregate_id, type, payload, published_at |
| `exchange_rates` | FX snapshots | base, quote, rate, effective_at |
| `earth_link_windows` | Blackout calendar | start_at, end_at, status |
| `latency_metrics` | Latency spikes log | transfer_id, leg, latency_ms, recorded_at, region |
| `audit_log` | Who did what | actor_id, action, entity, before/after JSON, created_at |
| `notifications` | In-app inbox | user_id, type, payload, read_at |

### 6.3 ER diagram (Mermaid)
```mermaid
erDiagram
  users ||--|| kyc_profiles : has
  users ||--o{ accounts : owns
  accounts ||--o{ ledger_entries : has
  accounts ||--o{ cards : has
  transfers ||--o{ ledger_entries : creates
  transfers ||--o{ earth_settlements : queues
  transfers ||--o{ latency_metrics : records
  cards ||--o{ card_transactions : has
  users ||--o{ idempotency_keys : uses
  users ||--o{ audit_log : acts
```

### 6.4 Indexing & integrity (interview gold)
- `ledger_entries(account_id, created_at)` — balance queries + statements.
- `transfers(idempotency_key)` UNIQUE — duplicate submissions collapse.
- `earth_settlements(state, next_retry_at)` — worker polling.
- `CHECK (amount_minor > 0)`, FKs everywhere, `ledger_entries` has **no UPDATE/DELETE grants** in prod (enforce immutability).
- Money: `BIGINT` minor units. Rates: `NUMERIC(18,8)`. Timestamps: `TIMESTAMPTZ`.

---

## 7. API contracts

Full OpenAPI: [`api/openapi.yaml`](../api/openapi.yaml)

### 7.1 Conventions
- **Base:** `/api/v1` · **Auth:** `Authorization: Bearer <JWT>` (access 15 min + refresh 7 days, httpOnly cookie for refresh)
- **Idempotency:** `Idempotency-Key: <uuid>` on all POST money endpoints. Same key + same body → same response. Same key + different body → `409`.
- **Errors:** `{ "error": { "code": "INSUFFICIENT_FUNDS", "message": "...", "traceId": "..." } }` — stable codes, never leak stack traces.
- **Pagination:** cursor-based (`?cursor=&limit=50`), not offset (ledger grows fast).
- **Money in API:** `{ "amountMinor": 1050, "currency": "MCR" }` — integers only.
- **Time in API:** ISO-8601 UTC (`2027-03-14T18:55:00Z`) + `valueDate: "2027-03-14"` (Mars sol date).

### 7.2 Endpoint map
| Area | Endpoints |
|---|---|
| Auth | `POST /auth/register`, `/auth/login`, `/auth/refresh`, `/auth/logout`, `POST /auth/otp/verify` |
| Onboarding | `POST /onboarding/kyc`, `GET /onboarding/status` |
| Accounts | `GET /accounts`, `POST /accounts`, `GET /accounts/{id}`, `GET /accounts/{id}/ledger` |
| Transfers | `POST /transfers` (internal), `POST /transfers/earth`, `GET /transfers`, `GET /transfers/{id}`, `POST /transfers/{id}/reverse` |
| Scheduled | `POST /scheduled-transfers`, `GET /scheduled-transfers`, `DELETE /scheduled-transfers/{id}` |
| Cards | `POST /cards`, `GET /cards`, `POST /cards/{id}/freeze`, `/unfreeze`, `GET /cards/{id}/transactions` |
| Statements | `GET /statements`, `POST /statements/export` |
| Earth link | `GET /earth-link/status`, `GET /earth-link/queue`, `GET /earth-link/latency` |
| Admin | `GET /admin/earth-queue`, `POST /admin/earth-queue/{id}/retry`, `GET /admin/reconciliation` |
| Health | `GET /actuator/health`, `/actuator/metrics` |

### 7.3 Example: create Earth transfer
```http
POST /api/v1/transfers/earth
Idempotency-Key: 550e8400-e29b-41d4-a716-446655440000
Authorization: Bearer <jwt>

{ "fromAccountId": "acc_01", "toEarthAccount": "US-****-1234",
  "amountMinor": 20000, "currency": "MCR", "note": "Family support" }

→ 202 Accepted
{ "transferId": "tr_01", "status": "QUEUED_FOR_EARTH",
  "amountMinor": 20000, "currency": "MCR",
  "fxRate": "1.000000", "valueDate": "2027-03-14",
  "estimatedSettlement": "2027-03-14T19:10:00Z" }
```
Note `202 Accepted` — Earth transfers are *accepted for processing*, not settled. That's the honest API design.

---

## 8. Backend architecture (Spring Boot)

### 8.1 Start with a modular monolith (say this proudly)
Microservices on day 1 = distributed transactions you don't need yet. One Spring Boot app, strict package boundaries:
```
com.bankofmars
  identity/      auth, KYC, users
  ledger/        accounts, double-entry, balances
  payments/      transfers, scheduled, reversals
  earthlink/     settlement worker, queue, reconciliation
  cards/         issuance, auth, limits
  risk/          limits, velocity checks, sanctions (simulated)
  notify/        notifications, email (simulated)
  observability/ metrics, tracing, latency recorder
  common/        errors, idempotency, audit, money utils
```
Each module exposes a public API, hides its tables. When you outgrow it, extract `earthlink` first (it's naturally async).

### 8.2 Key technical choices
| Concern | Choice | Why |
|---|---|---|
| Language/framework | Java 21, Spring Boot 3.x, Spring Security | Virtual threads for I/O; industry standard for banking CVs |
| Persistence | Spring Data JPA + Flyway migrations, PostgreSQL 16 | Ledger needs ACID; Flyway = versioned schema |
| Money safety | `BigDecimal` only at edges; `long` minor units in domain | No float bugs |
| Concurrency | `@Version` optimistic locking + `SELECT ... FOR UPDATE` on account rows in transfer tx | Prevent double-spend races |
| Idempotency | `idempotency_keys` table + unique constraint, checked in same tx as transfer | Safe retries from UI/network |
| Events | Transactional **outbox** table → publisher (polling, later Kafka) | No lost events if DB commits but broker fails |
| Cache | Redis (idempotency fast-path, rate limits, session) — *never* source of truth for balances | Postgres is truth |
| Validation | Jakarta Bean Validation + domain invariants in service layer | Fail fast, clear errors |
| API docs | springdoc-openapi (Swagger UI) generated from code | Contract = code |

### 8.3 Transfer transaction (pseudocode — know this cold)
```
@Transactional
createTransfer(idempotencyKey, from, to, amount):
  if exists idempotencyKey: return stored response
  lock fromAccount FOR UPDATE; lock toAccount FOR UPDATE (ordered by id to avoid deadlock)
  check balance(from) >= amount + fee; check limits; check status
  insert transfer (status=SETTLED for internal / QUEUED_FOR_EARTH for Earth)
  insert ledger entries: debit from, credit to (or EARTH_CLEARING), debit fee, credit FEE_INCOME
  update cached balances
  insert outbox event (TransferCreated)
  insert idempotency key + response
commit
```
Deadlock avoidance: always lock accounts in ID order. Mention this in interviews.

### 8.4 Security
- Passwords: Argon2id (or BCrypt cost 12). PINs: hashed, never stored plain.
- JWT: short-lived access, rotating refresh, revocation list in Redis.
- RBAC: `CUSTOMER`, `OPS`, `ADMIN`. Ops actions require reason + audit entry.
- Rate limiting (Redis token bucket) on auth + transfers. Input validation everywhere. OWASP baseline.
- Secrets via env vars / Docker secrets, never in git. `.env.example` committed, `.env` ignored.

---

## 9. Earth-link: deep latency simulation

This is your signature feature. Design it like a real correspondent-banking link.

### 9.1 Latency model
- **One-way light time:** 3 min (closest) → 22 min (farthest), varies by Earth–Mars distance (synodic cycle 780 days). Model as `base + jitter`, with occasional spikes (dust storms, relay handover).
- **Round trip:** 6–44 min + processing. **Never** hold a DB transaction or HTTP request open for this.
- **Blackouts:** Solar conjunction (~14 days / 26 months) + random relay outages. During blackout: queue, don't fail.

### 9.2 Settlement state machine
```
INITIATED → QUEUED_FOR_EARTH → IN_TRANSIT → EARTH_RECEIVED → SETTLED
                ↓                  ↓              ↓
             (blackout)        (timeout)      (rejected)
                └→ QUEUED        └→ RETRYING → DEAD_LETTER → (ops retry / reverse)
```
- Worker polls `earth_settlements` where `state=QUEUED AND next_retry_at<=now`, with exponential backoff + jitter.
- Each attempt is signed (HMAC) with a sequence number — replay protection. Earth "ack" is simulated by a mock Earth service (separate Spring profile / WireMock) that delays by sampled latency.
- **Reconciliation job** (hourly): compare Mars `EARTH_CLEARING` balance vs Earth mock's balance; alert on drift. This is a real banking control.

### 9.3 Recording latency spikes & performance (your explicit ask)
**What to record (per Earth transfer, per leg):**
| Metric | Type | Why |
|---|---|---|
| `earth_leg_latency_ms` (queued→in-transit→received) | Histogram | Core latency story |
| `queue_wait_ms` (initiated→first attempt) | Histogram | Blackout impact |
| `settlement_total_ms` (initiated→settled) | Histogram | User-visible time |
| `attempts_total` | Counter | Retry health |
| `queue_depth` | Gauge | Ops dashboard |
| `ledger_write_ms`, `transfer_api_ms` | Histogram | Internal performance (p50/p95/p99) |
| `http_requests_total{status}` | Counter | API health |

**How:**
- **Micrometer + Prometheus** in Spring Boot (`/actuator/prometheus`), **Grafana** dashboards (Earth-link latency, queue depth, API p99, ledger throughput).
- **Structured logs** (JSON, `traceId` on every request, MDC propagation to async workers).
- **DB table `latency_metrics`** for business-level analysis (join to transfer for UI timeline) — metrics for ops, table for product.
- **Spike detection:** Grafana alert if p95 `earth_leg_latency_ms` > 2× baseline for 5 min; log a `LATENCY_SPIKE` event with context (distance, relay, dust-storm flag).
- **Load testing:** k6 or Gatling — internal transfers (target: p95 < 200ms, 500 rps on laptop), Earth queue throughput. Record results in `docs/performance.md` with before/after numbers. Interviewers love *measured* numbers.

### 9.4 Failure modes to handle (checklist)
Duplicate Earth submission (idempotency + Earth dedupe by `earth_ref`) · Earth ack lost (reconciliation + status query) · Partial failure (money in `EARTH_CLEARING`, never lost) · Clock skew (sequence numbers) · Poison message (DLQ after N attempts) · Blackout (queue + UI honesty).

---

## 10. Frontend architecture (React)

- **Stack:** React 18 + TypeScript + Vite, React Router, TanStack Query (server state), Zustand (client state), Tailwind CSS + shadcn/ui-style components.
- **Pages:** Login/Register → Onboarding (KYC wizard) → Dashboard → Accounts → Transfers (internal/earth/scheduled) → Transfer detail (journey timeline) → Cards → Statements → Earth Link (latency + queue + blackout calendar) → Settings. Admin: Earth Queue, Reconciliation.
- **Key components:** `BalanceCard`, `TransferJourney` (animated Mars→Earth timeline), `EarthLinkStatusPill`, `LatencyChart` (Recharts), `LedgerTable` (cursor pagination), `CardVisual` (flip/freeze).
- **API layer:** Typed client generated from OpenAPI (openapi-typescript), interceptors for JWT refresh + `Idempotency-Key` generation (uuid per form submit, reused on retry).
- **UX details:** Optimistic UI only where safe (freeze card), never for money. Every money action shows amount + currency + value date before confirm. Empty/error/loading states designed, not afterthoughts.
- **A11y & i18n:** Semantic HTML, focus states, `prefers-reduced-motion`, numbers formatted with `Intl.NumberFormat`. (i18n: en-GB first — you're in Solihull.)

---

## 11. Non-functionals: security, compliance, observability

| Area | MVP approach |
|---|---|
| **Security** | Argon2id, JWT rotation, RBAC, rate limits, audit log, no secrets in git, dependency scanning (Dependabot) |
| **Compliance (simulated)** | KYC before account activation, AML velocity limits, sanctions list check (mock), data retention + export (GDPR-style), audit trail immutable |
| **Reliability** | Outbox pattern, DLQ, reconciliation, health/readiness probes, graceful shutdown |
| **Observability** | JSON logs + traceId, Prometheus/Grafana, alert rules, `docs/runbook.md` (what to do when Earth queue spikes) |
| **Testing** | Unit (domain invariants), integration (Testcontainers Postgres), contract (OpenAPI), E2E (Playwright, critical money paths), chaos (kill Earth mock mid-transfer) |
| **CI/CD** | GitHub Actions: build → test → Docker image → deploy (local Compose or cloud). Trunk-based, small PRs. |

---

## 12. Early problems — resolve NOW or struggle later

> Print this. Every item here has bitten a real team.

| # | Problem | If you ignore it | Fix now |
|---|---|---|---|
| 1 | **Money as float/double** | 0.1+0.2 bugs, reconciliation fails | Integer minor units everywhere; `BigDecimal` only for FX rates |
| 2 | **Mutable balance, no ledger** | Can't prove where money went; audit fails | Double-entry from day 1; balance derived |
| 3 | **No idempotency** | Double-click / retry = double payment | `Idempotency-Key` + unique DB constraint |
| 4 | **Synchronous Earth calls** | Requests hang 44 min; timeouts; lost money | Async queue + state machine + outbox |
| 5 | **No audit log** | "Who changed this limit?" — unanswerable | Append-only `audit_log` on every mutation |
| 6 | **Race on balance** | Two concurrent transfers overdraw | Row locks in ID order + optimistic locking |
| 7 | **Timezone/sol confusion** | Wrong value dates, cut-off bugs | Store UTC instants; explicit `value_date` |
| 8 | **Editing history** | Reversals destroy audit trail | Corrections = new compensating entries |
| 9 | **Auth afterthought** | Retrofit security = rewrite | JWT + RBAC + refresh rotation in week 1 |
| 10 | **No reconciliation** | Silent drift between Mars & Earth | Hourly recon job + report from MVP |
| 11 | **Big-bang microservices** | Distributed txns, debugging hell | Modular monolith; extract later |
| 12 | **No observability** | "It was slow" — no data | Metrics/logs/traces from first endpoint |
| 13 | **Schema without migrations** | "Works on my machine" DB drift | Flyway from first table |
| 14 | **Frontend calls localhost** | Preview/deploy breaks | Relative URLs + env-based API base |
| 15 | **No runbook** | 3am "Earth queue is stuck" panic | `docs/runbook.md` with alerts + actions |

---

## 13. Questions to answer before you code

**Product:** Who is the first user? What is the single "wow" demo moment? (Answer: Earth transfer journey timeline.) What does "done" mean for MVP?
**Domain:** What are the exact limits (per-transfer, daily, Earth)? What happens on insufficient funds vs account frozen vs KYC pending? What is the fee model (zero at MVP — say so)?
**Money:** Which accounts can debit/credit which? What are the clearing/suspense accounts? What is the Earth FX source and fallback?
**Time:** What is the MTC cut-off? How are scheduled transfers valued across sols? What is the blackout calendar source?
**Tech:** Postgres version? JPA or JDBC for ledger writes (consider JDBC for control)? Redis failure mode (degrade gracefully)? Kafka now or later (later — outbox first)?
**Ops:** What are the SLOs (internal p95 < 200ms, Earth settlement p95 < 45 min excl. blackout)? Who is paged when recon fails?
**Security/compliance:** What PII do we store? How long? How does a user export/delete their data?

Write answers in `docs/decisions.md` (ADRs — Architecture Decision Records). Interviewers *love* ADRs.

---

## 14. Roadmap & MVP definition of done

| Phase | Deliverable | Exit criteria |
|---|---|---|
| **0. Foundations** | Repo, Docker Compose (Postgres, Redis), Flyway, auth, CI | Login works; health checks green |
| **1. Ledger core** | Accounts, double-entry, internal transfers, idempotency | Property tests: ledger always balances; concurrent transfer test passes |
| **2. Earth link** | Queue, worker, mock Earth, state machine, latency metrics | Earth transfer settles end-to-end; blackout queues correctly |
| **3. Cards + statements** | Issuance, freeze, limits, exports | Card auth flow + statement PDF/CSV |
| **4. React SPA** | All pages, journey timeline, Earth Link dashboard | E2E Playwright passes on money paths |
| **5. Hardening** | Grafana, alerts, load tests, runbook, README | p95 numbers recorded; recon report clean |

**MVP done =** A new user can onboard, open an account, send Sols internally (instant), send Sols to Earth (tracked through the journey), freeze a card, and export a statement — with every step audited, idempotent, and visible in Grafana.

---

## 15. Interview playbook

### 15.1 The 60-second pitch
> "Bank of Mars is a core-banking platform I built with Spring Boot and React. The interesting problem is that Earth is 3–22 minutes away, so Earth transfers can't be synchronous. I modelled that with an async settlement queue, a state machine, and reconciliation — while internal Mars transfers are instant via a double-entry ledger. I used idempotency keys, the outbox pattern, and row locking to keep money correct under retries and concurrency, and I instrumented everything with Prometheus so I can show p95 latency and queue depth live."

### 15.2 Likely questions & strong answers
| Question | Answer sketch |
|---|---|
| Why double-entry? | Balances derived from immutable entries; audit + reconciliation; corrections via reversal |
| How do you prevent double payments? | Idempotency-Key + unique constraint + same-tx response storage; Earth dedupe by ref |
| How do you handle 22-min latency? | Async queue, state machine, outbox, backoff, DLQ, recon; never hold a tx open |
| Race condition on balance? | `SELECT FOR UPDATE` in ID order (deadlock-free) + optimistic locking; test with concurrent transfers |
| How does it scale? | Modular monolith → extract earthlink; ledger partitioned by account/date; cursor pagination; read replicas later |
| Money as float? | Never — integer minor units; `BigDecimal` only for rates |
| What if Earth ack is lost? | Status query + reconciliation job; money sits in `EARTH_CLEARING` until confirmed |
| How do you observe spikes? | Micrometer histograms, Grafana p95 alerts, `latency_metrics` table, traceId logs |
| Why not microservices/Kafka day 1? | Complexity budget; outbox gives reliability without broker ops; extract when needed |
| Security? | Argon2id, JWT rotation, RBAC, rate limits, audit log, secrets management |

### 15.3 Numbers to quote (measure these — don't invent)
Internal transfer p95 · Earth settlement p95 (excl. blackout) · Queue depth during blackout · Ledger entries/sec in load test · Test coverage on ledger/payments modules.

### 15.4 Demo script (2 minutes)
1. Onboard → open account (show KYC + audit). 2. Internal transfer (instant, show ledger entries). 3. Earth transfer (show journey timeline + Grafana latency). 4. Trigger blackout (show queueing + honest UI). 5. Freeze card. 6. Reconciliation report (clean).

---

## 16. Glossary
**Sol** Martian day (24h 37m) · **MTC/MSD** Mars time / sol date · **Double-entry** every movement debits + credits equally · **Idempotency** same request twice = same result · **Outbox** DB table for reliable events · **DLQ** dead-letter queue for poison messages · **Reconciliation** comparing two ledgers to find drift · **Value date** when money is effective · **Cut-off** time after which value moves to next business day · **Suspense/clearing** holding accounts for money in flight · **KYC/AML** know-your-customer / anti-money-laundering · **p95** 95th percentile latency.

---

*Next steps: review `db/schema.sql` and `api/openapi.yaml` in this pack, pick the logo, then start Phase 0. Good luck — this project will carry your interviews.*
