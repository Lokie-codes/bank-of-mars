import { describe, expect, it } from 'vitest';
import {
  computeLiveMarsTime,
  createClockAnchor,
  formatDurationCompact,
  formatMsdTimestamp,
  formatUtcDateTime,
} from '../marsTime';

describe('marsTime utilities', () => {
  it('computes drift-corrected UTC and MTC advancing from anchor', () => {
    const anchor = createClockAnchor('2026-12-30T12:00:00Z', 60842.5, 1_000_000);
    const t0 = computeLiveMarsTime(anchor, 1_000_000);
    expect(t0.solDisplay).toBe('MSD 60,842');
    expect(t0.mtc).toBe('12:00:00');
    expect(t0.utcIso).toBe('2026-12-30T12:00:00.000Z');

    // Advance 60 Earth seconds -> UTC advances 60s, MSD advances slightly less than 60/86400
    const t1 = computeLiveMarsTime(anchor, 1_060_000);
    expect(t1.utcIso).toBe('2026-12-30T12:01:00.000Z');
    expect(t1.msd).toBeGreaterThan(t0.msd);
    expect(t1.mtc.startsWith('12:00:5')).toBe(true);
  });

  it('formats durations compactly and clamps negatives', () => {
    expect(formatDurationCompact(-10)).toBe('00M 00S');
    expect(formatDurationCompact(862)).toBe('14M 22S');
    expect(formatDurationCompact(3725)).toBe('1H 02M');
  });

  it('formats UTC and MSD timestamps consistently', () => {
    expect(formatUtcDateTime('2026-12-30T14:32:10Z')).toBe('2026-12-30 · 14:32 UTC');
    expect(formatMsdTimestamp(60842, '2026-12-30T09:14:00Z')).toBe('MSD 60842 · 09:14');
  });
});
