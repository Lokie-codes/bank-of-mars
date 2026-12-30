# Contributing to Bank of Mars

Thanks for taking a look at **Bank of Mars**! Whether you are exploring the codebase or opening a PR, this guide covers the workflow and quality gates.

## Development Setup

### Backend (`backend/`)
- Requires **Java 21**, **Maven 3.9+**, and **Docker** (for Testcontainers / Compose).
- Start the local stack (`demo` profile with seeded accounts; `docker-compose.yml` binds host ports to `127.0.0.1` for local dev/demo only and defaults `MARS_APP_HOST_PORT` to `18080`):

  **PowerShell (Windows):**
  ```powershell
  $env:SPRING_PROFILES_ACTIVE = "demo"
  $env:MARS_APP_HOST_PORT = "18080"
  docker compose -f backend/infra/docker-compose.yml up -d --build
  ```

  **Bash (macOS/Linux):**
  ```bash
  SPRING_PROFILES_ACTIVE=demo MARS_APP_HOST_PORT=18080 \
    docker compose -f backend/infra/docker-compose.yml up -d --build
  ```

### Frontend (`frontend/`)
- Requires **Node.js 22+**.
- `.env.example` already defaults to `VITE_API_TARGET=http://127.0.0.1:18080`, matching Docker Compose and Playwright. Copy it to `.env.local` and start the dev server:

  **PowerShell (Windows):**
  ```powershell
  cd frontend
  Copy-Item .env.example .env.local
  npm ci
  npm run dev
  ```

  **Bash (macOS/Linux):**
  ```bash
  cd frontend
  cp .env.example .env.local
  npm ci
  npm run dev
  ```
- For a standalone static demo without Docker or a live backend, set `VITE_DEMO_MODE=true` in `.env.local` (runs the in-browser simulated Mars Core API; sign in with `aria.vance@gale.mars` / any password).

## Quality Gates Before Opening a PR

### Frontend
```bash
cd frontend
npm run typecheck
npm run lint
npm run test
npm run build
```

### Backend & API Contract

(`StressBenchmarkHarnessIT` is excluded from default/CI verification runs to avoid noisy shared-runner benchmarks.)

**Bash (macOS/Linux):**
```bash
mvn -f backend/pom.xml test -B
# With Docker running (integration + chaos + property tests):
mvn -f backend/pom.xml verify -Pit -B "-Dit.test=!StressBenchmarkHarnessIT" "-Dfailsafe.failIfNoSpecifiedTests=false"
# Optional local stress benchmark (generates uncommitted results/java-bench-measured.json):
./backend/bom-load-harness/run-stress-bench.sh --mode java-pg16
# OpenAPI lint:
npx --yes @stoplight/spectral-cli lint docs/api/openapi.yaml --ruleset .spectral.yaml
```

**PowerShell (Windows):**
```powershell
mvn -f backend/pom.xml test -B
# With Docker running (integration + chaos + property tests):
mvn -f backend/pom.xml verify -Pit -B "-Dit.test=!StressBenchmarkHarnessIT" "-Dfailsafe.failIfNoSpecifiedTests=false"
# Optional local stress benchmark (generates uncommitted results/java-bench-measured.json):
.\backend\bom-load-harness\run-stress-bench.ps1 -Mode java-pg16
# OpenAPI lint:
npx.cmd --yes @stoplight/spectral-cli lint docs/api/openapi.yaml --ruleset .spectral.yaml
```

If you change `docs/api/openapi.yaml`, regenerate the frontend TypeScript types:
```bash
cd frontend && npm run gen:api
```

## Conventions

- **Money math:** Always use integer minor units (`int64` / `BigDecimal` on backend, `bigint` on frontend). Never use floating-point types for balances, fees, or transfers.
- **Commits:** Use concise Conventional Commits (`feat:`, `fix:`, `docs:`, `test:`, `chore:`).
- **PRs:** Keep changes focused, update docs/ADRs when behavior or contracts change, and describe how you verified your work.
- **Versioning:** Components are versioned independently (`backend/` `0.1.0-SNAPSHOT`, `frontend/` `1.0.0`, OpenAPI `2.2.0`).
- **Security & Conduct:** Never commit real secrets, `.env` files, or private keys. Seeded demo credentials are strictly for local `demo`/`dev` profiles. See [SECURITY.md](SECURITY.md) and [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md).
