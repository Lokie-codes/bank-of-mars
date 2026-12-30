# Contributing

Thanks for contributing to **Bank of Mars**. This guide covers local setup, engineering invariants, and the checks CI enforces on every PR.

## Local Setup

Prerequisites: **Java 21**, **Maven 3.9+**, **Node.js 22+**, and **Docker** (for Compose / Testcontainers).

```bash
# 1. Backend stack (demo profile, loopback-bound on port 18080)
SPRING_PROFILES_ACTIVE=demo MARS_APP_HOST_PORT=18080 \
  docker compose -f backend/infra/docker-compose.yml up -d --build

# 2. Frontend portal (http://127.0.0.1:5173, proxies /api -> :18080)
cd frontend && cp .env.example .env.local && npm ci && npm run dev
```

<details>
<summary>Windows (PowerShell)</summary>

```powershell
$env:SPRING_PROFILES_ACTIVE = "demo"; $env:MARS_APP_HOST_PORT = "18080"
docker compose -f backend/infra/docker-compose.yml up -d --build

cd frontend; Copy-Item .env.example .env.local; npm ci; npm run dev
```

</details>

To work on the UI without Docker, set `VITE_DEMO_MODE=true` in `frontend/.env.local`.

## Workflow & Quality Gates

1. Branch from `master` with a descriptive prefix (`feat/`, `fix/`, `docs/`, `chore/`).
2. Keep PRs focused — one concern per PR, with tests covering behavior changes.
3. Run the relevant checks before pushing:

```bash
# Frontend (also covers e2e/ and Vite/Playwright configs)
cd frontend
npm run typecheck && npm run lint && npm run test && npm run build

# Backend unit, jqwik property & ArchUnit tests (no Docker required)
mvn -f backend/pom.xml test -B

# Backend integration & chaos tests (requires Docker)
mvn -f backend/pom.xml verify -Pit -B "-Dit.test=**/*IT,!**/*StressBenchmarkHarnessIT" "-Dfailsafe.failIfNoSpecifiedTests=false"

# OpenAPI contract lint
npx --yes @stoplight/spectral-cli@6.17.1 lint docs/api/openapi.yaml --ruleset .spectral.yaml --fail-severity=error
```

If you change `docs/api/openapi.yaml`, regenerate the frontend client types (`cd frontend && npm run gen:api`) — CI fails on contract drift.

## Engineering Rules

- **Exact money math:** Use `int64` minor units (`long` / `BigDecimal` on backend, `bigint` on frontend). Never use `float`/`double` for balances, fees, or transfers (`ArchitectureRulesTest` enforces this).
- **Schema changes:** Add a new numbered Flyway migration under `backend/**/db/migration/` rather than editing applied migrations on shared branches, and keep reference snapshots under `docs/db/` aligned.
- **API & architecture changes:** Update `docs/api/openapi.yaml` and add or amend an ADR in [docs/adr/](docs/adr/README.md) when changing boundaries, protocols, or invariants.
- **Commits:** Use [Conventional Commits](https://www.conventionalcommits.org/) (`feat:`, `fix:`, `docs:`, `test:`, `chore:`).
- **Secrets:** Never commit `.env` files, private keys, or real credentials. Seeded logins belong strictly to local `demo`/`dev` profiles.

## Security, Conduct & Licensing

- **Security:** Report vulnerabilities privately — see [SECURITY.md](SECURITY.md).
- **Conduct:** Participation is governed by [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md).
- **Licensing:** By submitting a pull request, you agree that your contribution will be licensed under the repository's [MIT License](LICENSE).
