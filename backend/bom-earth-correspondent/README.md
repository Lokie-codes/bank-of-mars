# `bom-earth-correspondent`

Independent Spring Boot 3.4.5 service (`0.1.0-SNAPSHOT`, Java 21) modeling the Earth-side correspondent bank with its own PostgreSQL 16 ledger and zero shared database access with `bom-mars-core`.

## Endpoints

| Endpoint | Method | Purpose |
| --- | --- | --- |
| `/internal/wire/receive` | `POST` | Validates canonical JSON, `payloadSha256`, and Ed25519 signature against `earth_signing_keys` (fail-closed), deduplicates `earth_ref`, and posts gross clearing journals |
| `/internal/recon/snapshot` | `GET` | Returns bilateral clearing snapshot for reconciliation |
| `/internal/fault` | `GET` / `POST` | Chaos/moratorium fault injector — `@Profile({"dev", "demo", "test", "load"})` only; absent in `prod` |

Authoritative schema: `src/main/resources/db/migration/` (`V1__earth_baseline.sql`, `V2__earth_balanced_trigger_and_keys.sql`, `V3__earth_clearing_contra.sql`).

## Production Environment Variables (`application-prod.yml`)

| Variable | Required | Default (`prod`) | Notes |
| --- | :---: | --- | --- |
| `EARTH_DB_URL`, `EARTH_DB_APP_USER`, `EARTH_DB_APP_PASSWORD` | Yes | — | Non-owner runtime DB role (`earth_app`) |
| `EARTH_DB_OWNER_USER`, `EARTH_DB_OWNER_PASSWORD` | Yes | — | Flyway migration role |
| `MARS_BASE_URL` | Yes | — | Callback target for ACKs |
| `EARTH_TRUSTED_MARS_KEY_ID`, `EARTH_TRUSTED_MARS_PUBLIC_KEY_B64` | Yes | — | Bootstrapped into `earth_signing_keys` by `EarthTrustedKeyBootstrap` |
| `SERVER_PORT` / `MANAGEMENT_PORT` | No | `8081` / `9092` | Internal Actuator port isolation |
| `SPRINGDOC_ENABLED` | No | `false` | Disables Swagger/OpenAPI in `prod` |
| `BOM_TRACING_SAMPLING` | No | `0.05` | OTel trace sampling ratio |

## Tests

```bash
mvn -f backend/pom.xml -pl bom-earth-correspondent -am test -B
```
