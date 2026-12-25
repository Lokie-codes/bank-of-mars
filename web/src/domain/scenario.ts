/**
 * Single-source-of-truth scenario store for Bank of Mars.
 *
 * Guarantees every clock, receipt, light-time label, queue depth, SEP angle,
 * and reconciliation certificate derives consistently from one scenario ID:
 *  - `clear2026`: 24 Dec 2026 17:04:00Z (`146.46M km`, OWLT `8m 08.5s` / `8m 09s`, `SEP 48.2°`)
 *  - `conj2028`:  21 Mar 2028 UTC start, ~14 sols, lift `~04 Apr 2028 UTC`, `0.8° SEP`,
 *                 `14,000` queued, `~5 min drain (288 s)`.
 *
 * Prose follows `en-GB` (`kilometres`, `authorised`, `cancelled`).
 * Every snapshot carries the persistent demo disclosure flag — zero fake live claims.
 */

import type {
  ConjunctionWindow,
  EarthLinkStatus,
  EtaConfidence,
  LinkStatus,
  ProposedPublicStatus,
  TransferStatus,
} from '../types/banking';
import {
  SEED_GBP_TO_USD_RATE,
  calculateSourceForTargetMrs,
  toSafeJsonMinor,
} from './currency';
import {
  MEAN_SOL_MS,
  computeOwltSeconds,
  formatDuration,
  formatUtcIso,
  getDualPlanetTime,
  kmToAu,
  type ExtendedDualPlanetTime,
} from './mars24';

export type ScenarioId = 'clear2026' | 'conj2028';

/** Persistent mandatory disclosure banner across all views. */
export const DEMO_DISCLOSURE_LABEL = 'Illustrative Scenario · Seeded Demo Data';
export const DEMO_ENVIRONMENT_NOTE =
  'Design-stage client simulation using seeded constants — no live banking backend or real funds.';

/** Seeded JPL-referenced conjunction windows matching `docs/db/schema.sql` (none in 2029). */
export const CONJUNCTION_CALENDAR_SEED: readonly ConjunctionWindow[] = [
  {
    conjunctionAt: '2026-01-09T11:07:00Z',
    moratoriumStart: '2026-01-02T00:00:00Z',
    moratoriumEnd: '2026-01-16T23:59:59Z',
    minSepDeg: 0.6,
    source: 'JPL_HORIZONS',
  },
  {
    conjunctionAt: '2028-03-21T01:56:00Z',
    moratoriumStart: '2028-03-14T00:00:00Z',
    moratoriumEnd: '2028-03-28T23:59:59Z',
    minSepDeg: 0.9,
    source: 'JPL_HORIZONS',
  },
  {
    conjunctionAt: '2030-05-25T12:00:00Z',
    moratoriumStart: '2030-05-18T00:00:00Z',
    moratoriumEnd: '2030-06-01T23:59:59Z',
    minSepDeg: 1.1,
    source: 'JPL_HORIZONS',
  },
];

/** Canonical 2028 illustrative blackout duration: 14 Martian sols (`1,242,853.416 s`). */
export const CONJ_2028_MORATORIUM_SOLS = 14;
export const CONJ_2028_START_UTC = '2028-03-21T00:00:00Z';
export const CONJ_2028_ALIGNMENT_UTC = '2028-03-21T01:56:00Z';
export const CONJ_2028_LIFT_UTC = formatUtcIso(
  Date.parse(CONJ_2028_START_UTC) + Math.round(CONJ_2028_MORATORIUM_SOLS * MEAN_SOL_MS),
);
export const CONJ_2028_LIFT_LABEL = '~04 Apr 2028 UTC';

export interface ScenarioTimelineStep {
  readonly step: number;
  readonly event: string;
  readonly earthUtc: string;
  readonly marsClock: ExtendedDualPlanetTime;
  readonly state: TransferStatus;
  /** What the Earth-side sender tracker may honestly display (respects light-speed causality!). */
  readonly earthVisibleStatus: TransferStatus;
  readonly planet: 'EARTH' | 'MARS';
  readonly offsetFromSubmitSeconds: number;
  readonly note: string;
}

export interface SampleTransferSpec {
  readonly id: string;
  readonly senderLabel: string;
  readonly recipientLabel: string;
  readonly recipientAccountNumber: string;
  readonly amountMrsMinor: number;
  readonly feeMrsMinor: number;
  readonly sourceGbpMinor: number;
  readonly gbpToUsdRate: string;
  readonly cancelWindowUntilUtc: string | null;
  readonly totalSubmitToSettledSeconds: number | null;
  readonly totalSubmitToSettledLabel: string;
  readonly roundTripExclProcessingSeconds: number;
  readonly roundTripExclProcessingLabel: string;
  readonly marsProcessingSeconds: number;
}

export interface ScenarioDefinition {
  readonly id: ScenarioId;
  readonly label: string;
  readonly shortLabel: string;
  readonly summary: string;
  readonly disclosureLabel: typeof DEMO_DISCLOSURE_LABEL;
  readonly baseUtc: string;
  readonly ukTimezoneLabel: string;
  readonly distanceKm: number;
  readonly distanceDisplayEnGb: string;
  readonly sepAngleDeg: number;
  readonly linkStatus: LinkStatus;
  readonly etaConfidence: EtaConfidence;
  readonly etaAccuracyBand: string;
  readonly localMarsBankingStatus: 'UP';
  readonly queueDepth: number;
  readonly dlqDepth: number;
  readonly drainRatePerSecond: number;
  /** `0.08 h` rounded in `OPERATIONS_AND_ECONOMICS.md` §1 = `288 s` (`14,000 / 50 = 280 s` exact). */
  readonly estimatedDrainSeconds: number;
  readonly exactDrainSecondsAtRate: number;
  readonly drainSummaryLabel: string;
  readonly moratoriumActive: boolean;
  readonly moratoriumStartUtc: string | null;
  readonly moratoriumEndUtc: string | null;
  readonly moratoriumEndDisplay: string | null;
  readonly moratoriumSols: number | null;
  readonly ephemerisCalendarNote: string | null;
  readonly lagSols: number;
  readonly nextConjunctionStartAt: string | null;
}

export interface ScenarioSnapshot {
  readonly id: ScenarioId;
  readonly label: string;
  readonly shortLabel: string;
  readonly summary: string;
  readonly disclosureLabel: typeof DEMO_DISCLOSURE_LABEL;
  readonly environmentNote: typeof DEMO_ENVIRONMENT_NOTE;
  readonly clock: ExtendedDualPlanetTime;
  readonly distanceKm: number;
  readonly distanceAu: number;
  readonly distanceDisplayEnGb: string;
  readonly owltExactSeconds: number;
  readonly owltRoundedSeconds: number;
  readonly owltExactLabel: string;
  readonly owltRoundedLabel: string;
  readonly rttExclProcessingSeconds: number;
  readonly rttExclProcessingLabel: string;
  readonly sepAngleDeg: number;
  readonly linkStatus: LinkStatus;
  readonly localMarsBankingStatus: 'UP';
  readonly etaConfidence: EtaConfidence;
  readonly etaAccuracyBand: string;
  readonly moratoriumActive: boolean;
  readonly moratoriumStartUtc: string | null;
  readonly moratoriumEndUtc: string | null;
  readonly moratoriumEndDisplay: string | null;
  readonly moratoriumSols: number | null;
  readonly ephemerisCalendarNote: string | null;
  readonly queueDepth: number;
  readonly drainRatePerSecond: number;
  readonly estimatedDrainSeconds: number;
  readonly exactDrainSecondsAtRate: number;
  readonly drainSummaryLabel: string;
  readonly sampleTransfer: SampleTransferSpec;
  readonly timeline: readonly ScenarioTimelineStep[];
  readonly earthLinkStatus: EarthLinkStatus;
  readonly publicStatus: ProposedPublicStatus;
  /** Demonstration UTC showing `18:00:00 MTC` next-sol rollover on `MSD 54382 -> 54383`. */
  readonly cutoffDemo: {
    readonly preCutoffUtc: string;
    readonly preCutoffClock: ExtendedDualPlanetTime;
    readonly exactCutoffUtc: string;
    readonly exactCutoffClock: ExtendedDualPlanetTime;
  };
}

const SCENARIO_DEFINITIONS: Readonly<Record<ScenarioId, ScenarioDefinition>> = {
  clear2026: {
    id: 'clear2026',
    label: 'Clear Link · 24 Dec 2026',
    shortLabel: 'Clear · 2026',
    summary:
      'Normal winter Earth–Mars link (146.46 million kilometres, 48.2° SEP). Canonical birthday transfer from Solihull to Gale Crater.',
    disclosureLabel: DEMO_DISCLOSURE_LABEL,
    baseUtc: '2026-12-24T17:04:00Z',
    ukTimezoneLabel: '17:04 GMT (winter UK time, not BST)',
    distanceKm: 146_460_000,
    distanceDisplayEnGb: '146.46 million kilometres',
    sepAngleDeg: 48.2,
    linkStatus: 'UP',
    etaConfidence: 'HIGH',
    etaAccuracyBand: '±5 min',
    localMarsBankingStatus: 'UP',
    queueDepth: 19,
    dlqDepth: 0,
    drainRatePerSecond: 50,
    estimatedDrainSeconds: 1,
    exactDrainSecondsAtRate: 0.38,
    drainSummaryLabel: 'Scheduled 11-min batch window',
    moratoriumActive: false,
    moratoriumStartUtc: null,
    moratoriumEndUtc: null,
    moratoriumEndDisplay: null,
    moratoriumSols: null,
    ephemerisCalendarNote: null,
    lagSols: 0,
    nextConjunctionStartAt: CONJ_2028_START_UTC,
  },
  conj2028: {
    id: 'conj2028',
    label: 'Solar Conjunction · Mar 2028',
    shortLabel: 'Conjunction · 2028',
    summary:
      '14-sol solar conjunction uplink moratorium starting 21 Mar 2028 UTC (0.8° SEP). Lift expected ~04 Apr 2028 UTC with ~5 min drain (288 s) for 14,000 queued items. Mars-local M2M remains instant.',
    disclosureLabel: DEMO_DISCLOSURE_LABEL,
    baseUtc: CONJ_2028_ALIGNMENT_UTC,
    ukTimezoneLabel: '01:56 GMT',
    /** Illustrative far-side conjunction geometry (~2.47 AU) — Mars sits behind the Sun. */
    distanceKm: 370_000_000,
    distanceDisplayEnGb: '370.00 million kilometres',
    sepAngleDeg: 0.8,
    linkStatus: 'MORATORIUM',
    etaConfidence: 'MORATORIUM_ESTIMATE',
    etaAccuracyBand: `After ${CONJ_2028_LIFT_LABEL} lift + drain`,
    localMarsBankingStatus: 'UP',
    queueDepth: 14_000,
    dlqDepth: 0,
    drainRatePerSecond: 50,
    /** Rounded 0.08 h from `OPERATIONS_AND_ECONOMICS.md` §1 (`0.08 * 3600 = 288 s`). */
    estimatedDrainSeconds: 288,
    /** Exact `14,000 / 50 = 280 s` before ongoing arrival (`~280.06 s` incl. `0.011 tx/s`). */
    exactDrainSecondsAtRate: 280,
    drainSummaryLabel: '~5 min drain (288 s)',
    moratoriumActive: true,
    moratoriumStartUtc: CONJ_2028_START_UTC,
    moratoriumEndUtc: CONJ_2028_LIFT_UTC,
    moratoriumEndDisplay: CONJ_2028_LIFT_LABEL,
    moratoriumSols: CONJ_2028_MORATORIUM_SOLS,
    ephemerisCalendarNote:
      'This illustrative scenario models a 14-sol blackout starting 21 Mar 2028 UTC and lifting ~04 Apr 2028 UTC. The astronomical alignment-centred ephemeris window spans 2028-03-14 to 2028-03-28 (min SEP 0.90°).',
    lagSols: 14,
    nextConjunctionStartAt: '2030-05-18T00:00:00Z',
  },
};

function buildClear2026Timeline(owltRoundedSeconds: number): ScenarioTimelineStep[] {
  const submitUtc = '2026-12-24T17:04:00Z';
  const dispatchUtc = '2026-12-24T17:15:00Z';
  const marsArriveUtc = '2026-12-24T17:23:09Z';
  const ackTransmitUtc = '2026-12-24T17:23:39Z';
  const earthSettledUtc = '2026-12-24T17:31:48Z';
  const submitMs = Date.parse(submitUtc);

  return [
    {
      step: 1,
      event: 'Quote confirmed & queued',
      earthUtc: submitUtc,
      marsClock: getDualPlanetTime(submitUtc),
      state: 'QUEUED_FOR_EARTH',
      earthVisibleStatus: 'QUEUED_FOR_EARTH',
      planet: 'EARTH',
      offsetFromSubmitSeconds: 0,
      note: 'Cancel window open until 17:15:00Z batch dispatch.',
    },
    {
      step: 2,
      event: 'Earth batch dispatched',
      earthUtc: dispatchUtc,
      marsClock: getDualPlanetTime(dispatchUtc),
      state: 'IN_TRANSIT',
      earthVisibleStatus: 'IN_TRANSIT',
      planet: 'EARTH',
      offsetFromSubmitSeconds: Math.round((Date.parse(dispatchUtc) - submitMs) / 1000),
      note: 'Ed25519-signed envelope in flight; Earth does not know Mars has received yet.',
    },
    {
      step: 3,
      event: 'Radio arrives on Mars',
      earthUtc: marsArriveUtc,
      marsClock: getDualPlanetTime(marsArriveUtc),
      state: 'EARTH_RECEIVED',
      /** Causality: Earth cannot observe Mars receipt until the return ACK arrives! */
      earthVisibleStatus: 'IN_TRANSIT',
      planet: 'MARS',
      offsetFromSubmitSeconds: Math.round((Date.parse(marsArriveUtc) - submitMs) / 1000),
      note: `+${formatDuration(owltRoundedSeconds)} OWLT; Mars verifies sig + seq and credits Maya (irrevocable finality).`,
    },
    {
      step: 4,
      event: 'Mars signs & sends ACK',
      earthUtc: ackTransmitUtc,
      marsClock: getDualPlanetTime(ackTransmitUtc),
      state: 'EARTH_RECEIVED',
      earthVisibleStatus: 'IN_TRANSIT',
      planet: 'MARS',
      offsetFromSubmitSeconds: Math.round((Date.parse(ackTransmitUtc) - submitMs) / 1000),
      note: `+30s Mars processing; signed ACK in flight (+${formatDuration(owltRoundedSeconds)}).`,
    },
    {
      step: 5,
      event: 'Earth receives signed ACK',
      earthUtc: earthSettledUtc,
      marsClock: getDualPlanetTime(earthSettledUtc),
      state: 'SETTLED',
      earthVisibleStatus: 'SETTLED',
      planet: 'EARTH',
      offsetFromSubmitSeconds: Math.round((Date.parse(earthSettledUtc) - submitMs) / 1000),
      note: 'Earth verifies ACK, closes clearing leg, and marks transfer SETTLED (27m 48s / 27.8m).',
    },
  ];
}

function buildConj2028Timeline(liftUtc: string): ScenarioTimelineStep[] {
  const startUtc = CONJ_2028_START_UTC;
  const alignmentUtc = CONJ_2028_ALIGNMENT_UTC;
  const drainCompleteUtc = formatUtcIso(Date.parse(liftUtc) + 288 * 1000);
  const startMs = Date.parse(startUtc);

  return [
    {
      step: 1,
      event: 'Moratorium begins (SEP < 2°)',
      earthUtc: startUtc,
      marsClock: getDualPlanetTime(startUtc),
      state: 'QUEUED_FOR_EARTH',
      earthVisibleStatus: 'QUEUED_FOR_EARTH',
      planet: 'EARTH',
      offsetFromSubmitSeconds: 0,
      note: 'Cross-planet uplinks paused; local Mars M2M transfers continue instantaneously.',
    },
    {
      step: 2,
      event: 'Solar conjunction alignment',
      earthUtc: alignmentUtc,
      marsClock: getDualPlanetTime(alignmentUtc),
      state: 'QUEUED_FOR_EARTH',
      earthVisibleStatus: 'QUEUED_FOR_EARTH',
      planet: 'EARTH',
      offsetFromSubmitSeconds: Math.round((Date.parse(alignmentUtc) - startMs) / 1000),
      note: '0.8° SEP — 14,000 illustrative items queued safely; no faster-than-light status claims.',
    },
    {
      step: 3,
      event: 'Moratorium lift & T+0 rescreen',
      earthUtc: liftUtc,
      marsClock: getDualPlanetTime(liftUtc),
      state: 'IN_TRANSIT',
      earthVisibleStatus: 'IN_TRANSIT',
      planet: 'EARTH',
      offsetFromSubmitSeconds: Math.round((Date.parse(liftUtc) - startMs) / 1000),
      note: `${CONJ_2028_LIFT_LABEL}: T0_PRE_DRAIN_RESCREEN runs before weighted priority drain (50 tx/s).`,
    },
    {
      step: 4,
      event: 'Queue drain completed',
      earthUtc: drainCompleteUtc,
      marsClock: getDualPlanetTime(drainCompleteUtc),
      state: 'SETTLED',
      earthVisibleStatus: 'SETTLED',
      planet: 'EARTH',
      offsetFromSubmitSeconds: Math.round((Date.parse(drainCompleteUtc) - startMs) / 1000),
      note: 'Illustrative ~5 min drain (288 s rounded from 0.08 h; 280 s exact at 50 tx/s).',
    },
  ];
}

export function getScenarioIds(): readonly ScenarioId[] {
  return ['clear2026', 'conj2028'];
}

export function getScenarioDefinition(id: ScenarioId): ScenarioDefinition {
  return SCENARIO_DEFINITIONS[id];
}

/**
 * Derive a complete, internally consistent snapshot for `clear2026` or `conj2028`.
 * Switching scenarios keeps every clock, ETA, receipt, queue metric, and status flag coherent.
 */
export function createScenarioSnapshot(id: ScenarioId): ScenarioSnapshot {
  const def = SCENARIO_DEFINITIONS[id];
  const clock = getDualPlanetTime(def.baseUtc);
  const owltExactSeconds = computeOwltSeconds(def.distanceKm);
  const owltRoundedSeconds = Math.round(owltExactSeconds);
  const rttExclProcessingSeconds = owltRoundedSeconds * 2;
  const fxSample = calculateSourceForTargetMrs(15_000n, 'GBP', SEED_GBP_TO_USD_RATE);

  const timeline =
    id === 'clear2026'
      ? buildClear2026Timeline(owltRoundedSeconds)
      : buildConj2028Timeline(CONJ_2028_LIFT_UTC);

  const sampleTransfer: SampleTransferSpec = {
    id: id === 'clear2026' ? 'demo-tx-clear2026-0001' : 'demo-tx-conj2028-0001',
    senderLabel: 'Maya’s mum · Solihull, UK',
    recipientLabel: 'Maya P. · Gale Crater',
    recipientAccountNumber: 'MRS-GALE-0001-000001',
    amountMrsMinor: 15_000,
    feeMrsMinor: 150,
    sourceGbpMinor: toSafeJsonMinor(fxSample.sourceMinor),
    gbpToUsdRate: SEED_GBP_TO_USD_RATE,
    cancelWindowUntilUtc: id === 'clear2026' ? '2026-12-24T17:15:00Z' : CONJ_2028_LIFT_UTC,
    totalSubmitToSettledSeconds: id === 'clear2026' ? 1_668 : null,
    totalSubmitToSettledLabel:
      id === 'clear2026' ? '27m 48s (27.8m)' : `After ${CONJ_2028_LIFT_LABEL} + ~5 min drain (288 s)`,
    roundTripExclProcessingSeconds: rttExclProcessingSeconds,
    roundTripExclProcessingLabel: formatDuration(rttExclProcessingSeconds),
    marsProcessingSeconds: 30,
  };

  const earthLinkStatus: EarthLinkStatus = {
    status: def.linkStatus,
    distanceKm: def.distanceKm,
    oneWayLightTimeSeconds: owltRoundedSeconds,
    roundTripSeconds: rttExclProcessingSeconds,
    queueDepth: def.queueDepth,
    moratoriumEndsAt: def.moratoriumEndUtc,
    asOfUtc: def.baseUtc,
  };

  const publicStatus: ProposedPublicStatus = {
    linkStatus: def.linkStatus,
    queueDepth: def.queueDepth,
    dlqDepth: def.dlqDepth,
    settlementP95Ms: id === 'clear2026' ? 1_668_000 : null,
    sloWindow: '28d_excl_moratorium',
    reconciliation: {
      status: def.moratoriumActive ? 'IN_FLIGHT_ONLY' : 'CLEAN',
      asOfMarsMsd: clock.msdFloor,
      asOfEarthUtc: def.baseUtc,
      inFlightM2eMinor: id === 'clear2026' ? 45_000 : 124_500_000,
      inFlightE2mMinor: id === 'clear2026' ? 15_000 : 185_500_000,
      unreconciledSuspenseMinor: 0,
      lagSols: def.lagSols,
      certificateHash:
        id === 'clear2026'
          ? 'sha256:demo-clear2026-msd54382-clean'
          : 'sha256:demo-conj2028-in-flight-only',
    },
    nextConjunctionStartAt: def.nextConjunctionStartAt,
    moratoriumEndsAt: def.moratoriumEndUtc,
    lastCleanReconciliationAtUtc: id === 'clear2026' ? def.baseUtc : '2028-03-20T23:59:59Z',
    sepAngleDeg: def.sepAngleDeg,
  };

  const preCutoffUtc = '2026-12-25T07:14:48Z';
  const preCutoffClock = getDualPlanetTime(preCutoffUtc);
  const exactCutoffClock = getDualPlanetTime(preCutoffClock.nextCutoffUtcIso);

  return {
    id: def.id,
    label: def.label,
    shortLabel: def.shortLabel,
    summary: def.summary,
    disclosureLabel: def.disclosureLabel,
    environmentNote: DEMO_ENVIRONMENT_NOTE,
    clock,
    distanceKm: def.distanceKm,
    distanceAu: Number(kmToAu(def.distanceKm).toFixed(3)),
    distanceDisplayEnGb: def.distanceDisplayEnGb,
    owltExactSeconds,
    owltRoundedSeconds,
    owltExactLabel: formatDuration(owltExactSeconds, 1),
    owltRoundedLabel: formatDuration(owltRoundedSeconds, 0),
    rttExclProcessingSeconds,
    rttExclProcessingLabel: formatDuration(rttExclProcessingSeconds, 0),
    sepAngleDeg: def.sepAngleDeg,
    linkStatus: def.linkStatus,
    localMarsBankingStatus: def.localMarsBankingStatus,
    etaConfidence: def.etaConfidence,
    etaAccuracyBand: def.etaAccuracyBand,
    moratoriumActive: def.moratoriumActive,
    moratoriumStartUtc: def.moratoriumStartUtc,
    moratoriumEndUtc: def.moratoriumEndUtc,
    moratoriumEndDisplay: def.moratoriumEndDisplay,
    moratoriumSols: def.moratoriumSols,
    ephemerisCalendarNote: def.ephemerisCalendarNote,
    queueDepth: def.queueDepth,
    drainRatePerSecond: def.drainRatePerSecond,
    estimatedDrainSeconds: def.estimatedDrainSeconds,
    exactDrainSecondsAtRate: def.exactDrainSecondsAtRate,
    drainSummaryLabel: def.drainSummaryLabel,
    sampleTransfer,
    timeline,
    earthLinkStatus,
    publicStatus,
    cutoffDemo: {
      preCutoffUtc,
      preCutoffClock,
      exactCutoffUtc: preCutoffClock.nextCutoffUtcIso,
      exactCutoffClock,
    },
  };
}
