# Bank of Mars — Backend

Multi-module Java 21 / Spring Boot 3.4.5 backend (`0.1.0-SNAPSHOT`) implementing a dual-planet core banking platform with strict double-entry ledger invariants, Ed25519-signed interplanetary wire messages, and fail-closed production configuration.

## Modules

| Module | Artifact | Description |
| --- | --- | --- |
| [bom-wire-contract](./bom-wire-contract/README.md) | `bom-wire-contract` | Pure Java 21 + Jackson canonical wire envelope v1 and Ed25519 signing/verification (zero Spring/DB deps) |
| [bom-mars-core](./bom-mars-core/README.md) | `bom-mars-core` | Mars-side modular monolith (ledger, Mars24 timekeeping, auth, transfers, settlement worker, compliance, recon, audit, analytics) |
| [bom-earth-correspondent](./bom-earth-correspondent/README.md) | `bom-earth-correspondent` | Independent Earth correspondent bank simulator and separate PostgreSQL ledger |

Supporting directories (outside the Maven reactor):

- [`infra/`](./infra/docker-compose.yml) — local-dev Docker Compose stack (PostgreSQL x2, Redis, Prometheus, Grafana, Loki, Promtail, Tempo, OpenTelemetry Collector)
- [`bom-load-harness/`](./bom-load-harness/README.md) — k6 load scripts and runners

## Local Ports (Docker Compose)

| Service | Host Port | Container Port | Notes |
| --- | --- | --- | --- |
| Mars Core API | `18080` (`MARS_APP_HOST_PORT`) | `8080` | Direct `mvn spring-boot:run` defaults to `8080` unless `SERVER_PORT` is set |
| Earth Correspondent API | `8081` | `8081` | Internal wire & recon endpoints |
| Mars PostgreSQL | `15432` (`MARS_PG_HOST_PORT`) | `5432` | Authoritative schema via Flyway |
| Earth PostgreSQL | `15433` (`EARTH_PG_HOST_PORT`) | `5432` | Separate DB; zero cross-DB access |
| Redis | `6379` | `6379` | Distributed rate limiter |

## Production Profile (`application-prod.yml`)

Both runnable services ship an `application-prod.yml` activated via `SPRING_PROFILES_ACTIVE=prod`:

- **Fail-fast secrets:** all DB credentials, URLs, Redis host, peer URLs, CORS origins, and Ed25519 wire keys use explicit `${ENV_VAR}` placeholders with **no** dev fallbacks (`bom_app_dev`, `bom_owner_dev`, `earth_app_dev`, `earth_owner_dev`).
- **Management port separation:** Actuator endpoints bind to an internal port (`MANAGEMENT_PORT`, defaulting to `9091` for Mars Core and `9092` for Earth Correspondent) with `management.endpoint.health.show-details: when_authorized`.
- **Swagger/OpenAPI disabled:** `SPRINGDOC_ENABLED` defaults to `false` in `prod`.
- **Prometheus protection:** Mars Core gates `/actuator/prometheus` behind `bom.security.expose-prometheus-publicly` (default `false`; requires `OPS`, `ADMIN`, or `AUDITOR`). Only `dev`, `demo`, and `load` enable public scraping for local Compose Prometheus.
- **Refresh cookie mode:** Mars Core supports opt-in `HttpOnly; Secure; SameSite=Strict; Path=/api/v1/auth` refresh cookies via `BOM_REFRESH_COOKIE_ENABLED` (`bom.auth.refresh-cookie-enabled`, default `false`, `true` in `prod`).
- **Fail-closed defaults:** `bom.auth.fail-closed-rate-limit: true`, `mars.wire.require-known-key: true`, `earth.require-known-key: true`, and `management.tracing.sampling.probability: ${BOM_TRACING_SAMPLING:0.05}`.

> `application-demo.yml` and `docker-compose.yml` are strictly for local development and demos — never deploy them to production.

## Build & Test

Requirements: Java 21+, Maven 3.9+ (Docker required for `-Pit` Testcontainers suites).

```bash
# Unit, property (jqwik), and ArchUnit tests
mvn -f backend/pom.xml test -B

# Full integration suite (requires Docker), excluding noisy benchmark harness
mvn -f backend/pom.xml verify -Pit "-Dit.test=!StressBenchmarkHarnessIT" "-Dfailsafe.failIfNoSpecifiedTests=false" -B
```

## Architecture Guardrails

`bom-mars-core` enforces module boundaries, Clock injection (ADR-007), acyclic packages, and strict non-floating-point monetary fields via ArchUnit (`ArchitectureRulesTest`) covering `ledger`, `shared.domain`, `transfer`, `settlement`, `recon`, and `analytics` (only explicitly allowlisted Mars Sol Date timestamps, SLA percentage, and millisecond latency statistics may use `double`/`Double`).
