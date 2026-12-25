import { describe, expect, it } from 'vitest';
import type { ErrorCode } from '../types/banking';
import {
  BREAK_RECOVERY_GUIDANCE,
  ERROR_COPY_MAP,
  evaluateDispatchGuard,
  formatErrorMessage,
  getVisibleTrackerStatus,
  transitionTransferState,
  type TransferMachineState,
} from './transferState';

const ALL_16_ERROR_CODES: readonly ErrorCode[] = [
  'VALIDATION_FAILED',
  'UNAUTHORIZED',
  'TOKEN_REUSE_DETECTED',
  'ACCOUNT_LOCKED',
  'FORBIDDEN',
  'NOT_FOUND',
  'IDEMPOTENCY_CONFLICT',
  'IDEMPOTENCY_IN_PROGRESS',
  'ILLEGAL_STATE_TRANSITION',
  'INSUFFICIENT_FUNDS',
  'QUOTE_EXPIRED',
  'KYC_REQUIRED',
  'LIMIT_EXCEEDED',
  'RATE_LIMITED',
  'DEPENDENCY_UNAVAILABLE',
  'INTERNAL_ERROR',
];

function makeInitial(overrides: Partial<TransferMachineState> = {}): TransferMachineState {
  return {
    status: 'INITIATED',
    direction: 'EARTH_TO_MARS',
    ackArrivedOnOrigin: false,
    attempts: 0,
    maxAttempts: 2,
    reversalOf: null,
    lastError: null,
    lastRecoveryCode: null,
    breakDetected: null,
    ...overrides,
  };
}

describe('transferState (state machine, CoP guard & 16 ErrorResponse codes)', () => {
  it('maps all exact 16 OpenAPI error codes with en-GB copy and polite only on IDEMPOTENCY_IN_PROGRESS', () => {
    expect(Object.keys(ERROR_COPY_MAP).sort()).toEqual([...ALL_16_ERROR_CODES].sort());

    for (const code of ALL_16_ERROR_CODES) {
      const entry = ERROR_COPY_MAP[code];
      expect(entry.code).toBe(code);
      expect(entry.templateEnGb.length).toBeGreaterThan(10);
      expect(entry.ariaLive).toBe(code === 'IDEMPOTENCY_IN_PROGRESS' ? 'polite' : 'assertive');
    }

    expect(formatErrorMessage('ACCOUNT_LOCKED', { retryAfterSeconds: 45 })).toContain('45');
    expect(formatErrorMessage('INSUFFICIENT_FUNDS', { shortfallAmount: '12.50' })).toContain(
      'MRS 12.50',
    );
    expect(formatErrorMessage('RATE_LIMITED', { retryAfterSeconds: 10 })).toContain('10s');
    expect(formatErrorMessage('INTERNAL_ERROR', { traceId: 'abc-123' })).toContain('abc-123');
    expect(ERROR_COPY_MAP.IDEMPOTENCY_IN_PROGRESS.preserveIdempotencyKey).toBe(true);
    expect(ERROR_COPY_MAP.IDEMPOTENCY_CONFLICT.preserveIdempotencyKey).toBe(false);
    expect(ERROR_COPY_MAP.DEPENDENCY_UNAVAILABLE.preserveIdempotencyKey).toBe(true);
  });

  it('hard-locks dispatch on CoP NO_MATCH unless explicit override boolean is strictly true', () => {
    const blockedDefault = evaluateDispatchGuard({ payeeMatchStatus: 'NO_MATCH' });
    expect(blockedDefault.allowed).toBe(false);
    if (!blockedDefault.allowed) {
      expect(blockedDefault.reason).toBe('COP_NO_MATCH_LOCKED');
    }

    const blockedFalse = evaluateDispatchGuard({
      payeeMatchStatus: 'NO_MATCH',
      explicitNoMatchOverride: false,
    });
    expect(blockedFalse.allowed).toBe(false);

    const allowedWithOverride = evaluateDispatchGuard({
      payeeMatchStatus: 'NO_MATCH',
      explicitNoMatchOverride: true,
    });
    expect(allowedWithOverride.allowed).toBe(true);
    if (allowedWithOverride.allowed) {
      expect(allowedWithOverride.warning).toContain('NO_MATCH override');
    }

    expect(evaluateDispatchGuard({ payeeMatchStatus: 'PARTIAL_MATCH' }).allowed).toBe(false);
    expect(
      evaluateDispatchGuard({ payeeMatchStatus: 'PARTIAL_MATCH', explicitPartialMatchAck: true })
        .allowed,
    ).toBe(true);
    expect(evaluateDispatchGuard({ payeeMatchStatus: 'UNAVAILABLE' }).allowed).toBe(false);
    expect(
      evaluateDispatchGuard({
        payeeMatchStatus: 'UNAVAILABLE',
        explicitUnavailableOverride: true,
      }).allowed,
    ).toBe(true);
    expect(evaluateDispatchGuard({ payeeMatchStatus: 'EXACT_MATCH' }).allowed).toBe(true);
  });

  it('surfaces QUOTE_EXPIRED, INSUFFICIENT_FUNDS, 409, 423, and 503 recovery states', () => {
    const expired = evaluateDispatchGuard({ payeeMatchStatus: 'EXACT_MATCH', quoteExpired: true });
    expect(expired.allowed).toBe(false);
    if (!expired.allowed) {
      expect(expired.errorCode).toBe('QUOTE_EXPIRED');
    }

    const lowFunds = evaluateDispatchGuard({
      payeeMatchStatus: 'EXACT_MATCH',
      availableMinor: 10_000n,
      requiredMinor: 15_150n,
    });
    expect(lowFunds.allowed).toBe(false);
    if (!lowFunds.allowed) {
      expect(lowFunds.errorCode).toBe('INSUFFICIENT_FUNDS');
      expect(lowFunds.message).toContain('MRS 51.50');
    }

    for (const code of [
      'IDEMPOTENCY_CONFLICT',
      'IDEMPOTENCY_IN_PROGRESS',
      'ILLEGAL_STATE_TRANSITION',
      'ACCOUNT_LOCKED',
      'DEPENDENCY_UNAVAILABLE',
    ] as const) {
      const fault = evaluateDispatchGuard({
        payeeMatchStatus: 'EXACT_MATCH',
        httpFault: { code, retryAfterSeconds: 30, traceId: 't-1' },
      });
      expect(fault.allowed).toBe(false);
      if (!fault.allowed) {
        expect(fault.errorCode).toBe(code);
        expect(fault.recovery?.code).toBe(code);
      }
    }
  });

  it('enforces lifecycle, four-eyes DLQ retry, causality, and BREAK_DETECTED recovery', () => {
    let state = makeInitial();
    const q = transitionTransferState(state, { type: 'QUEUE_FOR_EARTH' });
    expect(q.ok).toBe(true);
    if (!q.ok) return;
    state = q.state;

    // Cancel allowed while QUEUED_FOR_EARTH; OTHER requires free text.
    const badCancel = transitionTransferState(state, { type: 'CANCEL', reasonCode: 'OTHER' });
    expect(badCancel.ok).toBe(false);

    const d = transitionTransferState(state, { type: 'DISPATCH' });
    expect(d.ok).toBe(true);
    if (!d.ok) return;
    state = d.state;

    // Cancel forbidden once dispatched.
    const lateCancel = transitionTransferState(state, {
      type: 'CANCEL',
      reasonCode: 'CHANGED_MIND',
    });
    expect(lateCancel.ok).toBe(false);
    if (!lateCancel.ok) expect(lateCancel.errorCode).toBe('ILLEGAL_STATE_TRANSITION');

    // Receiver commit must remain hidden from origin tracker until ACK arrives.
    const r = transitionTransferState(state, { type: 'RECEIVER_COMMIT' });
    expect(r.ok).toBe(true);
    if (!r.ok) return;
    state = r.state;
    expect(getVisibleTrackerStatus(state.status, state.ackArrivedOnOrigin)).toBe('IN_TRANSIT');

    // DEAD_LETTER blocks SETTLE_ON_ACK.
    const dl = transitionTransferState(state, { type: 'DEAD_LETTER', reason: 'ACK dropped' });
    expect(dl.ok).toBe(true);
    if (!dl.ok) return;
    state = dl.state;
    const illegalSettle = transitionTransferState(state, { type: 'SETTLE_ON_ACK' });
    expect(illegalSettle.ok).toBe(false);

    // Same maker & checker rejected by four-eyes guard.
    const selfApprove = transitionTransferState(state, {
      type: 'APPROVE_DLQ_RETRY',
      approvalId: 'apr-1',
      makerId: 'ops-1',
      checkerId: 'ops-1',
    });
    expect(selfApprove.ok).toBe(false);
    if (!selfApprove.ok) expect(selfApprove.errorCode).toBe('FORBIDDEN');

    const fourEyes = transitionTransferState(state, {
      type: 'APPROVE_DLQ_RETRY',
      approvalId: 'apr-1',
      makerId: 'ops-1',
      checkerId: 'ops-2',
    });
    expect(fourEyes.ok).toBe(true);
    if (!fourEyes.ok) return;
    expect(fourEyes.state.status).toBe('QUEUED_FOR_EARTH');

    // Reconciliation BREAK_DETECTED recovery metadata.
    const brk = transitionTransferState(fourEyes.state, {
      type: 'DETECT_BREAK',
      taxonomy: 'MISSING_LEG',
    });
    expect(brk.ok).toBe(true);
    if (brk.ok) {
      expect(brk.state.breakDetected).toBe('MISSING_LEG');
      expect(BREAK_RECOVERY_GUIDANCE.MISSING_LEG.slaHours).toBe(4);
      expect(BREAK_RECOVERY_GUIDANCE.MISSING_LEG.pauseTreasurySweeps).toBe(true);
    }
  });
});
