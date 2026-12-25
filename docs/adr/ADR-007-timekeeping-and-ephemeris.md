# ADR-007: Dual-Calendar Timekeeping & Deterministic Ephemeris

- **Status:** Accepted
- **Date:** 2026-12-24
- **Supersedes:** Baseline ADR-006

## Context
Baseline docs mixed sidereal day (`24h 37m`) with solar sol (`24h 39m 35.244s`), mislocated Airy-0 at Gale Crater (it is in **Sinus Meridiani**, `0.0°E`, chosen from Mariner 9 imagery in 1969), misattributed MTC/MSD to a "2024 paper" (actually **Allison & McEwen, 2000**, *NASA GISS Mars24*), used a false `2029` solar conjunction date, gave `MSD 20,412` (year **1931**) for `2026-12-24`, contradicted themselves by **100,000×** on relativistic clock drift (`ns` vs `µs/day`), and used `BST` in December.

## Decision
1. **Store every instant in UTC (`TIMESTAMPTZ` / `java.time.Instant`).** Never store formatted MTC, MSD, or LMST strings.
2. **Adopt Allison & McEwen (2000) formulas verbatim (Mars24):**
   - Mean Martian solar day (sol): **`88,775.244 s`** (`24h 39m 35.244s`).
   - Earth-to-Mars second ratio: **`1.0274912517`**.
   - Daily UTC drift per sol: **`39.5874 min/sol`** (`2,375.244 s`) → 12h shift in **`18.19 sols`**, 15:00 mid-afternoon in **`22.73 sols`**, full 24h wrap in **`36.38 sols`**.
   - `MSD = ((JD_TT - 2451549.5) / 1.0274912517) + 44796.0 - 0.0009626` (approx `TT = UTC + 69.184s`).
   - **Prime meridian Airy-0 = `0.0°E` (Sinus Meridiani).**
   - Colony offsets (`LMST = MTC + east_lon_deg / 15` Mars hours):
     - **Gale Crater:** `137.4417°E` → **`MTC + 9h 10m`** (approx)
     - **Hellas Planitia:** `70.5000°E` → **`MTC + 4h 42m`** (`4h 28m` west of Gale — NOT 25 min!)
     - **Olympus Mons:** `226.2000°E` → **`MTC + 15h 05m`**
3. **Value dates are explicit and immutable at creation (tri-temporal):**
   - `created_at` (UTC instant)
   - `value_date` (Earth UTC business date)
   - `msd_value_date` (integer Mars Sol Date, assigned by **one pure, tested cut-off function** with `cutoff_rule_version = 'MTC_1800_V1'`).
   - Exact boundary rule: half-open interval — `mtc < 18:00:00.000` values current `floor(MSD)`; `mtc >= 18:00:00.000` values **`floor(MSD) + 1`** (next sol, NOT +1 hour!).
   - Leap seconds (`23:59:60` UTC) handled via POSIX/smeared-UTC boundary clamping in the `Clock` adapter; business logic uses an injectable `java.time.Clock`.
4. **Ordering uses monotonic ledger `sequence` numbers, never timestamps.**
5. **Relativistic & solar-system timescales (documented honestly):**
   - Per **NIST (Ashby & Patla, 2025)**, Mars surface clocks tick **`+477 ± 226 µs/day`** faster than Earth geoid clocks (GR + orbital eccentricity `e = 0.0934`), and Shapiro delay near conjunction adds ~250 µs.
   - Those µs-scale effects are **7+ orders of magnitude smaller** than 3–22 min light time (`183–1,338 s`). We therefore do **not** claim "relativity of simultaneity" drives ledger design; **one-way light time + clock-sync uncertainty** do. Future high-precision interplanetary sync references solar-system coordinate timescales (**TCB/TDB** vs **TCG/TT**).
6. **Conjunction calendar is data (`conjunction_calendar`), seeded from JPL Horizons** (no overlap via `EXCLUDE USING gist`; verified dates: `2026-01-09`, `2028-03-21 UTC`, `~2030-05-25`; **no conjunction in 2029**). Modeled continuously by Sun–Earth–Mars (`SEP`) angle: `< ~2°` triggers **uplink moratorium** (~14 sols); full solar-disk occultation lasts only ~1–2 days.
7. **Distinguish Earth minutes (60 SI s) from Mars minutes (61.649 SI s)** explicitly in ETA calculations.

## Alternatives Considered
- **Store formatted MTC/LMST strings:** Rejected — unorderable, timezone-bug-prone, cannot recompute on colony edits.
- **Darian calendar:** Rejected — niche non-standard calendar unfamiliar to NASA/JPL ops and engineers.
- **Hard-coded blackout dates in code:** Rejected — prevents T−30d planning and ops override audits.

## Consequences
- Every worked example, test vector, and API ETA is reproducible from one deterministic formula verified against Mars24.
- `14 sols = 1,242,853 s` (+9.24 hours over 14 Earth days) is used explicitly in capacity sizing.
