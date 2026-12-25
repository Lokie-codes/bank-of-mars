# Bank of Mars

> **Design-stage repository (no application code yet).** Pre-implementation architecture, domain modeling, API contracts, database schemas, and operational specs — hardened before writing line one of code.

**Bank of Mars** is a two-planet core banking system built around one real physical constraint: Earth and Mars sit **3 to 22 minutes apart at the speed of light**, and every ~26 months (**779.94 days**) solar conjunction forces a ~2-week communications moratorium.

That constraint turns textbook banking engineering into first-class product features:
- **Zero lost money:** immutable double-entry ledger with explicit balance-sheet accounts (`RESERVE`, `ISSUANCE`, `EARTH_NOSTRO_USD`, separate gross `EARTH_CLEARING_OUT`/`IN`, `SUSPENSE`, `FEE_INCOME`).
- **No distributed-transaction fiction:** two independent PostgreSQL 16 ACID databases (Mars + Earth correspondent) joined by Ed25519-signed, sequenced, store-and-forward asynchronous settlement (`202 Accepted`) and bilateral reconciliation.
- **Mars never stops:** local Mars-to-Mars transfers run at full speed throughout a 14-sol conjunction blackout while cross-planet transfers queue safely with honest ETAs and priority-ordered, anti-starvation draining.

---

## Status

| Area | State |
|---|---|
| Architecture & ADRs | Ready for implementation ([docs/adr/](docs/adr/README.md)) |
| Database DDL (Mars + Earth) | Ready to boot on PostgreSQL 16 ([schema.sql](docs/db/schema.sql), [earth_correspondent.sql](docs/db/earth_correspondent.sql)) |
| API Contract (v1 MVP) | Specified in OpenAPI 3.0.3 ([openapi.yaml](docs/api/openapi.yaml)) |
| Ops, Economics, Legal & CX | Documented ([OPERATIONS_AND_ECONOMICS.md](docs/OPERATIONS_AND_ECONOMICS.md)) |
| QA & Adversarial Test Matrix | Documented ([TEST_STRATEGY.md](docs/TEST_STRATEGY.md)) |
| UI / UX / Branding / Motion | **Intentionally deferred** to a dedicated UI/UX design track (see [AUDIT_REPORT.md](docs/AUDIT_REPORT.md#uiux-handoff)) |
| Application Code | Not started — intentionally maturing the design first |

---

## Architecture at a Glance

```mermaid
flowchart LR
    EF[Earth Family / Employer] -->|HTTPS + Idempotency-Key| EB[Earth Correspondent DB]
    EB -->|Ed25519-signed batch<br/>seq + light-time 3-22 min| LINK((Deep-Space Link<br/>14-sol conjunction moratorium))
    LINK -->|Verified + deduped| MB[Mars Core Bank<br/>Modular Monolith · PG16]
    MB -->|Instant local ACID| COL[Colonist Accounts]
    MB -.->|Bilateral gross recon| RECON[Reconciliation & /status]
    EB -.->|Bilateral gross recon| RECON
```

---

## Documentation Map

- **[docs/PRODUCT_DESIGN.md](docs/PRODUCT_DESIGN.md)** — Canonical product & engineering design (vision, P1–P8 principles, `MRS` currency, Mars/Earth timekeeping, worked example, module boundaries, architecture, roadmap).
- **[docs/OPERATIONS_AND_ECONOMICS.md](docs/OPERATIONS_AND_ECONOMICS.md)** — Conjunction queue capacity math, window-based SLOs/error budgets, Mars-local DR/PITR, runbooks, P&L/unit economics, reserve yield & float policy, anti-Sybil priority tiers, CX/dispute ops, Legal/OST/GDPR/ISO, and science/physics engineering constraints.
- **[docs/TEST_STRATEGY.md](docs/TEST_STRATEGY.md)** — 10 `jqwik` ledger properties, crash/TOCTOU/deadlock/ack/boundary chaos matrix, offline/skew cases, and `k6` conjunction-drain plan.
- **[docs/adr/README.md](docs/adr/README.md)** — 12 Architecture Decision Records (Status, Context, Decision, Alternatives, Consequences).
- **[docs/db/schema.sql](docs/db/schema.sql)** & **[docs/db/earth_correspondent.sql](docs/db/earth_correspondent.sql)** — Executable PostgreSQL 16 DDL for both planets.
- **[docs/api/openapi.yaml](docs/api/openapi.yaml)** — OpenAPI 3.0.3 contract for the v1 MVP backend.
- **[docs/AUDIT_REPORT.md](docs/AUDIT_REPORT.md)** — Baseline 26-perspective audit (scores, brutal critiques, verified math, and UI/UX handoff).

---

## v1 MVP Scope vs. Deliberately Deferred

**In v1 (focused 2–4 week backend vertical slice):**
- Immutable double-entry ledger + `RESERVE`/`ISSUANCE` mint & burn + instant Mars-to-Mars transfers
- Async Mars→Earth and Earth→Mars settlement (`202 Accepted`), transactional outbox, `FOR UPDATE SKIP LOCKED` worker with leases/backoff/DLQ, Ed25519 signed & sequenced wire envelope with dual-key overlap
- Deterministic `MTC`/`MSD`/`LMST` time engine (Allison & McEwen 2000) + `conjunction_calendar` data loader + injectable virtual `Clock`
- Auth (Argon2id, JWT + rotating refresh, reuse detection), RBAC (`CUSTOMER`/`OPS`/`ADMIN`/`AUDITOR`), strict ownership checks, maker-checker admin overrides
- Bilateral gross reconciliation (`EARTH_CLEARING_OUT`/`IN` vs. Earth correspondent) + unauthenticated `GET /status` proof
- Proof harness: Testcontainers, `jqwik` property tests, ArchUnit boundary tests, Schemathesis contract tests, OTel/Prometheus/Grafana, `k6` conjunction-drain benchmark

**Deliberately deferred to Phase 2+ (designed for, not built in v1):**
- Multi-persona React SPA, visual design system, vector logo rework, and motion prototypes *(separate UI/UX thread)*
- Virtual/physical cards, PAN tokenization, PINs, and offline EMV/hardware-token cash *(see [ADR-012](docs/adr/ADR-012-offline-outpost-phase2.md))*
- Full KYC/OTP vendor integration, PDF exports, batch payroll UI, merchant acquiring, FX trading, and fractional-reserve lending

---

## Quick Verification (Pre-Code)

Once Docker Desktop is running, you can smoke-test both schemas locally on PostgreSQL 16:

```bash
docker run --rm -d --name bom-pg -e POSTGRES_PASSWORD=bom -p 5432:5432 postgres:16
docker exec -i bom-pg psql -U postgres -v ON_ERROR_STOP=1 < docs/db/schema.sql
docker exec -i bom-pg psql -U postgres -c "CREATE DATABASE earth_correspondent;"
docker exec -i bom-pg psql -U postgres -d earth_correspondent -v ON_ERROR_STOP=1 < docs/db/earth_correspondent.sql
docker stop bom-pg
```

---

## License

[MIT](LICENSE)
