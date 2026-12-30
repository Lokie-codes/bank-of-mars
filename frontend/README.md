# Bank of Mars — Web Portal (`frontend/`)

**Live Demo:** [https://bank-of-mars.vercel.app](https://bank-of-mars.vercel.app) (`VITE_DEMO_MODE=true` — in-browser simulated Mars Core API; sign in with `aria.vance@gale.mars` / any password).

**Design (Figma):** [https://www.figma.com/design/Oqa2jSaXvl4YkMEa6iwnJG](https://www.figma.com/design/Oqa2jSaXvl4YkMEa6iwnJG) · **Source (Google Stitch):** [https://stitch.google.com/projects/5500838534077821192](https://stitch.google.com/projects/5500838534077821192)

React 19 + TypeScript + Vite banking portal implementing the **Obsidian Vault (Dark)** and **Regolith Parchment (Light)** design system against `bom-mars-core` OpenAPI `2.2.0`.

## Quickstart

1. Copy environment defaults (`.env.example` already defaults to `VITE_API_TARGET=http://127.0.0.1:18080`, matching `docker-compose.yml` and Playwright; override only if you change `MARS_APP_HOST_PORT`):

   **PowerShell (Windows):**
   ```powershell
   Copy-Item .env.example .env.local
   ```

   **Bash (macOS/Linux):**
   ```bash
   cp .env.example .env.local
   ```

2. Install and start the dev server:
   ```bash
   npm install
   npm run dev
   ```
   Open **`http://127.0.0.1:5173/`**. Requests to `/api/**` proxy to `VITE_API_TARGET` (the proxy strips the local `Origin` header automatically so Spring Security accepts local dev/preview requests when `BOM_CORS_ALLOWED_ORIGINS` is empty).

   To run the portal standalone without Docker or a live backend, set `VITE_DEMO_MODE=true` in `.env.local` (sign in with `aria.vance@gale.mars` / any password).

## Environment Variables

| Variable | Default | Purpose |
| --- | --- | --- |
| `VITE_API_TARGET` | `http://127.0.0.1:18080` | Vite dev/preview proxy target for `/api/**` |
| `VITE_API_BASE_URL` | *(empty — same-origin)* | Optional explicit API origin for cross-origin production builds |
| `VITE_ENABLE_PHASE2_MOCKS` | `false` | When `true`, displays the simulated Helium-3 Vault card on Overview |
| `VITE_DEMO_MODE` | `false` | When `true`, intercepts API calls with the in-browser simulated Mars Core API (`src/api/demoMode.ts`) for standalone static demos |

## Scripts

| Command | Purpose |
| --- | --- |
| `npm run dev` | Start Vite dev server (`:5173`) with `/api` proxy |
| `npm run preview` | Serve production `dist/` (`:4173`) with `/api` proxy |
| `npm run gen:api` | Regenerate `src/api/schema.d.ts` from `../docs/api/openapi.yaml` |
| `npm run typecheck` | Run strict TypeScript check |
| `npm run lint` | Run ESLint across portal source/checks |
| `npm run test` | Run Vitest unit & MSW integration tests |
| `npm run build` | Type-check and build production bundle to `dist/` |
| `npm run e2e` | Run Playwright E2E suite in Chrome against live `VITE_API_TARGET` |

## Module Backing Status

- **Live `bom-mars-core` API:** Auth (`/login`, `/register`, single-flight rotating refresh mutex), Overview (net worth, accounts, recent settlements, Light-Delay Queue), Accounts & Funding (open account, funding instruments, cursor-paginated ledger, formula-safe CSV export), Transfers & FX (`M2M` instant, `M2E` / `E2M` async, live quotes, cut-off/moratorium alerts, intent-scoped `Idempotency-Key`, Journey Drawer, pre-dispatch cancel), Notifications, Public `/status`, and `/track/:shareToken`.
- **Phase 2 Mock Adapters (`Simulated Preview`):** Colony Bonds (`/bonds`) and Cards & Credit Controls (`/cards`, deferred per [ADR-012](../docs/adr/ADR-012-offline-outpost-phase2.md)) run behind local typed adapters (`bondsService.ts`, `cardsService.ts`) and never touch live balances.

## Production Deployment & CORS

Serve `dist/` behind the same origin as `/api/v1/**`, or set `BOM_CORS_ALLOWED_ORIGINS` on `bom-mars-core` alongside `VITE_API_BASE_URL` at build time. In same-origin production deployments, set `BOM_REFRESH_COOKIE_ENABLED=true` on `bom-mars-core` (`application-prod.yml` enables it by default) so refresh tokens use an `HttpOnly; Secure; SameSite=Strict` `bom_refresh` cookie instead of `sessionStorage`.
