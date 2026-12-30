# Bank of Mars — Operations, Economics, Legal, Data & Planetary Constraints

Companion operational specification to [PRODUCT_DESIGN.md](PRODUCT_DESIGN.md) covering SRE, Treasury/CFO, PM/Business Model, CX/Dispute Ops, Data/Analytics, Legal/Compliance, and Science/Physics constraints.

---

## 1. Conjunction Queue Capacity Math (14 Sols = `1,242,853 s`)

*Note: 14 sols exceeds 14 Earth days (`1,209,600 s`) by **+9.24 hours** — always size against **14 sols + 2-sol margin** (`1,420,404 s`).*

Assumed row footprint per cross-planet transfer (across `transfers`, `earth_settlements`, 3 `ledger_entries`, `outbox_events`, `audit_log`, `sanctions_checks`): **`~2 KB` raw**, **`~3×` multiplier (`~6 KB`)** including B-tree indexes & WAL headroom.

| Scenario | Sustained Cross-Planet TPS | 14-Sol Queued Tx | Raw Storage | With Indexes + WAL (3×) | Drain Rate | Time to Drain *(incl. ongoing arrival)* |
|---|---:|---:|---:|---:|---:|---:|
| Colony v1 (1,000 pax, 1 tx/sol ea) | `0.011` | `14,000` | `0.03 GB` | `0.08 GB` | `50 /s` | `0.08 h` (5 min) |
| Growth (50,000 pax, ~1 tx/sol ea) | `0.563` | `700,000` | `1.34 GB` | `4.01 GB` | `100 /s` | `1.96 h` |
| Design target (`k6` bench tier) | `10.0` | `12,428,530` | `23.71 GB` | `71.12 GB` | `200 /s` | `18.17 h` |
| Kafka extraction gate | `1,000.0` | `1,242,853,000` | `2.37 TB` | `7.11 TB` | `2,000 /s` | `345.24 h` (14.4 d — **requires sharding/Kafka!**) |

**Connection & pool sizing:** Java 21 virtual threads MUST share a bounded HikariCP pool (`20–30` connections/app pod, PgBouncer transaction mode in growth tier) with `lock_timeout = 3s`, `statement_timeout = 5s`.

---

## 2. SLIs, SLOs & Error Budgets

*Replaces baseline `"every sol"` (unrealistic 100% SLO).*

| SLI | SLO Target | Measurement Window & Exclusions | Error Budget | Burn-Rate Alert |
|---|---|---|---|---|
| Internal M2M latency | `p95 < 200 ms`, `p99 < 500 ms` | Rolling 28 days, `POST /transfers` excl. client `4xx` | N/A (latency) | Fast burn > `300 ms` p95 for 10m |
| API availability (Mars core) | **`99.95%`** | Rolling 28 days (unaffected by solar conjunction) | `20.2 min / 28 d` | `14.4×` over 1h / `6×` over 6h |
| Interplanetary settlement accuracy | `99.5%` within `ETA ± 5 Earth min` | Rolling 28 days, **excluding** active moratorium & DLQ-external rejections | `0.5%` transfers | `p95 earth_leg > 2× modelled_owlt` for 5m |
| Clean bilateral reconciliation | **`99.9%` of non-moratorium sols** | Rolling 365 sols (`~0.36` dirty sols/yr ≈ max 1 incident / 2.8 yrs) | `1` dirty sol / ~2.8 yr | **Any `BREAK_DETECTED` = Sev-1 page** |
| DLQ age | `0` unresolved items `> 4 Earth hours` | Continuous outside moratorium | N/A | Any `DEAD_LETTER > 0` pages Ops |

**Redis outage policy:** Idempotency falls straight through to Postgres PK (zero correctness impact). Auth/money rate limiting **fails closed (`503`)** or uses tightened per-pod token bucket — never silently disables rate limits.

**Deployment & migration rules:** Expand-and-contract Flyway migrations only (`CREATE INDEX CONCURRENTLY`, nullable column add → backfill → constraint `NOT VALID` → `VALIDATE CONSTRAINT`). Zero breaking `outbox_events` payload edits within N−1 deploy window. `SIGTERM` stops claiming new settlement rows and drains up to 25s before releasing leases.

---

## 3. Mars-Local Disaster Recovery & Backups

Earth cloud storage (`S3`) is **unreachable for 14 sols** during solar conjunction — Mars MUST survive local failure autonomously:
- **Synchronous standby + async cross-habitat replica** (e.g., separate shielded vault in Gale/Hellas when colony grows; local second node in v1 simulation).
- **PITR / WAL archiving** (`pgBackRest`) to a **Mars-local object store** on independent power/radiation-shielded racks; target **RPO ≤ 1 min**, **RTO ≤ 30 min** (Mars local).
- **Monthly automated restore drill** verifying checksums & balanced `ledger_entries` after recovery.
- **Radiation / SEU mitigation:** ECC RAM mandatory on ledger/DB hosts, ZFS/checksummed storage + periodic scrub, PostgreSQL `data_checksums = on`, and shielded habitat racks.
- **Habitat energy / power budget:** Dust storms cut solar irradiance by >90–99%; ledger nodes sit on critical nuclear/RTG/battery microgrid bus alongside life support, with graceful shedding of non-critical analytics/reporting before money-path nodes.
- **Org BCP tabletop:** Simulated loss of sole on-call operator or primary signing HSM during conjunction; pre-authorized Mars-local backup key custodians (M-of-N quorum).

---

## 4. Executable Runbooks (Summary)

1. **Conjunction Moratorium (`T−30d` → `T+24h`):**
   - `T−30d`: Automated banner + reminder emails for recurring transfers; **freeze key rotation** inside `[start-7d, end+7d]`.
   - `T−0`: Verify `conjunction_calendar` flips link state to `MORATORIUM`; confirm local M2M latency/error rates steady; verify `queue_depth` grows within disk budget.
   - `T+0`: Run **`T0_PRE_DRAIN_RESCREEN`** sanctions check on all queued transfers; release drain at capped rate (`100–200 tx/s`) with weighted priority round-robin (no starvation of tier `50`). Watch HikariCP saturation, DLQ rate, and correspondent ack rate.
   - `T+hours`: Run `reconciliation_runs`; confirm `in_flight` returns to steady state and `unreconciled_suspense = 0`; publish signed certificate.
2. **Reconciliation Break (`BREAK_DETECTED`):** Page Sev-1 → block treasury sweeps automatically while `unreconciled_suspense != 0` → classify break (`TIMING`, `FEE_VARIANCE`, `DUPLICATE`, `FX_ROUNDING`, `MISSING_LEG`, `UNKNOWN`) → SLA: `TIMING` 2h, `FEE/FX` 24h, `MISSING_LEG/UNKNOWN` 4h escalation → write-offs require four-eyes `SUSPENSE_WRITE_OFF`.
3. **Poison-Pill / Stuck Lease:** Query `earth_settlements WHERE state='IN_TRANSIT' AND locked_until < now()` (lease reaper auto-reclaims) → isolate repeated `DEAD_LETTER` rows → never drop silently; resolve via four-eyes `DLQ_RETRY` or `MANUAL_REVERSAL`.

---

## 5. Treasury, Unit Economics & Business Model

### 5.1 How a Full-Reserve Bank Makes Money (No Net Interest Margin)
Because launching fully reserved eliminates lending NIM, sustainability relies on transparent, non-lending revenue lines:
1. **Reserve yield (primary):** Earth-held USD reserves (>100% buffer, e.g., **102–105%**) invested in short-duration T-bills/overnight repos in a segregated bankruptcy-remote trust/SPV. *Explicit disclosure:* Bank of Mars retains reserve yield to fund infrastructure and zero-fee local transfers (or rebates a published share to `SAVINGS` only after operating break-even).
2. **Interplanetary transfer fee & FX spread:** Flat transparent fee (`fee_minor`) per M2E/E2M transfer (quoted upfront in `POST /transfers/quote`) + published FX spread on `GBP↔USD` (correspondent cost pass-through tracked in `CORRESPONDENT_FEE_EXPENSE`). **FX rounding:** banker's rounding (half-even) to minor unit; sub-cent dust booked to `FX_GAIN_LOSS`. **Quote-lock TTL:** 5 minutes normal, explicit surcharge/re-quote policy during moratoriums (customers absorb or pre-lock via USD forward reserve — bank never silently takes unhedged FX drift across 14 sols!).
3. **Phase-2 B2B lines:** Employer payroll SaaS fee, merchant acquiring fee, and premium SLA APIs.

### 5.2 Conjunction Float & Bank-Run Controls
- **14-sol trapped float policy:** Yield earned on `EARTH_CLEARING` balances during mandatory astronomical moratoriums is **disclosed publicly**; BoM commits to **max drain duration SLAs** after `moratorium_end` (removing any incentive to slow drain for extra float).
- **Conjunction bank-run circuit breaker:** Because Earth-side arbitrage halts for 14 sols, mass pre-conjunction redemptions (`UNI → USD`) are managed via transparent liquidity tiers, staggered daily settlement queues if `queue_depth` threatens custodian settlement windows, and published reserve duration ladders (≥30% T+0 overnight cash, rest ≤90-day T-bills).
- **External audit vs attestation:** Daily hashes are labeled `DAILY_INTERNAL`; independent CPA/audit firm signs `EXTERNAL_AUDIT` verifying off-ledger liens and encumbrances quarterly.

### 5.3 Product Metrics (North Star & Funnels)
- **North Star:** *% of interplanetary transfers settled inside quoted ETA with zero support tickets.*
- **Supporting KPIs:** Funded active accounts (Mars + Earth), repeat family remittance rate (D30/D90), quote-to-confirm conversion, pre-dispatch cancel rate, take rate (bps), cost-to-serve per transfer (DSN relay + correspondent fee + support), WISMO ticket rate per 1,000 transfers.
- **Switching moat:** Why use BoM over a terrestrial USD card? Instant zero-fee Mars-local settlement independent of Earth outages, predictable conjunction-aware scheduling, and dual-clock family transparency — things terrestrial card rails cannot provide.

---

## 6. Data, Analytics & Reporting Architecture

- **Strict OLTP/OLAP isolation:** Analytical dashboards, cohort queries, `as-of Sol N` audits, and regulator dumps read from a **PostgreSQL read replica / CDC stream** (Debezium → DuckDB/ClickHouse/Parquet + dbt) — **never** the hot money-moving primary.
- **Bitemporal late-arriving facts (Phase-2 offline spends):** An offline spend signed on `Sol 410` syncing on `Sol 415` **never** silently mutates a closed `Sol 410` statement. It posts in `Sol 415` (`posted_at = Sol 415`) while preserving `effective_at = Sol 410` (adjustment line item), governed by explicit close watermarks.
- **Dual-calendar dimensional model:** `dim_earth_date` (UTC + bank holidays + DST rules), `dim_mars_sol` (`msd`, Martian year/`Ls`, dust-storm season, `is_moratorium`, `distance_km`, `modelled_owlt_ms`), and a **many-to-many `bridge_utc_to_msd`** (prevents fan-out/double-counting because 1 sol spans 2 UTC dates!).
- **Fast point-in-time queries:** `daily_account_balances` stores closing balances per `(account_id, calendar, date_key)`.
- **Reserve-proof certificate fields:** Always emit `asOfMarsMsd`, `asOfEarthUtc`, `inFlightM2eMinor`, `inFlightE2mMinor`, `unreconciledSuspenseMinor`, `lagSols`, `certificateHash` — never a misleading single-clock claim.
- **Statutory/export formats (Phase 2):** Dual-header CSV/PDF statements with checksums, ISO 20022 `camt.053`, GL trial balance, SAR/STR & CTR extracts with PII tokenized separately for BI.

---

## 7. Customer Support, Disputes & Legal Summary

- **Break-glass during 14-sol blackout:** Mars-local **dual-custody human quorum** (`maker_checker_approvals` `BREAK_GLASS_UNLOCK`) for lost devices, compromised accounts, or life-safety freezes when Earth desk is unreachable — hard-capped limits + mandatory post-blackout audit.
- **Wrong-recipient protection:** Pre-dispatch `POST /transfers/{id}/cancel` grace window (e.g., 10–15 min until batch departs) + Phase-2 Confirmation of Payee.
- **Account recovery:** Outage-safe MFA recovery codes, device re-binding cooling-off period, and Mars-local identity re-verification fallback.
- **Disputes & chargeback clocks:** `disputes` table pauses `sla_deadline_at` automatically during `PAUSED_CONJUNCTION` windows (status flips transparently to customer).
- **Estate / incapacity:** `beneficiaries` table captures encrypted next-of-kin share (`share_bps`) and OST Art. VIII jurisdiction anchor for dual-planet probate.
- **Explainable AML holds:** `aml_alerts.reason_explanation` stores human-readable adverse-action reasons; false positives carry an asymmetric Mars cost (up to 14-sol delay!), so low-value local survival spend stays separated from high-value outbound review thresholds.
- **Legal/regulatory anchors:** Outer Space Treaty (1967) Art. II/VI/VIII + Earth EMI/MSB/MiCA anchor entity + GDPR Art. 17(3)(b) 7-year AML retention + Ch. V SCCs + FATF Travel Rule at Earth correspondent boundary ([ADR-010](adr/ADR-010-privacy-retention-and-compliance.md)).

---

## 8. Planetary Science & RF Engineering Constraints (Verified)

- **Dust storms vs RF:** Martian dust (1–10 µm) attenuates X-band RF `<0.01 dB` and Ka-band `<0.1 dB` — it kills **solar power (>90–99% irradiance drop)** and **optical/laser links** (Mie scattering), NOT radio directly.
- **Horizon & relay topology:** Direct surface line-of-sight on Mars (`R = 3,389.5 km`): 2 m rover antenna sees **`~3.7 km`**; a 40 km direct link requires a **`~236 m` mast**. Outposts rely on **orbital relay pass windows** (MRO/MAVEN/TGO-class) with periodic planetary occlusion.
- **Link budget & FSPL:** Distance swing `55M → 401M km` causes a **`17.26 dB` (`53.2×` power) FSPL swing** (X-band 8.4 GHz: `265.7 → 283.0 dB`; Ka-band 32 GHz: `277.4 → 294.6 dB`), driving variable bit rates across the **779.94-day** synodic cycle and **DSN pass scheduling** (Goldstone/Madrid/Canberra).
- **Orbital eccentricity (`e = 0.0934`):** Drives a **`1.45×`** perihelion-to-aphelion solar flux swing, seasonal southern-hemisphere dust storms, and Equation of Time (`LTST − LMST`) variation across the `668.6`-sol Martian year.
- **Solar conjunction realism:** `SEP < ~2°` triggers a ~14-sol **uplink command moratorium** to prevent corrupted instructions; low-rate carrier/telemetry downlink can persist with elevated BER, while total solar-disk occultation lasts only **~1–2 days**.
