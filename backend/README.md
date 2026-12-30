# Backend (`backend/`)

Multi-module **Java 21 / Spring Boot 3.4.5** Maven reactor (`0.1.0-SNAPSHOT`) implementing a two-planet core banking platform with immutable double-entry ledgers, Ed25519-signed async settlement, and fail-closed production defaults.

```text
bom-mars-core ──┐
                ├──▶ bom-wire-contract  (canonical JSON + Ed25519, zero Spring/DB deps)
bom-earth-corr. ┘
```

## Modules & Supporting Directories

| Path | Role | Runtime Port (Compose / Direct) | Mgmt Port (`prod`) |
| --- | --- | --- | --- |
| [bom-wire-contract](bom-wire-contract/README.md) | Canonical `WireEnvelope` v1 codec & Ed25519 key-ring library | — | — |
| [bom-mars-core](bom-mars-core/README.md) | Mars modular monolith (ledger, auth, transfers, settlement, recon, analytics, audit) | `18080` / `8080` | `9091` |
| [bom-earth-correspondent](bom-earth-correspondent/README.md) | Independent Earth clearing bank simulator & fault injector | `8081` / `8081` | `9092` |
| [bom-load-harness](bom-load-harness/README.md) | `k6` load scenarios, Bash/PowerShell runners & local PG16 stress harness | — | — |
| [infra/](infra/docker-compose.yml) | Local-dev Compose stack (PG16 ×2, Redis 7, OTel, Tempo, Loki, Prometheus, Grafana) | `15432`, `15433`, `6379`, `3000`… | — |

## Commands

Requires **Java 21+**, **Maven 3.9+**, and **Docker** (for Compose / `-Pit` Testcontainers).

```bash
# Unit, jqwik property & ArchUnit tests
mvn -f backend/pom.xml test -B

# Full integration & chaos suite (excludes noisy StressBenchmarkHarnessIT)
mvn -f backend/pom.xml verify -Pit -B "-Dit.test=**/*IT,!**/*StressBenchmarkHarnessIT" "-Dfailsafe.failIfNoSpecifiedTests=false"

# Single test class
mvn -f backend/pom.xml -pl bom-mars-core -am "-Dtest=SharedDomainEnumsTest" "-Dsurefire.failIfNoSpecifiedTests=false" test -B
```

## Production Hardening Contract

Both runnable services ship `application-prod.yml` (`SPRING_PROFILES_ACTIVE=prod`):

- **Fail-fast config:** No dev DB/secret fallbacks — missing required env vars abort startup.
- **Surface isolation:** Swagger/OpenAPI disabled (`SPRINGDOC_ENABLED=false`), Actuator moved to internal `MANAGEMENT_PORT`, and `/actuator/prometheus` restricted to `OPS`/`ADMIN`/`AUDITOR` unless `bom.security.expose-prometheus-publicly=true` (local `dev`/`demo`/`load` only).
- **Fail-closed defaults:** Rate limiting, wire signature verification, and known Ed25519 keys all fail closed. `application-demo.yml` and `docker-compose.yml` are strictly for local dev/demo.

## Guardrails

- **ArchUnit (`ArchitectureRulesTest`):** Enforces acyclic top-level packages, `Clock` injection ([ADR-007](../docs/adr/ADR-007-timekeeping-and-ephemeris.md)), read-only `status`, and zero `float`/`double` fields across money domains (`ledger`, `shared.domain`, `transfer`, `settlement`, `recon`, `analytics` with an explicit non-money allowlist for MSD timestamps, SLA %, and latency stats).
- **Authoritative schema:** Flyway migrations under each service's `src/main/resources/db/migration/` own the schema; `docs/db/*.sql` files are reference snapshots only.
