/**
 * Mars24 Dual-Calendar Timekeeping — Allison & McEwen (2000), NASA GISS.
 *
 * Pure, deterministic UTC <-> MSD / MTC / colony LMST conversions with an exact
 * half-open `18:00:00.000 MTC` value-date cut-off (`MTC_1800_V1`).
 *
 * Verified reference constants:
 *  - `docs/adr/ADR-007-timekeeping-and-ephemeris.md`
 *  - `docs/PRODUCT_DESIGN.md` §5
 *  - `docs/db/schema.sql` (`colonies`)
 */

import type { ColonyCode, DualPlanetTime } from '../types/banking';

/** Mean Martian solar day (sol) in SI seconds (`24h 39m 35.244s`). */
export const MEAN_SOL_SECONDS = 88_775.244;

/** Mean Martian solar day in milliseconds. */
export const MEAN_SOL_MS = 88_775_244;

/** Ratio of mean solar day length on Mars vs Earth (`88775.244 / 86400`). */
export const EARTH_TO_MARS_SECOND_RATIO = 1.0274912517;

/** SI seconds per Mars minute (`MEAN_SOL_SECONDS / 1440`). */
export const MARS_MINUTE_SI_SECONDS = 61.649475;

/** Daily UTC drift of the Martian sol (`(88775.244 - 86400) / 60`). */
export const DAILY_UTC_DRIFT_MINUTES = 39.5874;

/** Approximate TT - UTC offset used by Mars24 (ADR-007). */
export const TT_MINUS_UTC_SECONDS = 69.184;

/** Julian Date at Unix epoch (`1970-01-01T00:00:00.000Z`). */
export const JD_UNIX_EPOCH = 2_440_587.5;

/** Allison & McEwen (2000) reference epoch JD_TT (`2000-01-06 00:00 TT`). */
export const MSD_EPOCH_JD_TT = 2_451_549.5;

/** Allison & McEwen (2000) MSD offset constant. */
export const MSD_OFFSET = 44_796.0;

/** Allison & McEwen (2000) prime-meridian correction term. */
export const MSD_CORRECTION = 0.0009626;

/** Value-date cut-off rule identifier persisted in `transfers.cutoff_rule_version`. */
export const CUTOFF_RULE_VERSION = 'MTC_1800_V1';

/** Cut-off hour in MTC (`[00:00:00.000, 18:00:00.000)` -> current sol; `>= 18:00:00.000` -> next sol). */
export const CUTOFF_MTC_HOURS = 18;
export const CUTOFF_SOL_FRACTION = 0.75;
export const CUTOFF_MTC_MS = CUTOFF_MTC_HOURS * 3_600_000;

/** Speed of light in vacuum (SI exact, m/s). */
export const SPEED_OF_LIGHT_M_PER_S = 299_792_458;

/** Astronomical unit in kilometres (IAU 2012 exact). */
export const AU_KM = 149_597_870.7;

/** Airy-0 prime meridian (Sinus Meridiani — NOT Gale Crater). */
export const AIRY_0_EAST_LON_DEG = 0.0;

/** NIST (Ashby & Patla, 2025) Mars surface clock drift vs Earth geoid (µs/day). */
export const RELATIVISTIC_DRIFT_US_PER_DAY = 477;
export const RELATIVISTIC_DRIFT_UNCERTAINTY_US_PER_DAY = 226;

export const MS_PER_DAY = 86_400_000;
export const MS_PER_SECOND = 1_000;

export interface ColonyDefinition {
  readonly code: ColonyCode;
  readonly name: string;
  readonly eastLongitudeDeg: number;
  readonly elevationKm: number;
  /** Offset east of Airy-0 in Mars hours (`eastLongitudeDeg / 15`). */
  readonly mtcOffsetMarsHours: number;
}

/** Seeded Mars colonies matching `docs/db/schema.sql` and `ADR-007`. */
export const COLONIES: Readonly<Record<ColonyCode, ColonyDefinition>> = {
  GALE: {
    code: 'GALE',
    name: 'Gale Crater',
    eastLongitudeDeg: 137.4417,
    elevationKm: -4.5,
    mtcOffsetMarsHours: 137.4417 / 15,
  },
  HELLAS: {
    code: 'HELLAS',
    name: 'Hellas Planitia',
    eastLongitudeDeg: 70.5,
    elevationKm: -7.15,
    mtcOffsetMarsHours: 70.5 / 15,
  },
  OLYMPUS: {
    code: 'OLYMPUS',
    name: 'Olympus Mons',
    eastLongitudeDeg: 226.2,
    elevationKm: 21.9,
    mtcOffsetMarsHours: 226.2 / 15,
  },
};

export interface ValueDateCutoffResult {
  readonly utcMs: number;
  readonly utcIso: string;
  /** Earth UTC business date (`YYYY-MM-DD`). */
  readonly earthValueDate: string;
  /** Continuous Mars Sol Date (Allison & McEwen 2000). */
  readonly msd: number;
  /** Integer sol index (`floor(MSD)`). */
  readonly msdFloor: number;
  /** MTC hours in `[0, 24)`. */
  readonly mtcHours: number;
  /** MTC milliseconds within the sol in `[0, 86_400_000)`. */
  readonly mtcMs: number;
  /** Display MTC (`HH:MM:SS`, nearest second modulo 86400). */
  readonly mtc: string;
  /** Exact floored MTC with milliseconds (`HH:MM:SS.mmm`) — never rounds across cut-off. */
  readonly mtcExact: string;
  /** Immutable value-date sol (`msdFloor` if `mtc < 18:00:00.000`, else `msdFloor + 1`). */
  readonly msdValueDate: number;
  /** True iff `mtc >= 18:00:00.000` (exact half-open interval). */
  readonly afterCutoff: boolean;
  readonly cutoffRuleVersion: typeof CUTOFF_RULE_VERSION;
  /** Next upcoming `18:00:00.000 MTC` UTC instant. */
  readonly nextCutoffUtcMs: number;
  readonly nextCutoffUtcIso: string;
  /** Sol index whose cut-off is `nextCutoffUtcIso`. */
  readonly nextCutoffMsd: number;
}

export interface ExtendedDualPlanetTime extends DualPlanetTime {
  readonly utcMs: number;
  readonly msdFloor: number;
  readonly mtcExact: string;
  readonly mtcHours: number;
  readonly earthValueDate: string;
  readonly msdValueDate: number;
  readonly afterCutoff: boolean;
  readonly cutoffRuleVersion: typeof CUTOFF_RULE_VERSION;
  readonly nextCutoffUtcIso: string;
  readonly coloniesExact: Record<ColonyCode, string>;
}

/** Normalise any UTC input (`Date`, ISO string, or epoch ms) into epoch ms. */
export function toUtcMs(utcInput: Date | string | number): number {
  if (typeof utcInput === 'number') {
    if (!Number.isFinite(utcInput)) {
      throw new RangeError(`Invalid UTC epoch milliseconds: ${utcInput}`);
    }
    return utcInput;
  }
  const ms = utcInput instanceof Date ? utcInput.getTime() : Date.parse(utcInput);
  if (!Number.isFinite(ms)) {
    throw new RangeError(`Invalid UTC timestamp: ${String(utcInput)}`);
  }
  return ms;
}

/** Julian Date in UTC from Unix epoch milliseconds. */
export function utcToJdUtc(utcMs: number): number {
  return JD_UNIX_EPOCH + utcMs / MS_PER_DAY;
}

/** Julian Date in Terrestrial Time (`TT ≈ UTC + 69.184 s`). */
export function utcToJdTt(utcMs: number): number {
  return utcToJdUtc(utcMs) + TT_MINUS_UTC_SECONDS / 86_400;
}

/**
 * Compute continuous Mars Sol Date (MSD) from UTC epoch milliseconds.
 * Formula: Allison & McEwen (2000), NASA GISS Mars24.
 */
export function utcToMsd(utcMs: number): number {
  const jdTt = utcToJdTt(utcMs);
  return (jdTt - MSD_EPOCH_JD_TT) / EARTH_TO_MARS_SECOND_RATIO + MSD_OFFSET - MSD_CORRECTION;
}

/** Inverse of `utcToMsd`, returning floating-point UTC epoch milliseconds. */
export function msdToUtcMs(msd: number): number {
  const jdTt = (msd - MSD_OFFSET + MSD_CORRECTION) * EARTH_TO_MARS_SECOND_RATIO + MSD_EPOCH_JD_TT;
  const jdUtc = jdTt - TT_MINUS_UTC_SECONDS / 86_400;
  return (jdUtc - JD_UNIX_EPOCH) * MS_PER_DAY;
}

/** Split MSD into integer `msdFloor` and fractional sol strictly in `[0, 1)`. */
export function splitMsd(msd: number): { msdFloor: number; fraction: number } {
  let msdFloor = Math.floor(msd);
  let fraction = msd - msdFloor;
  if (fraction >= 1) {
    msdFloor += 1;
    fraction -= 1;
  } else if (fraction < 0) {
    msdFloor -= 1;
    fraction += 1;
  }
  return { msdFloor, fraction };
}

/** Sol fraction strictly in `[0, 1)`. */
export function solFraction(msd: number): number {
  return splitMsd(msd).fraction;
}

/** Mars Coordinated Time (MTC) in Mars hours `[0, 24)`. */
export function mtcHoursFromMsd(msd: number): number {
  return solFraction(msd) * 24;
}

/** Local Mean Solar Time (LMST) in Mars hours `[0, 24)` for an east longitude in degrees. */
export function lmstHoursFromMtc(mtcHours: number, eastLonDeg: number): number {
  const raw = mtcHours + eastLonDeg / 15;
  return ((raw % 24) + 24) % 24;
}

function pad2(value: number): string {
  return String(value).padStart(2, '0');
}

function pad3(value: number): string {
  return String(value).padStart(3, '0');
}

/**
 * Format Mars hours (`[0, 24)`) as `HH:MM:SS`.
 * - `'nearest'` (default): matches Mars24 / `PRODUCT_DESIGN.md` table rounding modulo 86400 s.
 * - `'floor'`: truncates without rounding upward across a cut-off boundary.
 */
export function formatMarsClock(hours: number, mode: 'floor' | 'nearest' = 'nearest'): string {
  const normalised = ((hours % 24) + 24) % 24;
  const totalSeconds =
    mode === 'floor'
      ? Math.floor(normalised * 3_600) % 86_400
      : Math.round(normalised * 3_600) % 86_400;
  const h = Math.floor(totalSeconds / 3_600);
  const m = Math.floor((totalSeconds % 3_600) / 60);
  const s = totalSeconds % 60;
  return `${pad2(h)}:${pad2(m)}:${pad2(s)}`;
}

/** Format Mars hours (`[0, 24)`) with exact floored milliseconds (`HH:MM:SS.mmm`). */
export function formatMarsClockMs(hours: number): string {
  const normalised = ((hours % 24) + 24) % 24;
  const totalMs = Math.floor(normalised * 3_600_000) % MS_PER_DAY;
  const h = Math.floor(totalMs / 3_600_000);
  const m = Math.floor((totalMs % 3_600_000) / 60_000);
  const s = Math.floor((totalMs % 60_000) / 1_000);
  const ms = totalMs % 1_000;
  return `${pad2(h)}:${pad2(m)}:${pad2(s)}.${pad3(ms)}`;
}

/**
 * Find the smallest integer UTC epoch ms whose `utcToMsd(t)` is `>= msdFloor + 0.75`
 * (`18:00:00.000 MTC` exact half-open boundary on `msdFloor`).
 */
export function computeCutoffUtcMs(msdFloor: number): number {
  const targetMsd = msdFloor + CUTOFF_SOL_FRACTION;
  let candidate = Math.round(msdToUtcMs(targetMsd));
  while (utcToMsd(candidate) < targetMsd) {
    candidate += 1;
  }
  while (utcToMsd(candidate - 1) >= targetMsd) {
    candidate -= 1;
  }
  return candidate;
}

/** Format epoch ms as ISO 8601 UTC without trailing fractional zeros (`YYYY-MM-DDTHH:MM:SSZ`). */
export function formatUtcIso(utcMs: number, includeMs = false): string {
  const iso = new Date(utcMs).toISOString();
  return includeMs ? iso : iso.replace(/\.\d{3}Z$/, 'Z');
}

/**
 * Pure value-date cut-off function (`MTC_1800_V1`).
 *
 * Exact half-open rule:
 *  - `mtc < 18:00:00.000`  -> `afterCutoff = false`, `msdValueDate = floor(MSD)`
 *  - `mtc >= 18:00:00.000` -> `afterCutoff = true`,  `msdValueDate = floor(MSD) + 1`
 */
export function getValueDateCutoff(utcInput: Date | string | number): ValueDateCutoffResult {
  const utcMs = toUtcMs(utcInput);
  const msd = utcToMsd(utcMs);
  const { msdFloor, fraction } = splitMsd(msd);
  const mtcHours = fraction * 24;
  const mtcMs = fraction * MS_PER_DAY;
  const afterCutoff = mtcMs >= CUTOFF_MTC_MS;
  const msdValueDate = afterCutoff ? msdFloor + 1 : msdFloor;
  const nextCutoffMsd = afterCutoff ? msdFloor + 1 : msdFloor;
  const nextCutoffUtcMs = computeCutoffUtcMs(nextCutoffMsd);
  const utcIso = formatUtcIso(utcMs, utcMs % 1000 !== 0);

  return {
    utcMs,
    utcIso,
    earthValueDate: new Date(utcMs).toISOString().slice(0, 10),
    msd,
    msdFloor,
    mtcHours,
    mtcMs,
    mtc: formatMarsClock(mtcHours, 'nearest'),
    mtcExact: formatMarsClockMs(mtcHours),
    msdValueDate,
    afterCutoff,
    cutoffRuleVersion: CUTOFF_RULE_VERSION,
    nextCutoffUtcMs,
    nextCutoffUtcIso: formatUtcIso(nextCutoffUtcMs, nextCutoffUtcMs % 1000 !== 0),
    nextCutoffMsd,
  };
}

/** Authoritative dual-planet clock snapshot matching `DualPlanetTime` plus cut-off metadata. */
export function getDualPlanetTime(utcInput: Date | string | number): ExtendedDualPlanetTime {
  const cutoff = getValueDateCutoff(utcInput);
  const galeHours = lmstHoursFromMtc(cutoff.mtcHours, COLONIES.GALE.eastLongitudeDeg);
  const hellasHours = lmstHoursFromMtc(cutoff.mtcHours, COLONIES.HELLAS.eastLongitudeDeg);
  const olympusHours = lmstHoursFromMtc(cutoff.mtcHours, COLONIES.OLYMPUS.eastLongitudeDeg);

  return {
    utc: cutoff.utcIso,
    utcMs: cutoff.utcMs,
    msd: cutoff.msd,
    msdFloor: cutoff.msdFloor,
    mtc: cutoff.mtc,
    mtcExact: cutoff.mtcExact,
    mtcHours: cutoff.mtcHours,
    earthValueDate: cutoff.earthValueDate,
    msdValueDate: cutoff.msdValueDate,
    afterCutoff: cutoff.afterCutoff,
    cutoffRuleVersion: cutoff.cutoffRuleVersion,
    nextCutoffUtcIso: cutoff.nextCutoffUtcIso,
    colonies: {
      GALE: formatMarsClock(galeHours, 'nearest'),
      HELLAS: formatMarsClock(hellasHours, 'nearest'),
      OLYMPUS: formatMarsClock(olympusHours, 'nearest'),
    },
    coloniesExact: {
      GALE: formatMarsClockMs(galeHours),
      HELLAS: formatMarsClockMs(hellasHours),
      OLYMPUS: formatMarsClockMs(olympusHours),
    },
  };
}

/** One-way light time in SI seconds for a distance in kilometres. */
export function computeOwltSeconds(distanceKm: number): number {
  if (!Number.isFinite(distanceKm) || distanceKm < 0) {
    throw new RangeError(`Distance must be a finite non-negative number of km: ${distanceKm}`);
  }
  return (distanceKm * 1_000) / SPEED_OF_LIGHT_M_PER_S;
}

/** Convert Earth distance in kilometres to Astronomical Units (AU). */
export function kmToAu(distanceKm: number): number {
  return distanceKm / AU_KM;
}

/** Human-readable duration in Earth units (e.g. `8m 08.5s`, `8m 09s`, `27m 48s`). */
export function formatDuration(seconds: number, decimals = 0): string {
  if (!Number.isFinite(seconds) || seconds < 0) {
    throw new RangeError(`Duration must be finite and non-negative: ${seconds}`);
  }
  const factor = 10 ** decimals;
  const rounded = Math.round(seconds * factor) / factor;
  const hours = Math.floor(rounded / 3_600);
  const mins = Math.floor((rounded % 3_600) / 60);
  const secs = rounded - hours * 3_600 - mins * 60;
  const secStr =
    decimals > 0
      ? secs.toFixed(decimals).padStart(decimals + 3, '0')
      : String(Math.round(secs)).padStart(2, '0');

  if (hours > 0) {
    return `${hours}h ${pad2(mins)}m ${secStr}s`;
  }
  if (mins > 0) {
    return `${mins}m ${secStr}s`;
  }
  return `${decimals > 0 ? secs.toFixed(decimals) : Math.round(secs)}s`;
}
