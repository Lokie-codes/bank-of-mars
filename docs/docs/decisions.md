# Architecture Decision Records (ADRs) — Bank of Mars

One ADR per decision. These are design records — the system is not yet implemented.

## ADR-001: Currency = Martian Ares (ARS), integer minor units
- **Context:** Need a native currency. "Sol" was the initial candidate (the real Martian day name) but doubles as the *time* unit — "25 sols" would be ambiguous between money and time. Floating-point money causes rounding bugs.
- **Decision:** Martian **Ares**, code **ARS**, symbol **₳**; 1 Ares = 100 cents; `BIGINT` minor units; `NUMERIC(18,8)` for FX. 1 ARS pegged 1:1 to USD-equivalent via a fully reserved currency board (cf. Hong Kong dollar). Candidate comparison (Ares / Sol / Mars Dollar / Olympus) is documented in the Product & Engineering Design Document §4.
- **Consequences:** All money math is exact; API uses `amountMinor` integers; "sol" remains an unambiguous time unit; Ares are issued only against Earth-held reserves, and the reserve position is published.

## ADR-002: Modular monolith first, extract Earth-link later
- **Context:** Single builder; microservices add distributed-transaction complexity that would put money invariants at the mercy of network partitions.
- **Decision:** Single Spring Boot application with strictly enforced module boundaries (ArchUnit tests in CI). First extraction candidate: the Earth-link settlement engine, which is already asynchronous.
- **Consequences:** Fast iteration; clear extraction path; no distributed transactions on the money path.

## ADR-003: Interplanetary transfers are async (202 + state machine)
- **Context:** 3–22 min one-way light time plus ~2-week conjunction blackouts (every ~26 months) make synchronous calls across planets impossible.
- **Decision:** Settlement queue + worker + transactional outbox + reconciliation; both directions modelled (Mars→Earth **and** Earth→Mars); money in flight held in `EARTH_CLEARING`. Priority on recovery: personal/family transfers before bulk payroll.
- **Consequences:** Honest UX (parcel-style journey with published ETA); no hung transactions; queue sized and load-tested ("conjunction drain") for 14+ days of traffic.

## ADR-004: Double-entry ledger, immutable entries
- **Context:** Must prove every Ares; corrections must not rewrite history.
- **Decision:** Balanced debit/credit entries; balances derived (cached balance column must reconcile); reversals are new compensating entries; no UPDATE/DELETE grants on ledger entries in production.
- **Consequences:** Audit and reconciliation are built-in; "where is my money" is a query, not a support ticket.

## ADR-005: Idempotency-Key on all money POSTs
- **Context:** Retries (UI double-click, network replay, offline ATM sync) must not double-pay.
- **Decision:** Required header + unique DB constraint + stored response in the same transaction; interplanetary leg deduplicated at the correspondent by signed sequence number / `earth_ref`.
- **Consequences:** Safe retries everywhere, including offline replay; 409 on key reuse with a different body.

## ADR-006: Store UTC instants; explicit value dates on both calendars
- **Context:** A sol is 24 h 39 m 35 s — never assume 24 h. Cut-offs are defined in MTC (Mars Coordinated Time). Reconciliation across planets cannot trust timestamps (clock drift, relativity, undefined simultaneity).
- **Decision:** All instants stored as UTC (`TIMESTAMPTZ` / `Instant`); MTC, MSD and colony-local mean time (LMST) computed for display only. Every transfer carries an explicit `msd_value_date` (Mars Sol Date) plus Earth `value_date`. Money ordering defined by ledger **sequence numbers**, not timestamps. Cut-off application is a single pure, tested function. Conjunction calendar is data (seeded from published astronomy), not code.
- **Consequences:** No timezone or drifting-cut-off bugs; immutable business history on both calendars; blackout warnings and ETAs computable months ahead. *Known as the tri-temporal design: created instant + Earth value date + Mars value date.*

## ADR-007: Outbox pattern before Kafka
- **Context:** Need reliable events without broker operations overhead.
- **Decision:** `outbox_events` table + polling publisher behind an interface; traceId carried inside event payloads so traces survive the async boundary; Kafka only when consumer scale demands (≈1k events/s or multiple consumers).
- **Consequences:** No lost events; end-to-end tracing; configuration-change migration path to a broker.

## ADR-008: Offline banking via signed intent + quotas (the outpost rule)
- **Context:** Outposts and dust-storm seasons have patchy connectivity; a bank that needs the network excludes the people building the colony (Principle P8).
- **Decision:** ATMs and offline terminals authorise against locally synced quotas; the card signs the withdrawal locally; the signed intent replays against the same double-entry ledger on reconnect — safe by construction because every money API is idempotent.
- **Consequences:** Cash and card payments work through blackouts locally; offline activity reconciles like any other channel; no separate "offline system" to trust.

## ADR-009: The public status page is a product feature
- **Context:** With no deposit insurance or lender of last resort on Mars yet, trust must be engineered, not borrowed (Principle P7). Honesty about latency is itself the product promise (P2, P6).
- **Decision:** Unauthenticated `/status` publishing link state, settlement p95, queue depth, and the current reconciliation proof ("both planets agree as of sol N"). Reconciliation results are published, not just archived.
- **Consequences:** Observability work becomes customer-facing value; the reconciliation report doubles as the bank's trust artefact.
