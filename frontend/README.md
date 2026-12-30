# Web Portal (`frontend/`)

React 19 + TypeScript + Vite customer portal (`1.0.0`) built against `bom-mars-core` OpenAPI `2.2.0` in the **Obsidian Vault (Dark)** and **Regolith Parchment (Light)** visual system.

**Live Demo:** [https://bank-of-mars.vercel.app](https://bank-of-mars.vercel.app) (`VITE_DEMO_MODE=true`; sign in with `aria.vance@gale.mars` / any password).  
**Design (Figma):** [https://www.figma.com/design/Oqa2jSaXvl4YkMEa6iwnJG](https://www.figma.com/design/Oqa2jSaXvl4YkMEa6iwnJG) · **Source (Google Stitch):** [https://stitch.google.com/projects/5500838534077821192](https://stitch.google.com/projects/5500838534077821192)

## Quickstart

```bash
cp .env.example .env.local   # PowerShell: Copy-Item .env.example .env.local
npm ci
npm run dev                  # http://127.0.0.1:5173 (proxies /api -> http://127.0.0.1:18080)
```

Set `VITE_DEMO_MODE=true` in `.env.local` to run standalone without Docker. The Vite proxy strips the local `Origin` header automatically so Spring Security accepts dev/preview requests when `BOM_CORS_ALLOWED_ORIGINS` is empty.

## Architecture & Invariants

- **`src/api/`** — typed `fetch` client, OpenAPI-generated `schema.d.ts`, `demoFlag.ts` + dynamically imported `demoMode.ts` (excluded from non-demo production chunks).
- **`src/lib/`** — exact `bigint` currency math (`money.ts`, banker's rounding, `Number.isSafeInteger` guards), `currencies.ts` (`UNI`/`USD`/`GBP`), Mars24 time utilities, formula-safe CSV export.
- **`src/features/`** — feature slices (`auth`, `overview`, `accounts`, `transfers`, `notifications`, `telemetry`, `public`, plus Phase 2 preview adapters `bonds` and `cards` deferred per [ADR-012](../docs/adr/ADR-012-offline-outpost-phase2.md)).
- **Auth transport:** Access token lives strictly in memory; `client.ts` uses a single-flight refresh mutex to prevent `TOKEN_REUSE_DETECTED` family revocation and passes `credentials: 'same-origin'` so `BOM_REFRESH_COOKIE_ENABLED=true` (`HttpOnly; Secure; SameSite=Strict` `bom_refresh` cookie) works seamlessly in same-origin production (falling back to `sessionStorage` in dev/cross-origin mode).
- **Security headers:** `vercel.json` sets CSP (`script-src 'self'` with pre-paint theme init extracted to `public/theme-init.js`), `X-Frame-Options: DENY`, `nosniff`, `no-referrer`, `Permissions-Policy`, and HSTS.

## Environment Variables

| Variable | Default | Purpose |
| --- | --- | --- |
| `VITE_API_TARGET` | `http://127.0.0.1:18080` | Dev/preview proxy target for `/api/**` (matches Compose & Playwright) |
| `VITE_API_BASE_URL` | *(empty — same-origin)* | Explicit API origin for cross-origin production builds |
| `VITE_DEMO_MODE` | `false` | Lazy-loads in-browser simulated Mars Core API for static demos |
| `VITE_ENABLE_PHASE2_MOCKS` | `false` | Displays simulated Helium-3 Vault card on Overview |

## Scripts

| Command | Purpose |
| --- | --- |
| `npm run dev` / `preview` | Dev server (`:5173`) / production preview (`:4173`) |
| `npm run gen:api` | Regenerate `src/api/schema.d.ts` from `../docs/api/openapi.yaml` |
| `npm run typecheck` | Strict `tsc` across `src/`, `e2e/`, `vite.config.ts`, `playwright.config.ts` |
| `npm run lint` | ESLint across `src/`, `e2e/`, and config files |
| `npm run test` | Vitest unit & MSW integration suite |
| `npm run build` | Type-check and build production bundle to `dist/` |
| `npm run e2e` | Playwright E2E suite in Chrome against live `VITE_API_TARGET` |

## Production Deployment

Serve `dist/` same-origin with `/api/v1/**` (recommended, pairs with `BOM_REFRESH_COOKIE_ENABLED=true`), or configure `BOM_CORS_ALLOWED_ORIGINS` on `bom-mars-core` alongside `VITE_API_BASE_URL` at build time.
