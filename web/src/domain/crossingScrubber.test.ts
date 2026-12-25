import { describe, expect, it } from 'vitest';
import {
  buildCrossingBounds,
  clampElapsedSeconds,
  deriveCausalViewAtElapsed,
  getNextMilestoneSeconds,
} from './crossingScrubber';
import { createScenarioSnapshot } from './scenario';
import { buildActiveTransferMeta } from './transferMeta';

describe('crossingScrubber (pausable, step-through, scrubbable causality)', () => {
  const clear = createScenarioSnapshot('clear2026');
  const e2m = buildActiveTransferMeta({
    snapshot: clear,
    direction: 'EARTH_TO_MARS',
    amountMrsMinor: 15_000n,
  });
  const bounds = buildCrossingBounds(clear.clock.utc, clear.owltRoundedSeconds, e2m);

  it('clamps elapsed seconds cleanly within [0, 1668]', () => {
    expect(clampElapsedSeconds(-50, bounds.totalSec)).toBe(0);
    expect(clampElapsedSeconds(NaN, bounds.totalSec)).toBe(0);
    expect(clampElapsedSeconds(9_999, bounds.totalSec)).toBe(1_668);
    expect(clampElapsedSeconds(1_200, bounds.totalSec)).toBe(1_200);
    expect(bounds.milestones.map((m) => m.elapsedSec)).toEqual([0, 660, 1_149, 1_179, 1_668]);
  });

  it('shows Mars CREDITED while Earth stays IN_TRANSIT at 1,200 s (causal divergence)', () => {
    const view = deriveCausalViewAtElapsed({
      elapsedSec: 1_200,
      bounds,
      direction: 'EARTH_TO_MARS',
      status: 'EARTH_RECEIVED',
      isActive: true,
    });

    expect(view.utcClock).toBe('17:24:00Z');
    expect(view.elapsedLabel).toBe('T+20:00');
    expect(view.originStatus).toBe('IN_TRANSIT');
    expect(view.originHeadline).toBe('IN_TRANSIT — awaiting signed ACK');
    expect(view.remoteHeadline).toContain('CREDITED (irrevocable)');
    expect(view.outboundRatio).toBe(1);
    expect(view.processingRatio).toBe(1);
    expect(view.returnRatio).toBeGreaterThan(0);
    expect(view.returnRatio).toBeLessThan(1);
    expect(view.isPacketVisible).toBe(true);
  });

  it('steps cleanly across discrete milestones', () => {
    expect(getNextMilestoneSeconds(0, bounds)).toBe(660);
    expect(getNextMilestoneSeconds(660, bounds)).toBe(1_149);
    expect(getNextMilestoneSeconds(1_149, bounds)).toBe(1_179);
    expect(getNextMilestoneSeconds(1_179, bounds)).toBe(1_668);
    expect(getNextMilestoneSeconds(1_668, bounds)).toBe(1_668);
  });

  it('hides the moving packet on INITIATED, CANCELLED, and SETTLED, and freezes on DEAD_LETTER', () => {
    expect(
      deriveCausalViewAtElapsed({
        elapsedSec: 0,
        bounds,
        direction: 'EARTH_TO_MARS',
        status: 'INITIATED',
        isActive: false,
      }).isPacketVisible,
    ).toBe(false);

    expect(
      deriveCausalViewAtElapsed({
        elapsedSec: 200,
        bounds,
        direction: 'EARTH_TO_MARS',
        status: 'CANCELLED',
        isActive: false,
      }).isPacketVisible,
    ).toBe(false);

    expect(
      deriveCausalViewAtElapsed({
        elapsedSec: 1_668,
        bounds,
        direction: 'EARTH_TO_MARS',
        status: 'SETTLED',
        isActive: false,
      }).isPacketVisible,
    ).toBe(false);

    const dead = deriveCausalViewAtElapsed({
      elapsedSec: 900,
      bounds,
      direction: 'EARTH_TO_MARS',
      status: 'DEAD_LETTER',
      isActive: false,
    });
    expect(dead.phase).toBe('dead-letter');
    expect(dead.originStatus).toBe('DEAD_LETTER');
    expect(dead.elapsedSec).toBe(1_179);
    expect(dead.isPacketVisible).toBe(true);
  });
});
