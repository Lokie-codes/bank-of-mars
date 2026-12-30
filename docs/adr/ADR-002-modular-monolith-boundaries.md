# ADR-002: Modular Monolith with Enforced Package Boundaries

- **Status:** Accepted
- **Date:** 2026-12-24
- **Supersedes:** Baseline ADR-002

## Context
A solo builder shipping a banking core does not benefit from microservices: distributed transactions across services would expose money invariants to unnecessary network partitions and operational overhead. However, claiming "modular monolith" without defining exact packages and dependency rules creates a big ball of mud.

## Decision
Deploy **one Mars-side Spring Boot 3 application** (Java 21) paired with an independent **simulated Earth correspondent service/database** (`earth_correspondent.sql`). Inside the Mars application, enforce strict compile-and-test module boundaries via **ArchUnit** in CI:

```text
com.bankofmars
├── shared        # Money, Currency, ValueDate, DomainException, Clock port, HashUtils, PaginationSupport, EarthRestClientFactory (no internal deps)
├── time          # Allison & McEwen (2000) MTC/MSD/LMST, ephemeris, cut-off, conjunction_calendar (no internal deps)
├── config        # BomProperties, RuntimeBeansConfig, MetricsConfig, JdbcSessionConfig, OpenApiConfig
├── bootstrap     # DevDemoDataSeeder (gated strictly behind dev/demo profiles)
├── auth          # Argon2id, JWT, refresh_tokens, user_roles, login lockout, ownership guard, Redis rate limiter
├── ledger        # Chart of Accounts, immutable journal posting, balance query, idempotency & IdempotentTxRunner
├── transfer      # Quotes, M2M instant, M2E/E2M creation, cancel, reversal, read/journey service, state machine
├── settlement    # earth_settlements SKIP LOCKED worker, Ed25519 signing/ACK verification, wire client, DLQ, KeyRing admin
├── compliance    # Sanctions screening (creation + T+0 re-screen), AML velocity alerts, erasable transfer_notes
├── recon         # Bilateral gross reconciliation, Earth sync, SUSPENSE breaks, reserve attestations
├── outbox        # outbox_events + notifications services and standalone controllers
├── audit         # Append-only non-PII audit_log + maker_checker_approvals + ApprovalController
├── status        # Public /status read model & windowed SLO metrics (strictly read-only)
├── analytics     # Staff-only SQL-backed KPI, volume, latency percentile, colony, and status analytics
└── observability # Bounded 2,000-entry structured log ring buffer, JSON Logback layout, /logs & /audit APIs
```

**Allowed dependency rules (ArchUnit-enforced):**
- `shared` and `time` depend on nothing internal.
- Only `ledger` may insert into `ledger_entries` or mutate `accounts.balance_minor`.
- Zero direct calls to `Instant.now()` or `LocalDate.now()` outside `shared`'s `Clock` adapter.
- `transfer` orchestrates `ledger`, `time`, `compliance`, `outbox`, `audit` — never accesses `settlement` worker internals.
- `settlement` depends on `transfer` (state transitions via port), `time`, `compliance` (T+0 re-screen), `ledger` (clearing/settlement postings), and `outbox`.
- `status` is strictly read-only.
- **No cycles** between top-level modules (`slices().matching("com.bankofmars.(*)..").should().beFreeOfCycles()`).

## Alternatives Considered
- **Microservices from day one:** Rejected — premature distributed-systems tax, 2PC hazards, slow solo velocity.
- **Unstructured layered MVC (`controller/service/repository`):** Rejected — encourages ledger bypass and makes extracting `settlement` later painful.

## Consequences
- First future extraction candidate remains `settlement` (already decoupled via `earth_settlements` and ports).
- Cross-planet separation is real from day one (two separate databases, zero shared joins).
