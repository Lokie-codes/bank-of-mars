import { describe, expect, it } from 'vitest';
import { TransferPreviewController, type TimerScheduler } from './transferController';

interface FakeTimer {
  id: number;
  delayMs: number;
  cleared: boolean;
  callback: () => void;
}

class FakeScheduler implements TimerScheduler<number> {
  private nextId = 1;
  readonly timers = new Map<number, FakeTimer>();

  setTimeout(callback: () => void, delayMs: number): number {
    const id = this.nextId++;
    this.timers.set(id, { id, delayMs, cleared: false, callback });
    return id;
  }

  clearTimeout(handle: number): void {
    const entry = this.timers.get(handle);
    if (entry) {
      entry.cleared = true;
    }
  }

  /** Run every non-cleared timer in scheduled delay order. */
  flushAll(): void {
    const active = [...this.timers.values()]
      .filter((t) => !t.cleared)
      .sort((a, b) => a.delayMs - b.delayMs);
    for (const timer of active) {
      if (!timer.cleared) {
        timer.cleared = true;
        timer.callback();
      }
    }
  }

  /** Hostile test helper: invoke ALL timers including ones already cleared (simulates race). */
  forceFireAllStaleCallbacks(): void {
    for (const timer of this.timers.values()) {
      timer.callback();
    }
  }
}

describe('TransferPreviewController (timer-cancelable wave playback)', () => {
  it('completes causal wave playback from QUEUED_FOR_EARTH -> SETTLED when uninterrupted', () => {
    const scheduler = new FakeScheduler();
    const controller = new TransferPreviewController({ scheduler });
    const history: string[] = [];

    controller.subscribe((s) => history.push(`${s.machine.status}:${s.visibleStatus}`));
    const result = controller.start({ direction: 'EARTH_TO_MARS', payeeMatchStatus: 'EXACT_MATCH' });

    expect(result.started).toBe(true);
    expect(controller.getPendingTimerCount()).toBe(3);

    scheduler.flushAll();

    expect(controller.getState().machine.status).toBe('SETTLED');
    expect(controller.getState().visibleStatus).toBe('SETTLED');
    expect(controller.getPendingTimerCount()).toBe(0);
    // Earth-side visibleStatus never leaks EARTH_RECEIVED before SETTLED!
    expect(history).toEqual([
      'QUEUED_FOR_EARTH:QUEUED_FOR_EARTH',
      'IN_TRANSIT:IN_TRANSIT',
      'EARTH_RECEIVED:IN_TRANSIT',
      'SETTLED:SETTLED',
    ]);
  });

  it('cancels all pending wave timers on DEAD_LETTER and NEVER overwrites back to SETTLED', () => {
    const scheduler = new FakeScheduler();
    const controller = new TransferPreviewController({ scheduler });

    controller.start({ direction: 'EARTH_TO_MARS', payeeMatchStatus: 'EXACT_MATCH' });
    expect(controller.getPendingTimerCount()).toBe(3);

    const dead = controller.triggerDeadLetter('Correspondent ACK dropped');
    expect(dead.machine.status).toBe('DEAD_LETTER');
    expect(dead.active).toBe(false);
    expect(dead.pendingTimerCount).toBe(0);
    expect([...scheduler.timers.values()].every((t) => t.cleared)).toBe(true);

    // Even if a broken/racy timer still fires all callbacks, state MUST stay DEAD_LETTER!
    scheduler.forceFireAllStaleCallbacks();
    expect(controller.getState().machine.status).toBe('DEAD_LETTER');
    expect(controller.getState().visibleStatus).toBe('DEAD_LETTER');
  });

  it('cancels pending timers cleanly on reset() and pre-dispatch cancel()', () => {
    const scheduler = new FakeScheduler();
    const controller = new TransferPreviewController({ scheduler });

    controller.start({ direction: 'MARS_TO_EARTH', payeeMatchStatus: 'EXACT_MATCH' });
    const cancelled = controller.cancel('WRONG_RECIPIENT');
    expect(cancelled.machine.status).toBe('CANCELLED');
    expect(cancelled.pendingTimerCount).toBe(0);

    scheduler.forceFireAllStaleCallbacks();
    expect(controller.getState().machine.status).toBe('CANCELLED');

    controller.start({ direction: 'EARTH_TO_MARS', payeeMatchStatus: 'EXACT_MATCH' });
    const resetSnap = controller.reset();
    expect(resetSnap.machine.status).toBe('INITIATED');
    expect(resetSnap.pendingTimerCount).toBe(0);

    scheduler.forceFireAllStaleCallbacks();
    expect(controller.getState().machine.status).toBe('INITIATED');
  });

  it('refuses to start playback on CoP NO_MATCH without explicit override boolean', () => {
    const scheduler = new FakeScheduler();
    const controller = new TransferPreviewController({ scheduler });

    const refused = controller.start({ payeeMatchStatus: 'NO_MATCH' });
    expect(refused.started).toBe(false);
    expect(controller.getPendingTimerCount()).toBe(0);
    expect(controller.getState().machine.status).toBe('INITIATED');

    const allowed = controller.start({
      payeeMatchStatus: 'NO_MATCH',
      explicitNoMatchOverride: true,
    });
    expect(allowed.started).toBe(true);
    expect(controller.getPendingTimerCount()).toBe(3);
  });

  it('allows four-eyes requeue after DEAD_LETTER without starting runaway timers', () => {
    const scheduler = new FakeScheduler();
    const controller = new TransferPreviewController({ scheduler });

    controller.start({ direction: 'EARTH_TO_MARS' });
    controller.triggerDeadLetter('Timeout');

    const rejectedSelf = controller.requeueAfterApproval({
      approvalId: 'apr-1',
      makerId: 'ops-a',
      checkerId: 'ops-a',
    });
    expect(rejectedSelf.machine.status).toBe('DEAD_LETTER');

    const approved = controller.requeueAfterApproval({
      approvalId: 'apr-2',
      makerId: 'ops-a',
      checkerId: 'ops-b',
    });
    expect(approved.machine.status).toBe('QUEUED_FOR_EARTH');
    expect(approved.pendingTimerCount).toBe(0);
  });

  it('pauseTimers cancels pending timers cleanly without resetting state', () => {
    const scheduler = new FakeScheduler();
    const controller = new TransferPreviewController({ scheduler });

    controller.start({ direction: 'EARTH_TO_MARS' });
    expect(controller.getPendingTimerCount()).toBe(3);

    const paused = controller.pauseTimers();
    expect(paused.active).toBe(false);
    expect(paused.pendingTimerCount).toBe(0);
    expect(paused.machine.status).toBe('QUEUED_FOR_EARTH');

    scheduler.forceFireAllStaleCallbacks();
    expect(controller.getState().machine.status).toBe('QUEUED_FOR_EARTH');
  });
});
