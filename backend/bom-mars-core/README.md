# `bom-mars-core`

Spring Boot 3.4.5 modular monolith (`0.1.0-SNAPSHOT`, Java 21) serving the Mars-side banking ledger, Mars24 ephemeris timekeeping, auth/RBAC, transfers, settlement worker, compliance, reconciliation, audit trail, and analytics.

## Module Boundaries

| Group | Packages | Access / Prefix |
| --- | --- | --- |
| Public telemetry | `status`, `time` | `/api/v1/status`, `/api/v1/time/**`, `/api/v1/earth-link/**`, `/api/v1/track/**` |
| Core banking | `auth`, `ledger`, `transfer`, `compliance` | `/api/v1/auth/**`, `/api/v1/accounts/**`, `/api/v1/funding-instruments/**`, `/api/v1/transfers/**`, `/api/v1/notifications/**` |
| Async wire & settlement | `settlement`, `outbox`, `recon` | `/internal/wire/**` (Ed25519 signature-verified, fail-closed) |
| Ops & governance | `analytics`, `audit`, `observability` | `/api/v1/admin/**`, `/api/v1/analytics/**`, `/api/v1/logs`, `/api/v1/audit` (`OPS`/`ADMIN`/`AUDITOR`) |
| Platform | `config`, `shared`, `bootstrap` | Config, `Currency`/`Money`, `Clock`, dev/demo seeders |

Enforced by `ArchitectureRulesTest`: acyclic modules, no direct `Instant.now()`/`System.currentTimeMillis()`, read-only `status`, and no floating-point money fields. Authoritative schema: `src/main/resources/db/migration/` (`V1__mars_baseline.sql`, `V2__mars_constraints_and_indexes.sql`).

## Profiles

| Profile | Intended Use | Key Overrides |
| --- | --- | --- |
| *(default)* | Safe baseline | `expose-prometheus-publicly=false`, `refresh-cookie-enabled=false`, `require-known-key=true`, `fail-closed-rate-limit=true` |
| `dev` / `demo` / `load` | Local only | Enables public `/actuator/prometheus` scraping for Compose Prometheus; `demo` seeds accounts and relaxes rate limits |
| `prod` | Production | Zero dev fallbacks, `SPRINGDOC_ENABLED=false`, Actuator on `MANAGEMENT_PORT` (`9091`), `refresh-cookie-enabled=true`, tracing `0.05` |

## Production Environment Variables

| Variable | Required | Default (`prod`) | Notes |
| --- | :---: | --- | --- |
| `MARS_DB_URL`, `MARS_DB_APP_USER`, `MARS_DB_APP_PASSWORD` | Yes | — | Non-owner runtime DB role (`bom_app`) |
| `MARS_DB_OWNER_USER`, `MARS_DB_OWNER_PASSWORD` | Yes | — | Flyway migration role |
| `REDIS_HOST` / `REDIS_PORT` | Yes / No | `—` / `6379` | Fail-closed rate limiter |
| `EARTH_BASE_URL` | Yes | — | Correspondent wire endpoint |
| `BOM_CORS_ALLOWED_ORIGINS` | Yes | — | Comma-separated explicit origins |
| `MARS_WIRE_KEY_ID`, `MARS_WIRE_PRIVATE_KEY_B64`, `MARS_WIRE_PUBLIC_KEY_B64` | Yes | — | Ed25519 signing identity |
| `SERVER_PORT` / `MANAGEMENT_PORT` | No | `8080` / `9091` | Compose maps host `18080` → `8080` |
| `SPRINGDOC_ENABLED` | No | `false` | Keeps Swagger/OpenAPI off in `prod` |
| `BOM_REFRESH_COOKIE_ENABLED` | No | `true` | `HttpOnly; Secure; SameSite=Strict` `bom_refresh` cookie |
| `BOM_TRACING_SAMPLING` | No | `0.05` | OTel trace sampling ratio |

## Refresh-Token Cookie Behavior (`bom_refresh`)

When `BOM_REFRESH_COOKIE_ENABLED=true`:
- `POST /api/v1/auth/login` and `/refresh` emit `Set-Cookie: bom_refresh=...; Path=/api/v1/auth; HttpOnly; Secure; SameSite=Strict`.
- `POST /api/v1/auth/refresh` accepts either JSON `refreshToken` (preferred if both are sent) or the `bom_refresh` cookie.
- `POST /api/v1/auth/logout` clears `bom_refresh` with `Max-Age=0`.
- `POST /api/v1/auth/register` returns `202 Accepted` without issuing tokens or cookies (anti-enumeration).

## Test Commands

```bash
# Unit, ArchUnit, jqwik & MockMvc
mvn -f backend/pom.xml -pl bom-mars-core -am test -B

# Full Testcontainers IT & chaos suite (requires Docker)
mvn -f backend/pom.xml -pl bom-mars-core -am verify -Pit -B "-Dit.test=**/*IT,!**/*StressBenchmarkHarnessIT" "-Dfailsafe.failIfNoSpecifiedTests=false"
```
