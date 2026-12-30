# `bom-earth-correspondent`

Independent Spring Boot 3.4.5 service (`0.1.0-SNAPSHOT`, Java 21) simulating the Earth-side correspondent bank with its own PostgreSQL database and balanced double-entry clearing ledger. Communicates with `bom-mars-core` solely via Ed25519-signed `bom-wire-contract` envelopes.

## Endpoints

| Path | Method | Purpose |
| --- | --- | --- |
| `/internal/wire/receive` | `POST` | Verifies JSON integrity, `payloadSha256`, and Ed25519 signature against `earth_signing_keys` (fail-closed by default), deduplicates `earth_ref`, and posts gross clearing journals |
| `/internal/recon/snapshot` | `GET` | Exposes bilateral reconciliation snapshot |
| `/internal/fault` | `GET` / `POST` | Chaos & moratorium fault injector — `@Profile({"dev", "demo", "test", "load"})` only (never active in `prod`) |

Flyway migrations live under `src/main/resources/db/migration/` (`V1__earth_baseline.sql`, `V2__earth_balanced_trigger_and_keys.sql`, `V3__earth_clearing_contra.sql`).

## Ports & Profiles

- **HTTP port:** `SERVER_PORT` (default `8081`; same in Docker Compose).
- **Management port (`prod`):** `MANAGEMENT_PORT` (default `9092`), with `management.endpoint.health.show-details: when_authorized`.
- **`application-prod.yml`:** removes all dev credential fallbacks (`earth_app_dev`, `earth_owner_dev`), disables Swagger/OpenAPI (`SPRINGDOC_ENABLED:false`), enforces `earth.require-known-key: true`, isolates Actuator onto port `9092`, and defaults tracing sampling to `0.05`.

## Required Production Environment Variables

`EARTH_DB_URL`, `EARTH_DB_APP_USER`, `EARTH_DB_APP_PASSWORD`, `EARTH_DB_OWNER_USER`, `EARTH_DB_OWNER_PASSWORD`, `MARS_BASE_URL`, `EARTH_TRUSTED_MARS_KEY_ID`, `EARTH_TRUSTED_MARS_PUBLIC_KEY_B64`.

Optional overrides: `SERVER_PORT` (`8081`), `MANAGEMENT_PORT` (`9092`), `SPRINGDOC_ENABLED` (`false`), `BOM_TRACING_SAMPLING` (`0.05`).

On startup, `EarthTrustedKeyBootstrap` registers `EARTH_TRUSTED_MARS_KEY_ID` / `EARTH_TRUSTED_MARS_PUBLIC_KEY_B64` into `earth_signing_keys` so strict `earth.require-known-key=true` verification works without cross-database access.

## Tests

```bash
mvn -f backend/pom.xml -pl bom-earth-correspondent test -B
```
