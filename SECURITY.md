# Security Policy

## Supported Versions

Bank of Mars is currently maintained on the default branch (`master`). No tagged Git releases have been published yet.

| Component | Current Version | Supported |
| --- | --- | --- |
| Backend (`backend/`) | `0.1.0-SNAPSHOT` (`master`) | Yes |
| Frontend (`frontend/`) | `1.0.0` (`master`) | Yes |
| OpenAPI contract (`docs/api/openapi.yaml`) | `2.2.0` (`master`) | Yes |
| Earlier commits | Prior revisions | No |

## Reporting a Vulnerability

Please **do not** disclose security vulnerabilities in public GitHub issues or pull requests.

Report vulnerabilities privately through **GitHub Security Advisories**:

- Open a private draft advisory at `https://github.com/Lokie-codes/bank-of-mars/security/advisories/new`.

When reporting, please include:

- Affected component, file path, endpoint, or workflow.
- Reproduction steps or a minimal proof of concept.
- Expected vs. actual behavior and potential impact.
- Suggested remediation (if known).

Initial triage is handled on a best-effort basis (typically within 5 business days for a solo-maintained repository).

## Local Development vs. Production Posture

- **Docker Compose is local-dev/demo only.** `backend/infra/docker-compose.yml` binds host ports to `127.0.0.1`, ships fallback development database/Grafana credentials, defaults `SPRING_PROFILES_ACTIVE=dev`, leaves `EARTH_REQUIRE_KNOWN_KEY=false` unless Ed25519 keys are supplied, runs Tempo as `user: "0:0"` for local volume permissions, and mounts `/var/run/docker.sock:ro` into Promtail for container log discovery. Do not deploy Compose directly to production.
- **Production profile (`application-prod.yml`).** Real deployments must run with `SPRING_PROFILES_ACTIVE=prod`, supply non-default secrets and PostgreSQL credentials explicitly (fail-fast startup without dev fallbacks), disable Swagger/OpenAPI (`SPRINGDOC_ENABLED=false`), isolate Actuator/Prometheus onto dedicated internal management ports, enable strict Ed25519 key verification (`MARS_WIRE_REQUIRE_KNOWN_KEY=true` and `EARTH_REQUIRE_KNOWN_KEY=true`), keep rate limiting fail-closed, and consider enabling `BOM_REFRESH_COOKIE_ENABLED=true` so refresh tokens travel in `HttpOnly; Secure; SameSite=Strict` cookies instead of `sessionStorage`.
- **Client-side demo mode.** Setting `VITE_DEMO_MODE=true` serves synthetic browser-side data with no live backend or real authentication. Never treat demo mode as a security boundary.
- **Container images & actions.** GitHub Actions workflows pin actions to verified commit SHAs, and Dockerfiles run application processes as non-root user `bom`. Production image pipelines should additionally pin base image tags by immutable `@sha256` digest and scan built images before deployment.
