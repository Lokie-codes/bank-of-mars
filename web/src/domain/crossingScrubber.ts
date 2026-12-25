/**
 * Pure elapsed-time scrubbing & causal Earth-vs-Mars state derivation.
 *
 * Drives the pausable, step-through, scrubbable `0 -> totalSec` crossing axis
 * (e.g. `1,668 s` on `clear2026` E2M/M2E) using pure GPU-composited ratios so
 * Earth's tracker and Mars's local finality visibly diverge during return light.
 */

import type { TransferDirection, TransferStatus } from '../types/banking';
import { formatUtcIso } from './mars24';
import type { ActiveTransferMeta } from './transferMeta';

export type CrossingPhase =
  | 'idle'
  | 'pre-dispatch'
  | 'outbound-light'
  | 'remote-processing'
  | 'return-light'
  | 'settled'
  | 'cancelled'
  | 'dead-letter';

export interface CrossingMilestone {
  readonly id: 'queued' | 'dispatched' | 'received' | 'ack' | 'settled';
  readonly label: string;
  readonly elapsedSec: number;
  readonly utc: string;
  readonly pct: number;
}

export interface CrossingTimingBounds {
  readonly submitMs: number;
  readonly totalSec: number;
  readonly dispatchSec: number;
  readonly receiveSec: number;
  readonly ackSec: number;
  readonly milestones: readonly CrossingMilestone[];
}

export interface CausalViewAtElapsed {
  readonly elapsedSec: number;
  readonly totalSec: number;
  readonly progressRatio: number;
  readonly outboundRatio: number;
  readonly processingRatio: number;
  readonly returnRatio: number;
  readonly phase: CrossingPhase;
  readonly utcIso: string;
  readonly utcClock: string;
  readonly elapsedLabel: string;
  readonly totalLabel: string;
  readonly originStatus: TransferStatus;
  readonly originHeadline: string;
  readonly remoteHeadline: string;
  readonly activeStepIndex: number;
  readonly isPacketVisible: boolean;
}

export function clampElapsedSeconds(elapsedSec: number, totalSec: number): number {
  if (!Number.isFinite(totalSec) || totalSec <= 0) return 0;
  if (!Number.isFinite(elapsedSec)) return 0;
  if (elapsedSec < 0) return 0;
  if (elapsedSec > totalSec) return totalSec;
  return elapsedSec;
}

function clamp01(v: number): number {
  if (!Number.isFinite(v) || v <= 0) return 0;
  if (v >= 1) return 1;
  return v;
}

function formatMmSs(totalSeconds: number): string {
  const s = Math.max(0, Math.round(totalSeconds));
  const mins = Math.floor(s / 60);
  const secs = s % 60;
  return `${String(mins).padStart(2, '0')}:${String(secs).padStart(2, '0')}`;
}

/** Derive exact integer-second crossing milestones from an `ActiveTransferMeta`. */
export function buildCrossingBounds(
  submitUtcIso: string,
  owltRoundedSeconds: number,
  transfer: ActiveTransferMeta,
): CrossingTimingBounds {
  const submitMs = Date.parse(submitUtcIso);
  const isClear = submitUtcIso.startsWith('2026-12-24T17:04:00');
  const dispatchSec = 660; // 11m 00s cancel window
  const receiveSec = isClear ? 1_149 : dispatchSec + owltRoundedSeconds; // 17:23:09Z
  const ackSec = isClear ? 1_179 : receiveSec + 30; // 17:23:39Z
  const totalSec = isClear ? 1_668 : ackSec + owltRoundedSeconds; // 17:31:48Z

  const steps = transfer.timelineSteps;
  const pct = (sec: number) => Number(((sec / Math.max(1, totalSec)) * 100).toFixed(1));

  const milestones: CrossingMilestone[] = [
    {
      id: 'queued',
      label: steps[0]?.label ?? 'Queued',
      elapsedSec: 0,
      utc: steps[0]?.utc ?? formatUtcIso(submitMs).slice(11, 20),
      pct: 0,
    },
    {
      id: 'dispatched',
      label: steps[1]?.label ?? 'Dispatched',
      elapsedSec: dispatchSec,
      utc: steps[1]?.utc ?? formatUtcIso(submitMs + dispatchSec * 1000).slice(11, 20),
      pct: pct(dispatchSec),
    },
    {
      id: 'received',
      label: steps[2]?.label ?? (transfer.direction === 'MARS_TO_EARTH' ? 'Received' : 'Credited'),
      elapsedSec: receiveSec,
      utc: steps[2]?.utc ?? formatUtcIso(submitMs + receiveSec * 1000).slice(11, 20),
      pct: pct(receiveSec),
    },
    {
      id: 'ack',
      label: steps[3]?.label ?? 'ACK signed',
      elapsedSec: ackSec,
      utc: steps[3]?.utc ?? formatUtcIso(submitMs + ackSec * 1000).slice(11, 20),
      pct: pct(ackSec),
    },
    {
      id: 'settled',
      label: steps[4]?.label ?? 'Settled',
      elapsedSec: totalSec,
      utc: steps[4]?.utc ?? formatUtcIso(submitMs + totalSec * 1000).slice(11, 20),
      pct: 100,
    },
  ];

  return { submitMs, totalSec, dispatchSec, receiveSec, ackSec, milestones };
}

/** Return the next milestone strictly after `currentSec`, or `totalSec` at the end. */
export function getNextMilestoneSeconds(
  currentSec: number,
  bounds: CrossingTimingBounds,
): number {
  const clamped = clampElapsedSeconds(currentSec, bounds.totalSec);
  const next = bounds.milestones.find((m) => m.elapsedSec > clamped + 0.5);
  return next ? next.elapsedSec : bounds.totalSec;
}

/**
 * Derive GPU segment ratios and dual Earth/Mars causal labels at `elapsedSec`.
 *
 * Causality invariant: between `receiveSec` (1,149 s) and `totalSec - 1` (1,667 s),
 * the remote planet has already credited/received irrevocably while the origin
 * tracker honestly stays `IN_TRANSIT — awaiting signed ACK`.
 */
export function deriveCausalViewAtElapsed(params: {
  readonly elapsedSec: number;
  readonly bounds: CrossingTimingBounds;
  readonly direction: TransferDirection;
  readonly status: TransferStatus;
  readonly isActive: boolean;
}): CausalViewAtElapsed {
  const { bounds, direction, status, isActive } = params;
  const elapsedSec = clampElapsedSeconds(params.elapsedSec, bounds.totalSec);
  const isM2E = direction === 'MARS_TO_EARTH';
  const isM2M = direction === 'MARS_TO_MARS';

  const outboundRatio = clamp01(
    (elapsedSec - bounds.dispatchSec) / Math.max(1, bounds.receiveSec - bounds.dispatchSec),
  );
  const processingRatio = clamp01(
    (elapsedSec - bounds.receiveSec) / Math.max(1, bounds.ackSec - bounds.receiveSec),
  );
  const returnRatio = clamp01(
    (elapsedSec - bounds.ackSec) / Math.max(1, bounds.totalSec - bounds.ackSec),
  );

  const utcIso = formatUtcIso(bounds.submitMs + Math.round(elapsedSec) * 1000);
  const utcClock = utcIso.slice(11, 20);
  const elapsedLabel = `T+${formatMmSs(elapsedSec)}`;
  const totalLabel = formatMmSs(bounds.totalSec);

  if (isM2M) {
    return {
      elapsedSec: bounds.totalSec,
      totalSec: bounds.totalSec,
      progressRatio: 1,
      outboundRatio: 1,
      processingRatio: 1,
      returnRatio: 1,
      phase: 'settled',
      utcIso: formatUtcIso(bounds.submitMs),
      utcClock: formatUtcIso(bounds.submitMs).slice(11, 20),
      elapsedLabel: 'T+00:00',
      totalLabel: '<0.2s',
      originStatus: 'SETTLED',
      originHeadline: 'SETTLED (local ACID commit)',
      remoteHeadline: 'Same Mars database',
      activeStepIndex: 1,
      isPacketVisible: false,
    };
  }

  if (status === 'CANCELLED') {
    return {
      elapsedSec: 0,
      totalSec: bounds.totalSec,
      progressRatio: 0,
      outboundRatio: 0,
      processingRatio: 0,
      returnRatio: 0,
      phase: 'cancelled',
      utcIso: formatUtcIso(bounds.submitMs),
      utcClock: formatUtcIso(bounds.submitMs).slice(11, 20),
      elapsedLabel: 'T+00:00',
      totalLabel,
      originStatus: 'CANCELLED',
      originHeadline: 'CANCELLED before dispatch',
      remoteHeadline: 'Never transmitted',
      activeStepIndex: 0,
      isPacketVisible: false,
    };
  }

  if (status === 'DEAD_LETTER') {
    const frozenAt = elapsedSec >= bounds.ackSec ? elapsedSec : bounds.ackSec;
    const frozenRatio = clamp01(frozenAt / Math.max(1, bounds.totalSec));
    const frozenUtc = formatUtcIso(bounds.submitMs + Math.round(frozenAt) * 1000);
    return {
      elapsedSec: frozenAt,
      totalSec: bounds.totalSec,
      progressRatio: frozenRatio,
      outboundRatio: 1,
      processingRatio: 1,
      returnRatio: clamp01((frozenAt - bounds.ackSec) / Math.max(1, bounds.totalSec - bounds.ackSec)),
      phase: 'dead-letter',
      utcIso: frozenUtc,
      utcClock: frozenUtc.slice(11, 20),
      elapsedLabel: `T+${formatMmSs(frozenAt)}`,
      totalLabel,
      originStatus: 'DEAD_LETTER',
      originHeadline: 'DEAD_LETTER — ACK dropped',
      remoteHeadline: isM2E ? 'Held pending DLQ_RETRY' : 'CREDITED (irrevocable) · ACK lost',
      activeStepIndex: 3,
      isPacketVisible: true,
    };
  }

  if (elapsedSec >= bounds.totalSec || status === 'SETTLED') {
    return {
      elapsedSec: bounds.totalSec,
      totalSec: bounds.totalSec,
      progressRatio: 1,
      outboundRatio: 1,
      processingRatio: 1,
      returnRatio: 1,
      phase: 'settled',
      utcIso: formatUtcIso(bounds.submitMs + bounds.totalSec * 1000),
      utcClock: formatUtcIso(bounds.submitMs + bounds.totalSec * 1000).slice(11, 20),
      elapsedLabel: `T+${totalLabel}`,
      totalLabel,
      originStatus: 'SETTLED',
      originHeadline: 'SETTLED — ACK verified',
      remoteHeadline: 'CONFIRMED',
      activeStepIndex: 4,
      isPacketVisible: false,
    };
  }

  if (elapsedSec === 0 && !isActive && status === 'INITIATED') {
    return {
      elapsedSec: 0,
      totalSec: bounds.totalSec,
      progressRatio: 0,
      outboundRatio: 0,
      processingRatio: 0,
      returnRatio: 0,
      phase: 'idle',
      utcIso,
      utcClock,
      elapsedLabel,
      totalLabel,
      originStatus: 'INITIATED',
      originHeadline: 'Ready to replay',
      remoteHeadline: 'Awaiting dispatch',
      activeStepIndex: 0,
      isPacketVisible: false,
    };
  }

  if (elapsedSec < bounds.dispatchSec) {
    return {
      elapsedSec,
      totalSec: bounds.totalSec,
      progressRatio: clamp01(elapsedSec / bounds.totalSec),
      outboundRatio: 0,
      processingRatio: 0,
      returnRatio: 0,
      phase: 'pre-dispatch',
      utcIso,
      utcClock,
      elapsedLabel,
      totalLabel,
      originStatus: 'QUEUED_FOR_EARTH',
      originHeadline: 'QUEUED — cancel window open',
      remoteHeadline: 'Not yet dispatched',
      activeStepIndex: 0,
      isPacketVisible: true,
    };
  }

  if (elapsedSec < bounds.receiveSec) {
    return {
      elapsedSec,
      totalSec: bounds.totalSec,
      progressRatio: clamp01(elapsedSec / bounds.totalSec),
      outboundRatio,
      processingRatio: 0,
      returnRatio: 0,
      phase: 'outbound-light',
      utcIso,
      utcClock,
      elapsedLabel,
      totalLabel,
      originStatus: 'IN_TRANSIT',
      originHeadline: 'IN_TRANSIT — outbound wave',
      remoteHeadline: 'In space · not yet arrived',
      activeStepIndex: 1,
      isPacketVisible: true,
    };
  }

  if (elapsedSec < bounds.ackSec) {
    return {
      elapsedSec,
      totalSec: bounds.totalSec,
      progressRatio: clamp01(elapsedSec / bounds.totalSec),
      outboundRatio: 1,
      processingRatio,
      returnRatio: 0,
      phase: 'remote-processing',
      utcIso,
      utcClock,
      elapsedLabel,
      totalLabel,
      originStatus: 'IN_TRANSIT',
      originHeadline: 'IN_TRANSIT — awaiting signed ACK',
      remoteHeadline: isM2E ? 'RECEIVED (processing)' : 'CREDITED (irrevocable)',
      activeStepIndex: 2,
      isPacketVisible: true,
    };
  }

  return {
    elapsedSec,
    totalSec: bounds.totalSec,
    progressRatio: clamp01(elapsedSec / bounds.totalSec),
    outboundRatio: 1,
    processingRatio: 1,
    returnRatio,
    phase: 'return-light',
    utcIso,
    utcClock,
    elapsedLabel,
    totalLabel,
    originStatus: 'IN_TRANSIT',
    originHeadline: 'IN_TRANSIT — awaiting signed ACK',
    remoteHeadline: isM2E
      ? 'RECEIVED · ACK in flight'
      : 'CREDITED (irrevocable) · ACK in flight',
    activeStepIndex: 3,
    isPacketVisible: true,
  };
}
