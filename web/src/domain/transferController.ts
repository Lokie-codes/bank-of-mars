/**
 * Pure, timer-cancelable preview controller for interplanetary wave playback.
 *
 * Critical race-safety guarantee:
 *  - Every scheduled wave timer handle is tracked and cancelled immediately on
 *    `triggerDeadLetter()`, `cancel()`, `reset()`, `start()`, or `dispose()`.
 *  - A monotonic `runId` token AND terminal/override guard reject any stale
 *    callback even if invoked externally after cancellation — wave playback can
 *    NEVER overwrite `DEAD_LETTER` back to `SETTLED` (or `CANCELLED` to `IN_TRANSIT`).
 */

import type {
  CancelReasonCode,
  PayeeMatchStatus,
  TransferDirection,
  TransferStatus,
} from '../types/banking';
import {
  WAVE_BLOCKING_STATES,
  evaluateDispatchGuard,
  getVisibleTrackerStatus,
  transitionTransferState,
  type DispatchGuardResult,
  type TransferMachineState,
} from './transferState';

export interface TimerScheduler<THandle = unknown> {
  setTimeout(callback: () => void, delayMs: number): THandle;
  clearTimeout(handle: THandle): void;
}

const DEFAULT_SCHEDULER: TimerScheduler<ReturnType<typeof globalThis.setTimeout>> = {
  setTimeout: (callback, delayMs) => globalThis.setTimeout(callback, delayMs),
  clearTimeout: (handle) => globalThis.clearTimeout(handle),
};

export interface WavePlaybackTimings {
  readonly dispatchDelayMs: number;
  readonly receiverCommitDelayMs: number;
  readonly settleAckDelayMs: number;
}

export const DEFAULT_WAVE_TIMINGS: WavePlaybackTimings = {
  dispatchDelayMs: 600,
  receiverCommitDelayMs: 1_200,
  settleAckDelayMs: 1_800,
};

export interface ControllerSnapshot {
  readonly runId: number;
  readonly active: boolean;
  readonly pendingTimerCount: number;
  readonly machine: TransferMachineState;
  readonly visibleStatus: TransferStatus;
  readonly lastGuardFailure: Extract<DispatchGuardResult, { allowed: false }> | null;
  readonly lastRejection: string | null;
}

export interface StartPlaybackOptions {
  readonly direction?: TransferDirection;
  readonly payeeMatchStatus?: PayeeMatchStatus;
  readonly explicitNoMatchOverride?: boolean;
  readonly explicitPartialMatchAck?: boolean;
  readonly explicitUnavailableOverride?: boolean;
  readonly quoteExpired?: boolean;
  readonly availableMinor?: bigint;
  readonly requiredMinor?: bigint;
  readonly timings?: WavePlaybackTimings;
}

export type StartPlaybackResult =
  | { readonly started: true; readonly snapshot: ControllerSnapshot }
  | {
      readonly started: false;
      readonly guard: Extract<DispatchGuardResult, { allowed: false }>;
      readonly snapshot: ControllerSnapshot;
    };

export class TransferPreviewController<THandle = unknown> {
  private readonly scheduler: TimerScheduler<THandle>;
  private readonly pendingTimers = new Set<THandle>();
  private readonly listeners = new Set<(snapshot: ControllerSnapshot) => void>();

  private runId = 0;
  private active = false;
  private direction: TransferDirection = 'EARTH_TO_MARS';
  private machine: TransferMachineState;
  private lastGuardFailure: Extract<DispatchGuardResult, { allowed: false }> | null = null;
  private lastRejection: string | null = null;

  constructor(
    options: {
      scheduler?: TimerScheduler<THandle>;
      direction?: TransferDirection;
      maxAttempts?: number;
    } = {},
  ) {
    this.scheduler = (options.scheduler ??
      (DEFAULT_SCHEDULER as unknown as TimerScheduler<THandle>));
    this.direction = options.direction ?? 'EARTH_TO_MARS';
    this.machine = this.createInitialMachine(this.direction, options.maxAttempts ?? 3);
  }

  private createInitialMachine(
    direction: TransferDirection,
    maxAttempts = 3,
  ): TransferMachineState {
    return {
      status: 'INITIATED',
      direction,
      ackArrivedOnOrigin: false,
      attempts: 0,
      maxAttempts,
      reversalOf: null,
      lastError: null,
      lastRecoveryCode: null,
      breakDetected: null,
    };
  }

  private cancelAllTimers(): void {
    for (const handle of this.pendingTimers) {
      this.scheduler.clearTimeout(handle);
    }
    this.pendingTimers.clear();
  }

  private emit(): void {
    const snapshot = this.getState();
    for (const listener of this.listeners) {
      listener(snapshot);
    }
  }

  subscribe(listener: (snapshot: ControllerSnapshot) => void): () => void {
    this.listeners.add(listener);
    return () => {
      this.listeners.delete(listener);
    };
  }

  getPendingTimerCount(): number {
    return this.pendingTimers.size;
  }

  getState(): ControllerSnapshot {
    return {
      runId: this.runId,
      active: this.active,
      pendingTimerCount: this.pendingTimers.size,
      machine: { ...this.machine },
      visibleStatus: getVisibleTrackerStatus(this.machine.status, this.machine.ackArrivedOnOrigin),
      lastGuardFailure: this.lastGuardFailure,
      lastRejection: this.lastRejection,
    };
  }

  private scheduleWaveStep(expectedRunId: number, delayMs: number, step: () => void): void {
    let handle!: THandle;
    handle = this.scheduler.setTimeout(() => {
      this.pendingTimers.delete(handle);
      // Race-safety guard #1: discard callbacks from superseded/cancelled/dead-lettered runs.
      if (expectedRunId !== this.runId || !this.active) {
        return;
      }
      // Race-safety guard #2: never advance past DEAD_LETTER or terminal states.
      if (WAVE_BLOCKING_STATES.has(this.machine.status)) {
        this.active = false;
        this.cancelAllTimers();
        return;
      }
      step();
    }, delayMs);
    this.pendingTimers.add(handle);
  }

  /**
   * Arm and start preview playback.
   * Refuses to start when CoP is `NO_MATCH` without `explicitNoMatchOverride === true`,
   * when quote is expired, or when funds are insufficient.
   */
  start(options: StartPlaybackOptions = {}): StartPlaybackResult {
    const guard = evaluateDispatchGuard({
      payeeMatchStatus: options.payeeMatchStatus ?? 'EXACT_MATCH',
      explicitNoMatchOverride: options.explicitNoMatchOverride,
      explicitPartialMatchAck: options.explicitPartialMatchAck,
      explicitUnavailableOverride: options.explicitUnavailableOverride,
      quoteExpired: options.quoteExpired,
      availableMinor: options.availableMinor,
      requiredMinor: options.requiredMinor,
    });

    if (!guard.allowed) {
      this.lastGuardFailure = guard;
      this.lastRejection = guard.message;
      this.emit();
      return { started: false, guard, snapshot: this.getState() };
    }

    this.cancelAllTimers();
    this.runId += 1;
    const currentRunId = this.runId;
    this.direction = options.direction ?? this.direction;
    this.machine = this.createInitialMachine(this.direction, this.machine.maxAttempts);
    this.lastGuardFailure = null;
    this.lastRejection = null;

    if (this.direction === 'MARS_TO_MARS') {
      const settled = transitionTransferState(this.machine, { type: 'SETTLE_LOCAL_M2M' });
      if (settled.ok) {
        this.machine = settled.state;
      }
      this.active = false;
      this.emit();
      return { started: true, snapshot: this.getState() };
    }

    const queued = transitionTransferState(this.machine, { type: 'QUEUE_FOR_EARTH' });
    if (queued.ok) {
      this.machine = queued.state;
    }
    this.active = true;

    const timings = options.timings ?? DEFAULT_WAVE_TIMINGS;

    this.scheduleWaveStep(currentRunId, timings.dispatchDelayMs, () => {
      const next = transitionTransferState(this.machine, { type: 'DISPATCH' });
      if (next.ok) {
        this.machine = next.state;
        this.emit();
      }
    });

    this.scheduleWaveStep(currentRunId, timings.receiverCommitDelayMs, () => {
      const next = transitionTransferState(this.machine, { type: 'RECEIVER_COMMIT' });
      if (next.ok) {
        this.machine = next.state;
        this.emit();
      }
    });

    this.scheduleWaveStep(currentRunId, timings.settleAckDelayMs, () => {
      const next = transitionTransferState(this.machine, { type: 'SETTLE_ON_ACK' });
      if (next.ok) {
        this.machine = next.state;
      }
      this.active = false;
      this.cancelAllTimers();
      this.emit();
    });

    this.emit();
    return { started: true, snapshot: this.getState() };
  }

  /** Cancel pending wave timers without resetting machine state (used by Pause/Scrub). */
  pauseTimers(): ControllerSnapshot {
    this.cancelAllTimers();
    this.runId += 1;
    this.active = false;
    this.emit();
    return this.getState();
  }

  /**
   * Immediately cancel all pending wave timers, bump `runId`, and move to `DEAD_LETTER`.
   * Wave playback can NEVER overwrite `DEAD_LETTER` back to `SETTLED`.
   */
  triggerDeadLetter(reason: string): ControllerSnapshot {
    this.cancelAllTimers();
    this.runId += 1;
    this.active = false;

    const result = transitionTransferState(this.machine, { type: 'DEAD_LETTER', reason });
    if (result.ok) {
      this.machine = result.state;
      this.lastRejection = null;
    } else {
      this.lastRejection = result.message;
    }
    this.emit();
    return this.getState();
  }

  /** Cancel a queued transfer prior to dispatch and abort any pending wave timers. */
  cancel(reasonCode: CancelReasonCode = 'CHANGED_MIND', note?: string): ControllerSnapshot {
    const result = transitionTransferState(this.machine, { type: 'CANCEL', reasonCode, note });
    if (result.ok) {
      this.cancelAllTimers();
      this.runId += 1;
      this.active = false;
      this.machine = result.state;
      this.lastRejection = null;
    } else {
      this.lastRejection = result.message;
    }
    this.emit();
    return this.getState();
  }

  /** Four-eyes `DLQ_RETRY` returning a `DEAD_LETTER` item to `QUEUED_FOR_EARTH` (no auto-timers). */
  requeueAfterApproval(params: {
    readonly approvalId: string;
    readonly makerId: string;
    readonly checkerId: string;
  }): ControllerSnapshot {
    const result = transitionTransferState(this.machine, {
      type: 'APPROVE_DLQ_RETRY',
      ...params,
    });
    if (result.ok) {
      this.cancelAllTimers();
      this.runId += 1;
      this.active = false;
      this.machine = result.state;
      this.lastRejection = null;
    } else {
      this.lastRejection = result.message;
    }
    this.emit();
    return this.getState();
  }

  /** Cancel all pending timers and reset cleanly back to `INITIATED`. */
  reset(): ControllerSnapshot {
    this.cancelAllTimers();
    this.runId += 1;
    this.active = false;
    this.machine = this.createInitialMachine(this.direction, this.machine.maxAttempts);
    this.lastGuardFailure = null;
    this.lastRejection = null;
    this.emit();
    return this.getState();
  }

  /** Clean up all timers and subscribers (e.g. on React unmount). */
  dispose(): void {
    this.cancelAllTimers();
    this.runId += 1;
    this.active = false;
    this.listeners.clear();
  }
}
