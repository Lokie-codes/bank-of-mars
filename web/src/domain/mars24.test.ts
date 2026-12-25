import { describe, expect, it } from 'vitest';
import {
  AIRY_0_EAST_LON_DEG,
  COLONIES,
  CUTOFF_RULE_VERSION,
  EARTH_TO_MARS_SECOND_RATIO,
  MEAN_SOL_SECONDS,
  computeCutoffUtcMs,
  computeOwltSeconds,
  formatDuration,
  getDualPlanetTime,
  getValueDateCutoff,
  msdToUtcMs,
  utcToMsd,
} from './mars24';

describe('mars24 (Allison & McEwen 2000)', () => {
  it('uses mean solar sol length (88775.244s), Airy-0 prime meridian, and exact colony longitudes', () => {
    expect(MEAN_SOL_SECONDS).toBe(88_775.244);
    expect(EARTH_TO_MARS_SECOND_RATIO).toBe(1.0274912517);
    expect(AIRY_0_EAST_LON_DEG).toBe(0.0);
    expect(COLONIES.GALE.eastLongitudeDeg).toBe(137.4417);
    expect(COLONIES.HELLAS.eastLongitudeDeg).toBe(70.5);
    expect(COLONIES.OLYMPUS.eastLongitudeDeg).toBe(226.2);
  });

  it('reproduces the canonical 24 Dec 2026 worked example clocks verbatim', () => {
    const steps = [
      { utc: '2026-12-24T17:04:00Z', msdFrac: '0.1750', mtc: '04:11:58', gale: '13:21:44' },
      { utc: '2026-12-24T17:15:00Z', msdFrac: '0.1824', mtc: '04:22:40', gale: '13:32:26' },
      { utc: '2026-12-24T17:23:09Z', msdFrac: '0.1879', mtc: '04:30:36', gale: '13:40:22' },
      { utc: '2026-12-24T17:23:39Z', msdFrac: '0.1883', mtc: '04:31:05', gale: '13:40:51' },
      { utc: '2026-12-24T17:31:48Z', msdFrac: '0.1938', mtc: '04:39:01', gale: '13:48:47' },
    ];

    for (const s of steps) {
      const clock = getDualPlanetTime(s.utc);
      expect(clock.msdFloor).toBe(54_382);
      expect((clock.msd - clock.msdFloor).toFixed(4)).toBe(s.msdFrac);
      expect(clock.mtc).toBe(s.mtc);
      expect(clock.colonies.GALE).toBe(s.gale);
      expect(clock.afterCutoff).toBe(false);
      expect(clock.msdValueDate).toBe(54_382);
    }
  });

  it('computes Hellas and Olympus LMST offsets relative to Airy-0 MTC', () => {
    const clock = getDualPlanetTime('2026-12-24T17:04:00Z');
    // Hellas (70.5°E = +4h 42m), Olympus (226.2°E = +15h 04m 48s)
    expect(clock.colonies.HELLAS).toBe('08:53:58');
    expect(clock.colonies.OLYMPUS).toBe('19:16:46');
  });

  it('enforces exact half-open 18:00:00.000 MTC cut-off boundary', () => {
    const cutoffMs = computeCutoffUtcMs(54_382);
    const justBefore = getValueDateCutoff(cutoffMs - 1);
    const exactCutoff = getValueDateCutoff(cutoffMs);
    const oneSecAfter = getValueDateCutoff(cutoffMs + 1_000);

    expect(justBefore.cutoffRuleVersion).toBe(CUTOFF_RULE_VERSION);
    expect(justBefore.msdFloor).toBe(54_382);
    expect(justBefore.afterCutoff).toBe(false);
    expect(justBefore.msdValueDate).toBe(54_382);
    expect(justBefore.mtcExact.startsWith('17:59:59.')).toBe(true);

    expect(exactCutoff.msdFloor).toBe(54_382);
    expect(exactCutoff.afterCutoff).toBe(true);
    expect(exactCutoff.msdValueDate).toBe(54_383);
    expect(exactCutoff.mtcExact).toBe('18:00:00.000');

    expect(oneSecAfter.afterCutoff).toBe(true);
    expect(oneSecAfter.msdValueDate).toBe(54_383);
  });

  it('keeps 2026-12-25T07:14:48Z strictly before 18:00:00.000 MTC and 07:14:49Z strictly after', () => {
    const at48 = getValueDateCutoff('2026-12-25T07:14:48Z');
    const at49 = getValueDateCutoff('2026-12-25T07:14:49Z');

    expect(at48.msdFloor).toBe(54_382);
    expect(at48.afterCutoff).toBe(false);
    expect(at48.msdValueDate).toBe(54_382);
    expect(at48.mtcExact).toBe('17:59:59.906');

    expect(at49.msdFloor).toBe(54_382);
    expect(at49.afterCutoff).toBe(true);
    expect(at49.msdValueDate).toBe(54_383);

    // nextCutoffUtcIso must preserve milliseconds so it lands strictly AT or AFTER 18:00:00.000 MTC.
    const nextCutoff = getValueDateCutoff(at48.nextCutoffUtcIso);
    expect(nextCutoff.afterCutoff).toBe(true);
    expect(nextCutoff.msdValueDate).toBe(54_383);
    expect(nextCutoff.mtcExact).toBe('18:00:00.000');
  });

  it('round-trips utcToMsd and msdToUtcMs accurately', () => {
    const origMs = Date.parse('2026-12-24T17:04:00Z');
    const msd = utcToMsd(origMs);
    expect(Math.abs(msdToUtcMs(msd) - origMs)).toBeLessThan(0.01);
  });

  it('computes OWLT and human duration for 146.46 million km', () => {
    const owlt = computeOwltSeconds(146_460_000);
    expect(owlt).toBeCloseTo(488.538, 2);
    expect(formatDuration(owlt, 1)).toBe('8m 08.5s');
    expect(formatDuration(Math.round(owlt), 0)).toBe('8m 09s');
    expect(formatDuration(1_668, 0)).toBe('27m 48s');
  });
});
