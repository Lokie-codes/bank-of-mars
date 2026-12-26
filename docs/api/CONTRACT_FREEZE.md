# Bank of Mars API Contract Freeze — v1 Backend (`2.0.0-design`)

- **Status:** **FROZEN** for v1 backend implementation (Wave 1+)
- **Freeze Date:** `2026-12-25`
- **Canonical Specification:** [`docs/api/openapi.yaml`](openapi.yaml) (`openapi: 3.0.3`, `info.version: 2.0.0-design`)
- **Lint Ruleset:** [`.spectral.yaml`](../../.spectral.yaml)
- **Spectral Status:** **PASS** — `0` errors, `0` warnings, `0` infos, `0` hints (exit code `0`)
- **Spec Edits Required:** None (`docs/api/openapi.yaml` passed unmodified)

> **Operation Count Note:** The W0-02 brief referred to "27 operations", but the frozen [`docs/api/openapi.yaml`](openapi.yaml) (`2.0.0-design`) — and the matching `BankOfMarsApiClient` interface in [`web/src/types/banking.ts`](../../web/src/types/banking.ts) — actually define **31 operations across 28 paths** (`8` unauthenticated, `23` `bearerAuth`-protected, `6` requiring `Idempotency-Key`). All 31 operations are frozen and tabulated below.

---

## 1. Frozen Cross-Cutting Contract Invariants

All v1 backend implementations MUST uphold these invariants without modifying `docs/api/openapi.yaml`:

- **Currency:** `MRS` (Ares) is an explicit **non-ISO 4217** private ticker (`USD` and `GBP` are ISO 4217).
- **Money:** Flat integer minor units (`*Minor`, `type: integer`, `format: int64`). Floating-point numbers are forbidden (`bom-currency-no-float-amounts`). FX rates are fixed-scale decimal strings (`^[0-9]+\.[0-9]{8}$`).
- **Timekeeping:** UTC RFC 3339 instants alongside explicit `valueDate` (Earth UTC `date`) and `msdValueDate` (integer Mars Sol Date, `int64`). Continuous timestamps on `StructuredEta`, `JourneyEvent`, and `DualPlanetTime` use `double` MSD.
- **Interplanetary Asynchrony:** Mars↔Earth transfers return `202 Accepted` with structured parcel-style ETAs; internal Mars→Mars transfers settle synchronously with `201 Created`.
- **Idempotency:** All 6 money-moving/retry POST operations require the `Idempotency-Key` UUID header (user-scoped, TTL ≥ 30 days to survive 14-sol solar conjunctions). Enforced by `bom-money-post-requires-idempotency-key`.
- **Errors:** Uniform `ErrorResponse` envelope (`error.code`, `error.message`, `error.traceId`, optional `error.details[]`), with `Retry-After` on `409`/`423`/`429`/`503` and `X-RateLimit-Remaining` on `429`.
- **Pagination:** Opaque cursor pagination via `cursor` / `limit` (`1..100`, default `50`) returning `{ items, nextCursor, hasMore }`.
- **Privileged Ops:** Mandatory `reason` (`10..500` chars) and four-eyes maker-checker (`checker != maker`) where specified.
- **Phase 2 Deferrals:** Cards, offline ATM/EMV terminals, batch payroll files, webhooks, KYC vendor callbacks, and PDF exports remain out of scope per [`ADR-012`](../adr/ADR-012-offline-outpost-phase2.md).

---

## 2. Frozen Operations Catalog (31 Operations / 28 Paths)

| # | `operationId` | Method | Path | Tag | Auth / Security | `Idempotency-Key` | Success HTTP |
| ---: | --- | --- | --- | --- | --- | --- | --- |
| 1 | `getPublicStatus` | `GET` | `/status` | Public | None (`security: []`) | No | `200` |
| 2 | `getCurrentTime` | `GET` | `/time/now` | Link & Time | None (`security: []`) | No | `200` |
| 3 | `getEarthLinkStatus` | `GET` | `/earth-link/status` | Link & Time | None (`security: []`) | No | `200` |
| 4 | `getNextConjunction` | `GET` | `/earth-link/conjunction` | Link & Time | None (`security: []`) | No | `200` |
| 5 | `trackSharedTransfer` | `GET` | `/track/{shareToken}` | Public | None (`security: []`; capability `shareToken`, no PII) | No | `200` |
| 6 | `registerUser` | `POST` | `/auth/register` | Auth | None (`security: []`; anti-enumeration) | No | `202` |
| 7 | `loginUser` | `POST` | `/auth/login` | Auth | None (`security: []`) | No | `200` |
| 8 | `refreshToken` | `POST` | `/auth/refresh` | Auth | None (`security: []`; rotating `refreshToken` in body) | No | `200` |
| 9 | `logoutUser` | `POST` | `/auth/logout` | Auth | `bearerAuth` (JWT) | No | `204` |
| 10 | `listAccounts` | `GET` | `/accounts` | Accounts | `bearerAuth` (owner) | No | `200` |
| 11 | `openAccount` | `POST` | `/accounts` | Accounts | `bearerAuth` (`ACTIVE` KYC required) | No | `201` |
| 12 | `getAccount` | `GET` | `/accounts/{id}` | Accounts | `bearerAuth` (owner or `AUDITOR`/`ADMIN`) | No | `200` |
| 13 | `getAccountLedger` | `GET` | `/accounts/{id}/ledger` | Accounts | `bearerAuth` (owner or `AUDITOR`/`ADMIN`) | No | `200` |
| 14 | `listFundingInstruments` | `GET` | `/funding-instruments` | Accounts | `bearerAuth` (owner) | No | `200` |
| 15 | `createFundingInstrument` | `POST` | `/funding-instruments` | Accounts | `bearerAuth` (owner) | No | `201` |
| 16 | `createTransferQuote` | `POST` | `/transfers/quote` | Transfers | `bearerAuth` | No | `201` |
| 17 | `createInternalTransfer` | `POST` | `/transfers` | Transfers | `bearerAuth` | **Yes** | `201` |
| 18 | `listTransfers` | `GET` | `/transfers` | Transfers | `bearerAuth` (visible to caller) | No | `200` |
| 19 | `createMarsToEarthTransfer` | `POST` | `/transfers/earth` | Transfers | `bearerAuth` | **Yes** | `202` |
| 20 | `createEarthToMarsTransfer` | `POST` | `/transfers/earth-to-mars` | Transfers | `bearerAuth` | **Yes** | `202` |
| 21 | `getTransfer` | `GET` | `/transfers/{id}` | Transfers | `bearerAuth` (sender, recipient, or `OPS`/`ADMIN`/`AUDITOR`) | No | `200` |
| 22 | `getTransferJourney` | `GET` | `/transfers/{id}/journey` | Transfers | `bearerAuth` | No | `200` |
| 23 | `cancelTransferBeforeDispatch` | `POST` | `/transfers/{id}/cancel` | Transfers | `bearerAuth` | **Yes** | `200` |
| 24 | `reverseTransfer` | `POST` | `/transfers/{id}/reverse` | Transfers | `bearerAuth` (`OPS`/`ADMIN`; maker-checker for settled cross-planet) | **Yes** | `201` / `202` |
| 25 | `listNotifications` | `GET` | `/notifications` | Notifications | `bearerAuth` | No | `200` |
| 26 | `markNotificationRead` | `POST` | `/notifications/{id}/read` | Notifications | `bearerAuth` | No | `204` |
| 27 | `listEarthQueue` | `GET` | `/admin/earth-queue` | Admin | `bearerAuth` (`OPS`/`ADMIN`/`AUDITOR`) | No | `200` |
| 28 | `requestDlqRetry` | `POST` | `/admin/earth-queue/{id}/retry` | Admin | `bearerAuth` (`OPS`/`ADMIN`; maker-checker) | **Yes** | `202` |
| 29 | `decideApproval` | `POST` | `/admin/approvals/{id}/decide` | Admin | `bearerAuth` (checker; `checker != maker`) | No | `200` |
| 30 | `getLatestReconciliation` | `GET` | `/admin/reconciliation` | Admin | `bearerAuth` (`OPS`/`ADMIN`/`AUDITOR`) | No | `200` |
| 31 | `proposeConjunctionEdit` | `POST` | `/admin/earth-link/conjunction` | Admin | `bearerAuth` (`OPS`/`ADMIN`; maker-checker) | No | `202` |

**Counts by Tag:** Public (`2`) · Link & Time (`3`) · Auth (`4`) · Accounts (`6`) · Transfers (`9`) · Notifications (`2`) · Admin (`5`) = **31 total**.

---

## 3. Decision Record — Deferred `@proposed` Extensions (`v2.1`)

The frontend types file [`web/src/types/banking.ts`](../../web/src/types/banking.ts) (`L438-L532`) records proposed UI/UX contract extensions citing `docs/design/OPENAPI_UI_FEEDBACK.md` (note: that markdown file is not present in `docs/`, so `web/src/types/banking.ts` is the authoritative record for these items).

**Blanket Freeze Decision:** All `@proposed` extensions are **DEFERRED** from v1 (`2.0.0-design`) to **`v2.1` as backward-compatible additive changes**. v1 backend subagents MUST NOT implement or rely on them, preventing contract drift during Wave 1+ execution. Frontend code may reference the `Proposed*` TypeScript types with graceful fallback rendering until `v2.1` ships.

| # | Proposed Symbol(s) (`web/src/types/banking.ts`) | Target Endpoint / Schema | Origin Priority | Decision | Backward-Compatibility & v2.1 Implementation Notes |
| ---: | --- | --- | --- | --- | --- |
| 1 | `PayeeMatchStatus`, `ProposedRecipientVerifyRequest`, `ProposedRecipientVerifyResponse` | New `POST /recipients/verify` | P0 | **Defer to `v2.1`** | Purely additive new endpoint (Confirmation of Payee). Must ship with strict rate limiting, auth scoping, and anti-enumeration controls (similar to `/auth/register`) so account numbers/names cannot be scraped. |
| 2 | `CancelReasonCode`, `ProposedCancelTransferRequest` | `POST /transfers/{id}/cancel` (`ReasonRequest`) | P1 | **Defer to `v2.1`** | Make `reasonCode` optional/additive in `v2.1`. **Compatibility guardrail:** keep `reason` accepted (and preserve `10–500` char audit text for OPS/maker-checker paths); relaxing `reason` to conditional-on-`OTHER` globally would break `v2.0.0-design` audit expectations unless scoped carefully. |
| 3 | `ProposedFxBreakdownLeg`, `ProposedTransferQuote` (`nextCutoffUtc?`, `nextCutoffMtc?`, `distanceKm?`, `moratoriumEndsAt?`, `fxBreakdown?`) | `TransferQuote` (`POST /transfers/quote`) | P1 | **Defer to `v2.1`** | All 5 fields are optional/additive. `inMinor`/`outMinor` use integer minor units and `rate` is a fixed-scale decimal string, compatible with existing contract conventions. v1 already returns `fxRate`, `feeMinor`, `settlementMinor`, `afterCutoff`, `conjunctionActive`, `lightTimeSeconds`, `estimatedDepartAt`, and `estimatedArriveAt`. |
| 4 | `ProposedTransfer` (`shareToken?`, `recipientDisplayLabel?`) | `Transfer` | P0 / P2 | **Defer to `v2.1`** | Both fields are optional/additive. **Security guardrail:** `shareToken` MUST be returned only to the transfer owner (never leaked in unauthenticated `/track/{shareToken}` or broad listing views unless explicitly authorized); `recipientDisplayLabel` must remain masked/non-PII (e.g., `"Maya P. · Gale Crater"`). |
| 5 | `ProposedTransferJourney` (`shareToken?`, `queueTotal?`, `priorityTier?`, `dispatchedAtUtc?`, `lightTimeRemainingSeconds?`, `etaUpdatedAtUtc?`) | `TransferJourney` (`GET /transfers/{id}/journey`, `GET /track/{shareToken}`) | P0 / P1 / P2 | **Defer to `v2.1`** | All 6 fields are optional/additive. **Security guardrail:** because `TransferJourney` is shared between authenticated `getTransferJourney` and public `trackSharedTransfer`, `v2.1` MUST either split the response schema or guarantee `shareToken` is always omitted/null on `/track/{shareToken}`. |
| 6 | `ProposedPublicStatus` (`nextConjunctionStartAt?`, `moratoriumEndsAt?`, `lastCleanReconciliationAtUtc?`, `sepAngleDeg?`) | `PublicStatus` (`GET /status`) | P1 | **Defer to `v2.1`** | All 4 fields are optional/additive. v1 clients can already obtain active moratorium end times and conjunction windows from `GET /earth-link/status` and `GET /earth-link/conjunction`. |

---

## 4. Spectral Lint Verification Summary

- **Ruleset File:** [`.spectral.yaml`](../../.spectral.yaml)
  - Extends `["spectral:oas", "recommended"]`.
  - Design-stage metadata noise relaxed to `off`/`warn`: `info-contact` (`off`), `info-license` (`off`), `tag-description` (`off`), `operation-description` (`off`), `info-description` (`warn`), `oas3-api-servers` (`warn`), `oas3-server-not-example.com` (`warn`), `oas3-unused-component` (`warn`).
  - Core structural & security rules enforced as `error`: `oas3-schema`, `oas3-valid-media-example`, `oas3-valid-schema-example`, `oas3-server-trailing-slash`, `operation-operationId`, `operation-operationId-unique`, `operation-operationId-valid-in-url`, `operation-tags`, `operation-tag-defined`, `operation-parameters`, `operation-success-response`, `path-params`, `path-declarations-must-exist`, `path-keys-no-trailing-slash`, `path-not-include-query`, `duplicated-entry-in-enum`, `typed-enum`, `no-$ref-siblings`, `no-eval-in-markdown`, `no-script-tags-in-markdown`.
  - Custom Bank of Mars rules enforced as `error`:
    - `bom-currency-no-float-amounts` — all 21 `*Minor` schema properties use `type: integer` (never `number`/float).
    - `bom-money-post-requires-idempotency-key` — all 6 money-moving/retry POST operations declare a required `Idempotency-Key` header parameter.
- **Command Run (Windows PowerShell — `npx.cmd` used because execution policy blocks `npx.ps1`):**
  ```powershell
  npx.cmd --yes @stoplight/spectral-cli lint docs/api/openapi.yaml --ruleset .spectral.yaml --format json
  ```
- **Result:**
  - **Exit code:** `0`
  - **Errors:** `0`
  - **Warnings:** `0`
  - **Infos:** `0`
  - **Hints:** `0`
  - **Output:** `[]No results with a severity of 'error' found!`
- **Negative Ruleset Self-Test:** Verified against a scratch invalid spec (outside the repository) containing a `type: number` `amountMinor` field and a `/transfers` POST without `Idempotency-Key`. Spectral exited `1` and flagged both `bom-currency-no-float-amounts` and `bom-money-post-requires-idempotency-key` (plus `operation-tag-defined`) as `error`.

---

## 5. Change Control

- During Wave 1+ implementation, `docs/api/openapi.yaml` is read-only unless a blocking contract defect is uncovered and approved via contract amendment + re-run of Spectral (`exit code 0`).
- Post-v1 enhancements should land as additive `2.1.0` updates starting from the decision table in §3, preserving full backward compatibility with `2.0.0-design` clients.
