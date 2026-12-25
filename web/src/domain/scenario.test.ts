import { describe, expect, it } from 'vitest';
import {
  CONJUNCTION_CALENDAR_SEED,
  CONJ_2028_LIFT_LABEL,
  DEMO_DISCLOSURE_LABEL,
  createScenarioSnapshot,
  getScenarioIds,
} from './scenario';

describe('scenario (single source of truth)', () => {
  it('exposes clear2026 and conj2028 with persistent illustrative demo disclosure', () => {
    expect(getScenarioIds()).toEqual(['clear2026', 'conj2028']);
    expect(DEMO_DISCLOSURE_LABEL).toBe('Illustrative Scenario · Seeded Demo Data');

    for (const id of getScenarioIds()) {
      const snap = createScenarioSnapshot(id);
      expect(snap.disclosureLabel).toBe(DEMO_DISCLOSURE_LABEL);
      expect(snap.localMarsBankingStatus).toBe('UP');
      expect(snap.distanceDisplayEnGb).toContain('kilometres');
    }
  });

  it('matches all verified clear2026 constants and causal 5-step timeline', () => {
    const snap = createScenarioSnapshot('clear2026');

    expect(snap.clock.utc).toBe('2026-12-24T17:04:00Z');
    expect(snap.clock.msdFloor).toBe(54_382);
    expect(snap.clock.mtc).toBe('04:11:58');
    expect(snap.clock.colonies.GALE).toBe('13:21:44');
    expect(snap.distanceKm).toBe(146_460_000);
    expect(snap.owltExactLabel).toBe('8m 08.5s');
    expect(snap.owltRoundedLabel).toBe('8m 09s');
    expect(snap.sepAngleDeg).toBe(48.2);
    expect(snap.linkStatus).toBe('UP');
    expect(snap.publicStatus.reconciliation.status).toBe('CLEAN');
    expect(snap.sampleTransfer.totalSubmitToSettledSeconds).toBe(1_668);
    expect(snap.sampleTransfer.totalSubmitToSettledLabel).toBe('27m 48s (27.8m)');

    expect(snap.timeline.map((t) => t.earthUtc)).toEqual([
      '2026-12-24T17:04:00Z',
      '2026-12-24T17:15:00Z',
      '2026-12-24T17:23:09Z',
      '2026-12-24T17:23:39Z',
      '2026-12-24T17:31:48Z',
    ]);

    // Causality: Earth tracker MUST stay IN_TRANSIT at steps 3 and 4 until return ACK arrives at step 5.
    expect(snap.timeline[2]?.state).toBe('EARTH_RECEIVED');
    expect(snap.timeline[2]?.earthVisibleStatus).toBe('IN_TRANSIT');
    expect(snap.timeline[3]?.earthVisibleStatus).toBe('IN_TRANSIT');
    expect(snap.timeline[4]?.earthVisibleStatus).toBe('SETTLED');

    // Cut-off demo flips 54382 -> 54383 cleanly at exact millisecond-preserving UTC instant.
    expect(snap.cutoffDemo.preCutoffClock.msdValueDate).toBe(54_382);
    expect(snap.cutoffDemo.preCutoffClock.afterCutoff).toBe(false);
    expect(snap.cutoffDemo.exactCutoffClock.msdValueDate).toBe(54_383);
    expect(snap.cutoffDemo.exactCutoffClock.afterCutoff).toBe(true);
    expect(snap.cutoffDemo.exactCutoffClock.mtcExact).toBe('18:00:00.000');
  });

  it('matches conj2028 lift ~04 Apr 2028 UTC (NEVER 20 Mar 2028), 0.8° SEP, 14,000 queued, 288s drain', () => {
    const snap = createScenarioSnapshot('conj2028');
    const serialized = JSON.stringify(snap);

    expect(snap.moratoriumActive).toBe(true);
    expect(snap.moratoriumStartUtc).toBe('2028-03-21T00:00:00Z');
    expect(snap.moratoriumSols).toBe(14);
    expect(snap.moratoriumEndDisplay).toBe('~04 Apr 2028 UTC');
    expect(CONJ_2028_LIFT_LABEL).toBe('~04 Apr 2028 UTC');
    expect(snap.moratoriumEndUtc?.startsWith('2028-04-04T')).toBe(true);
    expect(snap.sepAngleDeg).toBe(0.8);
    expect(snap.queueDepth).toBe(14_000);
    expect(snap.estimatedDrainSeconds).toBe(288);
    expect(snap.exactDrainSecondsAtRate).toBe(280);
    expect(snap.drainSummaryLabel).toContain('288 s');
    expect(snap.etaConfidence).toBe('MORATORIUM_ESTIMATE');
    expect(snap.publicStatus.reconciliation.status).toBe('IN_FLIGHT_ONLY');
    expect(snap.publicStatus.reconciliation.lagSols).toBe(14);
    expect(snap.ephemerisCalendarNote).toContain('2028-03-14');

    // Guard against the stale draft defect F6.
    expect(serialized).not.toContain('20 Mar 2028');
    expect(serialized).not.toContain('2028-03-20T00:00:00Z');
  });

  it('seeds JPL conjunction calendar with no 2029 conjunction', () => {
    const years = CONJUNCTION_CALENDAR_SEED.map((w) => w.conjunctionAt.slice(0, 4));
    expect(years).toEqual(['2026', '2028', '2030']);
  });
});
