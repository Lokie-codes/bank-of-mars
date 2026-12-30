# ADR-001: Currency = Universal Credit (`UNI`), Non-ISO 4217 Private Ticker

> **Updated (2026-12-30):** Renamed from `MRS` (Ares) to **`UNI` (Universal Credit)** so the primary ledger currency is planet-neutral and reusable across destinations. File path retained to preserve existing links.

- **Status:** Accepted
- **Date:** 2026-12-24
- **Supersedes:** Baseline ADR-001 (`ARS` / `₳`)

## Context
The baseline design chose code `ARS` and symbol `₳` (`U+20B3`), claiming "no collisions." That was factually wrong on two counts:
1. **`ARS` is the active official ISO 4217 code (`032`) for the Argentine Peso.** Every FX feed, SWIFT message, ISO 20022 parser, and `java.util.Currency.getInstance("ARS")` would treat Martian money as Argentine Pesos.
2. **`₳` (`U+20B3`) is the Unicode Austral sign** (Argentina's 1985–1991 currency, `ARA`) and is widely used informally for Cardano (`ADA`). Screen readers announce it as *"austral sign"*, and display font coverage (`Space Grotesk`, PDF exports) is inconsistent.

Furthermore, ISO 4217 reserves **only** `XTS` (testing) and `XXX` (no currency) for free self-assignment — other `X`-prefixed codes cannot be assumed freely available without checking collisions (e.g., `XMR` = Monero, `XAR` = FIX auction code, `XMS` = JVM `-Xms`/XML, `MCR` = Solvency II MCR).

## Decision
1. Keep the currency name **Universal Credit** (subunit: **cent**, 1 UNI = 100 cents), keeping **sol** strictly for the Martian solar day.
2. Use **`UNI`** as an explicitly **non-ISO 4217 private/experimental ticker** in schemas, APIs, receipts, and docs.
   - *Checked caveats:* `UNI` is **not** an active ISO 4217 national currency code (unlike `ARS`), and unlike `MRS` it avoids coupling to Mars if additional destinations are added. (Filename kept as `ADR-001-currency-mrs.md` for link stability.) Because `UNI` is explicitly modeled as a non-ISO 4217 private ticker, external banking adapters still map settlement notionals to `USD` at the Earth correspondent boundary.
3. Use ASCII-safe prefix **`UNI 150.00`** as the canonical textual representation (matching CHF/SEK/ZAR institutional convention).
4. Store and transmit all amounts as `BIGINT` integer minor units (`amountMinor = 15000` → `UNI 150.00`); FX rates as `NUMERIC(18,8)` / 8-decimal string pattern.
5. Maintain a **1 UNI = 1.00 USD** fully reserved currency-board peg at launch (with explicit `GBP → USD → UNI` conversion for UK senders — never `1:1 GBP`).

## Alternatives Considered
- **Keep `ARS` / `₳`:** Rejected — unacceptable live ISO 4217 and crypto collision.
- **Use `SOL` / `MCR`:** Rejected — `SOL` collides with both the Martian day and Solana; `MCR` collides with Solvency II.
- **Use `XTS`:** Rejected — semantically means "test currency," confusing in domain modeling.
- **Use `Mars Dollar (MRD)`:** Rejected — visually confusable with USD and weak brand identity.

## Consequences
- Zero `Intl.NumberFormat`/ISO 4217 mispricing risk or screen-reader confusion (`"austral sign"`).
- External banking partners cannot pass `UNI` directly to standard ISO 4217 validators; integration adapters must map `UNI` to `USD` at the Earth correspondent settlement boundary (`USD` notional).
- Internal Mars account numbers (`UNI-GALE-0001-000001`) are explicitly documented as **internal clearing identifiers**, NOT ISO 13616 IBANs.
