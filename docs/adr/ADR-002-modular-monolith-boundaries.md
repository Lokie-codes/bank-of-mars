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
├── shared        # Money, Currency, ValueDate, DomainException, Clock port (no deps)
├── time          # Allison & McEwen (2000) MTC/MSD/LMST, ephemeris, cut-off, conjunction_calendar
├── auth          # Argon2id, JWT, refresh_tokens, user_roles, login lockout, ownership guard
├── ledger        # Chart of Accounts, immutable journal posting (JDBC/jOOQ), balance query
├── transfer      # Quotes, M2M instant, M2E/E2M creation, cancel, reversal, state machine
├── settlement    # earth_settlements SKIP LOCKED worker, Ed25519 signing, wire client, DLQ
├── compliance    # Sanctions screening (creation + T+0 re-screen), AML velocity alerts
├── recon         # Bilateral gross reconciliation, SUSPENSE breaks, reserve attestations
├── outbox        # outbox_events polling publisher + W3C traceId propagation
├── audit         # Append-only non-PII audit_log + maker_checker_approvals
└── status        # Public /status read model & windowed SLO metrics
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
