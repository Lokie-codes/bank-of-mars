# `bom-mars-core`

Spring Boot 3.4.5 modular monolith (`0.1.0-SNAPSHOT`, Java 21) hosting the Mars-side banking ledger, Mars24 timekeeping, authentication, transfer orchestration, settlement worker, compliance, reconciliation, outbox, audit trails, and analytics APIs.

## Packages

`analytics`, `audit`, `auth`, `bootstrap`, `compliance`, `config`, `ledger`, `observability`, `outbox`, `recon`, `settlement`, `shared`, `status`, `time`, `transfer`.

Key API prefixes:
- Public: `/api/v1/status`, `/api/v1/time/**`, `/api/v1/earth-link/**`, `/api/v1/track/**`
- Auth & banking: `/api/v1/auth/**`, `/api/v1/accounts/**`, `/api/v1/funding-instruments/**`, `/api/v1/transfers/**`, `/api/v1/notifications/**`
- Ops/Admin/Audit/Analytics (`OPS`, `ADMIN`, `AUDITOR`): `/api/v1/admin/**`, `/api/v1/analytics/**`, `/api/v1/logs`, `/api/v1/audit`
- Interplanetary wire: `/internal/wire/**` (Ed25519 signature verification; fails closed by default)

Flyway migrations live under `src/main/resources/db/migration/` (`V1__mars_baseline.sql`, `V2__mars_constraints_and_indexes.sql`) and are the authoritative Mars schema.

## Ports & Profiles

- **HTTP port:** Compose maps host port `18080` (`MARS_APP_HOST_PORT`) to container port `8080`. Direct Spring Boot runs use `SERVER_PORT` (default `8080`).
- **Management port (`prod`):** `MANAGEMENT_PORT` (default `9091`), with `management.endpoint.health.show-details: when_authorized`.
- **Profiles:**
  - `application.yml` — safe defaults (`bom.security.expose-prometheus-publicly: false`, `bom.auth.refresh-cookie-enabled: false`, `mars.wire.require-known-key: true`, `bom.auth.fail-closed-rate-limit: true`).
  - `application-dev.yml` / `application-demo.yml` / `application-load.yml` — local/benchmark profiles enabling unauthenticated `/actuator/prometheus` scraping for Compose Prometheus. `application-demo.yml` is strictly local/demo-only and must never run in production.
  - `application-prod.yml` — fail-fast production profile with zero dev credential fallbacks, Swagger/OpenAPI disabled (`SPRINGDOC_ENABLED:false`), management port isolation (`9091`), `bom.security.expose-prometheus-publicly: false`, `bom.auth.fail-closed-rate-limit: true`, `mars.wire.require-known-key: true`, `management.tracing.sampling.probability: ${BOM_TRACING_SAMPLING:0.05}`, and `bom.auth.refresh-cookie-enabled: ${BOM_REFRESH_COOKIE_ENABLED:true}`.

## Required Production Environment Variables

`MARS_DB_URL`, `MARS_DB_APP_USER`, `MARS_DB_APP_PASSWORD`, `MARS_DB_OWNER_USER`, `MARS_DB_OWNER_PASSWORD`, `REDIS_HOST`, `EARTH_BASE_URL`, `BOM_CORS_ALLOWED_ORIGINS`, `MARS_WIRE_KEY_ID`, `MARS_WIRE_PRIVATE_KEY_B64`, `MARS_WIRE_PUBLIC_KEY_B64`.

Optional overrides: `SERVER_PORT` (`8080`), `MANAGEMENT_PORT` (`9091`), `REDIS_PORT` (`6379`), `SPRINGDOC_ENABLED` (`false`), `BOM_REFRESH_COOKIE_ENABLED` (`true` in `prod`, `false` by default), `BOM_TRACING_SAMPLING` (`0.05`).

## Refresh-Token Cookie Mode (`bom_refresh`)

Controlled by `bom.auth.refresh-cookie-enabled` (`BOM_REFRESH_COOKIE_ENABLED`, default `false`; `true` in `application-prod.yml`):

- When enabled, `POST /api/v1/auth/login` and `POST /api/v1/auth/refresh` emit `Set-Cookie: bom_refresh=<token>; Path=/api/v1/auth; Max-Age=<ttl>; HttpOnly; Secure; SameSite=Strict`, and `POST /api/v1/auth/logout` clears it with `Max-Age=0`.
- `POST /api/v1/auth/refresh` accepts either the JSON body `refreshToken` (preferred if both are sent) or the `bom_refresh` cookie.
- `POST /api/v1/auth/register` intentionally returns `202 Accepted` without issuing tokens or cookies (anti-enumeration).

## Tests

```bash
# Unit, ArchUnit, jqwik, and MockMvc tests
mvn -f backend/pom.xml -pl bom-mars-core test -B

# Full integration suite (requires Docker)
mvn -f backend/pom.xml -pl bom-mars-core verify -Pit "-Dit.test=!StressBenchmarkHarnessIT" "-Dfailsafe.failIfNoSpecifiedTests=false" -B
```
