# Contributing to Bank of Mars

Thanks for taking a look at **Bank of Mars**! Whether you are exploring the codebase or opening a PR, this guide covers the workflow and quality gates.

## Development Setup

### Backend (`backend/`)
- Requires **Java 21**, **Maven 3.9+**, and **Docker** (for Testcontainers / Compose).
- Start the local stack (`demo` profile with seeded accounts):
  ```powershell
  $env:SPRING_PROFILES_ACTIVE = "demo"
  $env:MARS_APP_HOST_PORT = "18080"
  docker compose -f backend/infra/docker-compose.yml up -d --build
  ```

### Frontend (`frontend/`)
- Requires **Node.js 22+**.
- Copy `.env.example` to `.env.local` (set `VITE_API_TARGET=http://127.0.0.1:18080` to match the compose command above) and run:
  ```powershell
  cd frontend
  npm ci
  npm run dev
  ```
- For a standalone static demo without Docker, set `VITE_DEMO_MODE=true`.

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
```bash
mvn -f backend/pom.xml test -B
# With Docker running (integration + chaos + property tests):
mvn -f backend/pom.xml verify -Pit -B "-Dit.test=!StressBenchmarkHarnessIT" "-Dfailsafe.failIfNoSpecifiedTests=false"
# OpenAPI lint:
npx --yes @stoplight/spectral-cli lint docs/api/openapi.yaml --ruleset .spectral.yaml
```

If you change `docs/api/openapi.yaml`, regenerate the frontend TypeScript types:
```bash
cd frontend && npm run gen:api
```

## Conventions

- **Money math:** Always use integer minor units (`int64` / `BigDecimal` on backend, `bigint` on frontend). Never use floating-point types for balances, fees, or transfers.
- **Commits:** Use concise Conventional Commits (`feat:`, `fix:`, `docs:`, `test:`, `chore:`).
- **PRs:** Keep changes focused, update docs/ADRs when behavior or contracts change, and describe how you verified your work.
- **Security:** Never commit real secrets, `.env` files, or private keys. Seeded demo credentials are strictly for local `demo`/`dev` profiles.
