# Architecture Decision Records (ADRs) — Bank of Mars

Write one ADR per decision. Interviewers love these. Start with:

## ADR-001: Currency = Martian Sol (MCR), integer minor units
- **Context:** Need a native currency; float money causes rounding bugs.
- **Decision:** MCR, 1 Sol = 100 centi-sols, BIGINT minor units, NUMERIC for FX.
- **Consequences:** All money math is exact; API uses amountMinor integers.

## ADR-002: Modular monolith first, extract Earth-link later
- **Context:** Team of one; microservices add distributed-transaction complexity.
- **Decision:** Single Spring Boot app, strict module boundaries.
- **Consequences:** Fast iteration; clear extraction path for earthlink module.

## ADR-003: Earth transfers are async (202 + state machine)
- **Context:** 3–22 min one-way latency + blackouts make sync calls impossible.
- **Decision:** Queue + worker + outbox + reconciliation; money held in EARTH_CLEARING.
- **Consequences:** Honest UX (journey timeline); no hung transactions.

## ADR-004: Double-entry ledger, immutable entries
- **Context:** Must prove every Sol; corrections must not rewrite history.
- **Decision:** Balanced debit/credit entries; reversals are new entries.
- **Consequences:** Balances derived; audit + reconciliation built-in.

## ADR-005: Idempotency-Key on all money POSTs
- **Context:** Retries (UI double-click, network) must not double-pay.
- **Decision:** Header + unique DB constraint + stored response in same tx.
- **Consequences:** Safe retries; 409 on key reuse with different body.

## ADR-006: Store UTC instants, explicit Mars value_date
- **Context:** Sol ≠ day (24h 37m); cut-offs defined in MTC.
- **Decision:** TIMESTAMPTZ + Instant in Java; value_date as DATE (sol date).
- **Consequences:** No timezone bugs; clear business dating.

## ADR-007: Outbox pattern before Kafka
- **Context:** Need reliable events without broker ops overhead.
- **Decision:** outbox_events table + polling publisher; Kafka later if needed.
- **Consequences:** No lost events; easy migration path.
