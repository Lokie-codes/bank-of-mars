# Architecture Decision Records — Bank of Mars

All records reflect the **v2 architecture baseline (`2026-12-24`)**, now implemented across `bom-wire-contract`, `bom-mars-core`, and `bom-earth-correspondent` (see [IMPLEMENTATION_GUIDE.md](../IMPLEMENTATION_GUIDE.md)). Decisions will be updated to `Superseded` rather than deleted if future changes alter them.

| ID | Title | Status | Primary Concern |
|---|---|---|---|
| [ADR-001](ADR-001-currency-mrs.md) | Currency = Universal Credit (`UNI`), non-ISO 4217 private ticker | Accepted (updated 2026-12-30) | Currency & FX standards |
| [ADR-002](ADR-002-modular-monolith-boundaries.md) | Modular monolith with enforced package boundaries | Accepted | System topology |
| [ADR-003](ADR-003-async-settlement-and-outbox.md) | Async settlement queue vs. domain event outbox | Accepted | Async ownership & workers |
| [ADR-004](ADR-004-ledger-chart-of-accounts.md) | Double-entry ledger, normal balances & gross clearing | Accepted | Accounting & currency board |
| [ADR-005](ADR-005-concurrency-and-locking.md) | Ordered pessimistic locks & hot-row mitigation | Accepted | Money-path concurrency |
| [ADR-006](ADR-006-idempotency-lifecycle.md) | User-scoped idempotency lifecycle & 30-day TTL | Accepted | Safe retries & conjunction |
| [ADR-007](ADR-007-timekeeping-and-ephemeris.md) | Dual-calendar timekeeping & deterministic ephemeris | Accepted | Physics & Mars24 math |
| [ADR-008](ADR-008-interplanetary-wire-protocol-and-pki.md) | Mars↔Earth wire envelope, Ed25519 & dual-key rotation | Accepted | Interplanetary security |
| [ADR-009](ADR-009-settlement-finality-and-dlq.md) | Settlement finality, reversals, DLQ & priority tiers | Accepted | Legal/ops finality |
| [ADR-010](ADR-010-privacy-retention-and-compliance.md) | GDPR Art. 17(3)(b), PII separation & OST jurisdiction | Accepted | Privacy & legal model |
| [ADR-011](ADR-011-observability-and-public-status.md) | Observability split & conjunction-aware `/status` | Accepted | SRE & public trust |
| [ADR-012](ADR-012-offline-outpost-phase2.md) | Defer cards, offline EMV/ATM & batch payroll to Phase 2 | Accepted | Scope & outpost crypto |
