/**
 * Race-free transfer state machine, Confirmation of Payee (`NO_MATCH`) guard,
 * causal visibility filter, reconciliation break recovery descriptors, and
 * complete 16-code `ErrorResponse.error.code` -> `en-GB` UI copy matrix.
 *
 * Verified sources:
 *  - `docs/adr/ADR-009-settlement-finality-and-dlq.md`
 *  - `docs/design/OPENAPI_UI_FEEDBACK.md` §3
 *  - `docs/api/openapi.yaml` lines 1152–1157
 *  - `docs/OPERATIONS_AND_ECONOMICS.md` §4 (`BREAK_DETECTED` SLAs)
 */

import type {
  BreakTaxonomy,
  CancelReasonCode,
  ErrorCode,
  PayeeMatchStatus,
  TransferDirection,
  TransferStatus,
} from '../types/banking';

export type AriaLiveMode = 'assertive' | 'polite';

export type ErrorRecoveryAction =
  | 'FOCUS_FIRST_INVALID_FIELD'
  | 'SIGN_IN_PRESERVE_DRAFT'
  | 'REAUTHENTICATE_WITH_AUDIT_NOTICE'
  | 'LOCKOUT_COUNTDOWN'
  | 'RETURN_TO_DASHBOARD'
  | 'CHECK_REFERENCE_OR_HOME'
  | 'START_FRESH_QUOTE'
  | 'POLL_WITH_SAME_IDEMPOTENCY_KEY'
  | 'OPEN_JOURNEY_TRACKER'
  | 'EDIT_AMOUNT'
  | 'REFRESH_QUOTE'
  | 'RESUME_VERIFICATION'
  | 'LOWER_AMOUNT'
  | 'RETRY_AFTER_COUNTDOWN'
  | 'RETRY_WITH_SAME_IDEMPOTENCY_KEY'
  | 'COPY_TRACE_ID';

export interface ErrorPresentation {
  readonly code: ErrorCode;
  readonly httpStatus: number | readonly number[];
  readonly ariaLive: AriaLiveMode;
  readonly templateEnGb: string;
  readonly primaryAction: ErrorRecoveryAction;
  readonly primaryActionLabel: string;
  readonly preserveIdempotencyKey: boolean;
}

/**
 * Complete 16 `ErrorResponse.error.code` -> `en-GB` UI copy & recovery matrix
 * verbatim aligned with `docs/design/OPENAPI_UI_FEEDBACK.md` §3.
 */
export const ERROR_COPY_MAP: Readonly<Record<ErrorCode, ErrorPresentation>> = {
  VALIDATION_FAILED: {
    code: 'VALIDATION_FAILED',
    httpStatus: 400,
    ariaLive: 'assertive',
    templateEnGb: 'Please check the highlighted fields before continuing.',
    primaryAction: 'FOCUS_FIRST_INVALID_FIELD',
    primaryActionLabel: 'Review fields',
    preserveIdempotencyKey: false,
  },
  UNAUTHORIZED: {
    code: 'UNAUTHORIZED',
    httpStatus: 401,
    ariaLive: 'assertive',
    templateEnGb: 'Your session has expired. Sign in again to continue.',
    primaryAction: 'SIGN_IN_PRESERVE_DRAFT',
    primaryActionLabel: 'Sign in',
    preserveIdempotencyKey: true,
  },
  TOKEN_REUSE_DETECTED: {
    code: 'TOKEN_REUSE_DETECTED',
    httpStatus: 401,
    ariaLive: 'assertive',
    templateEnGb: 'We closed this session for your security. No money moved.',
    primaryAction: 'REAUTHENTICATE_WITH_AUDIT_NOTICE',
    primaryActionLabel: 'Sign in again',
    preserveIdempotencyKey: false,
  },
  ACCOUNT_LOCKED: {
    code: 'ACCOUNT_LOCKED',
    httpStatus: 423,
    ariaLive: 'assertive',
    templateEnGb: 'Too many attempts. Account locked — try again in {Retry-After}.',
    primaryAction: 'LOCKOUT_COUNTDOWN',
    primaryActionLabel: 'Wait for unlock',
    preserveIdempotencyKey: false,
  },
  FORBIDDEN: {
    code: 'FORBIDDEN',
    httpStatus: 403,
    ariaLive: 'assertive',
    templateEnGb: 'You don’t have permission to view or change this resource.',
    primaryAction: 'RETURN_TO_DASHBOARD',
    primaryActionLabel: 'Return to dashboard',
    preserveIdempotencyKey: false,
  },
  NOT_FOUND: {
    code: 'NOT_FOUND',
    httpStatus: 404,
    ariaLive: 'assertive',
    templateEnGb: 'We couldn’t find that transfer or link. It may have expired.',
    primaryAction: 'CHECK_REFERENCE_OR_HOME',
    primaryActionLabel: 'Check reference',
    preserveIdempotencyKey: false,
  },
  IDEMPOTENCY_CONFLICT: {
    code: 'IDEMPOTENCY_CONFLICT',
    httpStatus: 409,
    ariaLive: 'assertive',
    templateEnGb: 'This request key was already used for a different transfer.',
    primaryAction: 'START_FRESH_QUOTE',
    primaryActionLabel: 'Start a fresh quote',
    preserveIdempotencyKey: false,
  },
  IDEMPOTENCY_IN_PROGRESS: {
    code: 'IDEMPOTENCY_IN_PROGRESS',
    httpStatus: 409,
    ariaLive: 'polite',
    templateEnGb: 'Still processing your previous click — checking status now.',
    primaryAction: 'POLL_WITH_SAME_IDEMPOTENCY_KEY',
    primaryActionLabel: 'Check status',
    preserveIdempotencyKey: true,
  },
  ILLEGAL_STATE_TRANSITION: {
    code: 'ILLEGAL_STATE_TRANSITION',
    httpStatus: 409,
    ariaLive: 'assertive',
    templateEnGb: 'This batch has already left Earth and can’t be cancelled.',
    primaryAction: 'OPEN_JOURNEY_TRACKER',
    primaryActionLabel: 'Open Journey Tracker',
    preserveIdempotencyKey: false,
  },
  INSUFFICIENT_FUNDS: {
    code: 'INSUFFICIENT_FUNDS',
    httpStatus: 422,
    ariaLive: 'assertive',
    templateEnGb: 'Short by MRS {delta}. Adjust the amount or pick another source.',
    primaryAction: 'EDIT_AMOUNT',
    primaryActionLabel: 'Edit amount',
    preserveIdempotencyKey: false,
  },
  QUOTE_EXPIRED: {
    code: 'QUOTE_EXPIRED',
    httpStatus: 422,
    ariaLive: 'assertive',
    templateEnGb: 'Your 5-minute quote expired. Rates or cut-off may have changed.',
    primaryAction: 'REFRESH_QUOTE',
    primaryActionLabel: 'Refresh quote',
    preserveIdempotencyKey: false,
  },
  KYC_REQUIRED: {
    code: 'KYC_REQUIRED',
    httpStatus: [403, 422],
    ariaLive: 'assertive',
    templateEnGb: 'Complete identity verification before opening accounts or sending.',
    primaryAction: 'RESUME_VERIFICATION',
    primaryActionLabel: 'Resume verification',
    preserveIdempotencyKey: false,
  },
  LIMIT_EXCEEDED: {
    code: 'LIMIT_EXCEEDED',
    httpStatus: 422,
    ariaLive: 'assertive',
    templateEnGb: 'This exceeds your per-sol sending limit.',
    primaryAction: 'LOWER_AMOUNT',
    primaryActionLabel: 'Lower amount',
    preserveIdempotencyKey: false,
  },
  RATE_LIMITED: {
    code: 'RATE_LIMITED',
    httpStatus: 429,
    ariaLive: 'assertive',
    templateEnGb: 'Too many requests. Please wait {Retry-After}s and retry.',
    primaryAction: 'RETRY_AFTER_COUNTDOWN',
    primaryActionLabel: 'Wait to retry',
    preserveIdempotencyKey: true,
  },
  DEPENDENCY_UNAVAILABLE: {
    code: 'DEPENDENCY_UNAVAILABLE',
    httpStatus: 503,
    ariaLive: 'assertive',
    templateEnGb: 'Safety hold active — writes paused to protect your balance.',
    primaryAction: 'RETRY_WITH_SAME_IDEMPOTENCY_KEY',
    primaryActionLabel: 'Retry safely',
    preserveIdempotencyKey: true,
  },
  INTERNAL_ERROR: {
    code: 'INTERNAL_ERROR',
    httpStatus: 500,
    ariaLive: 'assertive',
    templateEnGb: 'Something went wrong on our side. Quote reference {traceId}.',
    primaryAction: 'COPY_TRACE_ID',
    primaryActionLabel: 'Copy reference',
    preserveIdempotencyKey: false,
  },
};

export interface ErrorFormatContext {
  readonly retryAfterSeconds?: number;
  readonly shortfallAmount?: string;
  readonly traceId?: string;
}

/** Format an `ErrorCode` message with dynamic placeholders substituted cleanly. */
export function formatErrorMessage(code: ErrorCode, context: ErrorFormatContext = {}): string {
  let msg = ERROR_COPY_MAP[code].templateEnGb;
  if (context.retryAfterSeconds !== undefined) {
    msg = msg.replace('{Retry-After}', String(Math.max(0, Math.round(context.retryAfterSeconds))));
  }
  if (context.shortfallAmount !== undefined) {
    msg = msg.replace('{delta}', context.shortfallAmount);
  }
  if (context.traceId !== undefined) {
    msg = msg.replace('{traceId}', context.traceId);
  }
  return msg;
}

/** Reconciliation `BREAK_DETECTED` SLA & recovery specification (`OPERATIONS_AND_ECONOMICS.md` §4). */
export interface BreakRecoveryGuidance {
  readonly taxonomy: BreakTaxonomy;
  readonly slaHours: number;
  readonly severity: 'SEV_1';
  readonly pauseTreasurySweeps: true;
  readonly requiresFourEyesWriteOff: true;
  readonly summaryEnGb: string;
}

export const BREAK_RECOVERY_GUIDANCE: Readonly<Record<BreakTaxonomy, BreakRecoveryGuidance>> = {
  TIMING: {
    taxonomy: 'TIMING',
    slaHours: 2,
    severity: 'SEV_1',
    pauseTreasurySweeps: true,
    requiresFourEyesWriteOff: true,
    summaryEnGb: 'Timing mismatch between Mars clearing and Earth report. Re-check after next ACK window.',
  },
  FEE_VARIANCE: {
    taxonomy: 'FEE_VARIANCE',
    slaHours: 24,
    severity: 'SEV_1',
    pauseTreasurySweeps: true,
    requiresFourEyesWriteOff: true,
    summaryEnGb: 'Correspondent fee variance parked in SUSPENSE. Reconcile against invoice.',
  },
  FX_ROUNDING: {
    taxonomy: 'FX_ROUNDING',
    slaHours: 24,
    severity: 'SEV_1',
    pauseTreasurySweeps: true,
    requiresFourEyesWriteOff: true,
    summaryEnGb: 'Sub-cent FX rounding discrepancy. Post to FX_GAIN_LOSS once verified.',
  },
  DUPLICATE: {
    taxonomy: 'DUPLICATE',
    slaHours: 4,
    severity: 'SEV_1',
    pauseTreasurySweeps: true,
    requiresFourEyesWriteOff: true,
    summaryEnGb: 'Duplicate wire reference detected. Escalate and reverse duplicate with maker-checker.',
  },
  MISSING_LEG: {
    taxonomy: 'MISSING_LEG',
    slaHours: 4,
    severity: 'SEV_1',
    pauseTreasurySweeps: true,
    requiresFourEyesWriteOff: true,
    summaryEnGb: 'Expected counterparty leg missing. Treasury sweeps paused pending 4-hour escalation.',
  },
  UNKNOWN: {
    taxonomy: 'UNKNOWN',
    slaHours: 4,
    severity: 'SEV_1',
    pauseTreasurySweeps: true,
    requiresFourEyesWriteOff: true,
    summaryEnGb: 'Unclassified balance break parked in SUSPENSE. Escalate immediately.',
  },
};

export interface TransferGuardInput {
  readonly payeeMatchStatus: PayeeMatchStatus;
  /** Strictly boolean `true` required to arm or execute when `payeeMatchStatus === 'NO_MATCH'`. */
  readonly explicitNoMatchOverride?: boolean;
  /** Strictly boolean `true` required to arm or execute when `payeeMatchStatus === 'PARTIAL_MATCH'`. */
  readonly explicitPartialMatchAck?: boolean;
  /** Strictly boolean `true` required when CoP is `UNAVAILABLE` during moratorium. */
  readonly explicitUnavailableOverride?: boolean;
  readonly quoteExpired?: boolean;
  readonly availableMinor?: bigint;
  readonly requiredMinor?: bigint;
  readonly httpFault?: {
    readonly code: Extract<
      ErrorCode,
      | 'IDEMPOTENCY_CONFLICT'
      | 'IDEMPOTENCY_IN_PROGRESS'
      | 'ACCOUNT_LOCKED'
      | 'DEPENDENCY_UNAVAILABLE'
      | 'INSUFFICIENT_FUNDS'
      | 'QUOTE_EXPIRED'
      | 'ILLEGAL_STATE_TRANSITION'
    >;
    readonly retryAfterSeconds?: number;
    readonly traceId?: string;
  };
}

export type DispatchGuardResult =
  | { readonly allowed: true; readonly warning: string | null }
  | {
      readonly allowed: false;
      readonly reason:
        | 'COP_NO_MATCH_LOCKED'
        | 'COP_PARTIAL_ACK_REQUIRED'
        | 'COP_UNAVAILABLE_ACK_REQUIRED'
        | 'QUOTE_EXPIRED'
        | 'INSUFFICIENT_FUNDS'
        | 'HTTP_RECOVERY_STATE';
      readonly errorCode: ErrorCode | null;
      readonly message: string;
      readonly ariaLive: AriaLiveMode;
      readonly recovery: ErrorPresentation | null;
    };

/**
 * Confirmation of Payee (`NO_MATCH`) hard-lock & pre-dispatch guard.
 *
 * Guarantees internal Mars account IDs (which lack IBAN mod-97 check digits)
 * cannot be armed or executed on `NO_MATCH` without an explicit boolean override.
 */
export function evaluateDispatchGuard(input: TransferGuardInput): DispatchGuardResult {
  if (input.httpFault) {
    const presentation = ERROR_COPY_MAP[input.httpFault.code];
    return {
      allowed: false,
      reason: 'HTTP_RECOVERY_STATE',
      errorCode: input.httpFault.code,
      message: formatErrorMessage(input.httpFault.code, {
        retryAfterSeconds: input.httpFault.retryAfterSeconds,
        traceId: input.httpFault.traceId,
      }),
      ariaLive: presentation.ariaLive,
      recovery: presentation,
    };
  }

  if (input.quoteExpired === true) {
    const presentation = ERROR_COPY_MAP.QUOTE_EXPIRED;
    return {
      allowed: false,
      reason: 'QUOTE_EXPIRED',
      errorCode: 'QUOTE_EXPIRED',
      message: formatErrorMessage('QUOTE_EXPIRED'),
      ariaLive: presentation.ariaLive,
      recovery: presentation,
    };
  }

  if (
    input.availableMinor !== undefined &&
    input.requiredMinor !== undefined &&
    input.availableMinor < input.requiredMinor
  ) {
    const shortfall = input.requiredMinor - input.availableMinor;
    const major = (shortfall / 100n).toString();
    const cents = (shortfall % 100n).toString().padStart(2, '0');
    const presentation = ERROR_COPY_MAP.INSUFFICIENT_FUNDS;
    return {
      allowed: false,
      reason: 'INSUFFICIENT_FUNDS',
      errorCode: 'INSUFFICIENT_FUNDS',
      message: formatErrorMessage('INSUFFICIENT_FUNDS', { shortfallAmount: `${major}.${cents}` }),
      ariaLive: presentation.ariaLive,
      recovery: presentation,
    };
  }

  if (input.payeeMatchStatus === 'NO_MATCH' && input.explicitNoMatchOverride !== true) {
    return {
      allowed: false,
      reason: 'COP_NO_MATCH_LOCKED',
      errorCode: null,
      message:
        'Payee name does not match this internal Mars account ID. Dispatch is locked unless you explicitly override this warning.',
      ariaLive: 'assertive',
      recovery: null,
    };
  }

  if (input.payeeMatchStatus === 'PARTIAL_MATCH' && input.explicitPartialMatchAck !== true) {
    return {
      allowed: false,
      reason: 'COP_PARTIAL_ACK_REQUIRED',
      errorCode: null,
      message:
        'Payee name is only a partial match. Confirm the masked account hint before sending.',
      ariaLive: 'assertive',
      recovery: null,
    };
  }

  if (input.payeeMatchStatus === 'UNAVAILABLE' && input.explicitUnavailableOverride !== true) {
    return {
      allowed: false,
      reason: 'COP_UNAVAILABLE_ACK_REQUIRED',
      errorCode: null,
      message:
        'Confirmation of Payee is unavailable during the link outage. Explicitly confirm you want to proceed unverified.',
      ariaLive: 'assertive',
      recovery: null,
    };
  }

  const warning =
    input.payeeMatchStatus === 'NO_MATCH'
      ? 'Proceeding under explicit NO_MATCH override — double-check the internal Mars account ID.'
      : input.payeeMatchStatus === 'UNAVAILABLE'
        ? 'Proceeding while Confirmation of Payee is unavailable.'
        : null;

  return { allowed: true, warning };
}

/** Terminal absorbing states for automated workers (`ADR-009`). */
export const AUTOMATED_TERMINAL_STATES: ReadonlySet<TransferStatus> = new Set([
  'SETTLED',
  'CANCELLED',
  'FAILED',
  'REVERSED',
]);

/** States from which wave playback timers must NEVER overwrite progress. */
export const WAVE_BLOCKING_STATES: ReadonlySet<TransferStatus> = new Set([
  'DEAD_LETTER',
  'CANCELLED',
  'FAILED',
  'REVERSED',
  'SETTLED',
]);

export interface TransferMachineState {
  readonly status: TransferStatus;
  readonly direction: TransferDirection;
  readonly ackArrivedOnOrigin: boolean;
  readonly attempts: number;
  readonly maxAttempts: number;
  readonly reversalOf: string | null;
  readonly lastError: string | null;
  readonly lastRecoveryCode: ErrorCode | null;
  readonly breakDetected: BreakTaxonomy | null;
}

export type TransferEvent =
  | { readonly type: 'QUEUE_FOR_EARTH' }
  | { readonly type: 'SETTLE_LOCAL_M2M' }
  | { readonly type: 'DISPATCH' }
  | { readonly type: 'RECEIVER_COMMIT' }
  | { readonly type: 'RETRY'; readonly error: string }
  | { readonly type: 'SETTLE_ON_ACK' }
  | { readonly type: 'DEAD_LETTER'; readonly reason: string }
  | { readonly type: 'CANCEL'; readonly reasonCode: CancelReasonCode; readonly note?: string }
  | { readonly type: 'FAIL'; readonly reason: string }
  | {
      readonly type: 'APPROVE_DLQ_RETRY';
      readonly approvalId: string;
      readonly makerId: string;
      readonly checkerId: string;
    }
  | {
      readonly type: 'REVERSE';
      readonly reversalId: string;
      readonly actorRole: 'CUSTOMER' | 'OPS' | 'ADMIN' | 'AUDITOR';
      readonly checkerApproved: boolean;
    }
  | { readonly type: 'DETECT_BREAK'; readonly taxonomy: BreakTaxonomy }
  | { readonly type: 'CLEAR_BREAK' };

export type TransitionResult =
  | { readonly ok: true; readonly state: TransferMachineState }
  | {
      readonly ok: false;
      readonly errorCode: ErrorCode;
      readonly message: string;
      readonly recovery: ErrorPresentation;
    };

function reject(code: ErrorCode, customMessage?: string): TransitionResult {
  const recovery = ERROR_COPY_MAP[code];
  return {
    ok: false,
    errorCode: code,
    message: customMessage ?? formatErrorMessage(code),
    recovery,
  };
}

/**
 * Pure, race-free state transition function enforcing `ADR-009` finality,
 * cancel windows, four-eyes `DLQ_RETRY`, double-reversal guards, and break tracking.
 */
export function transitionTransferState(
  current: TransferMachineState,
  event: TransferEvent,
): TransitionResult {
  switch (event.type) {
    case 'QUEUE_FOR_EARTH':
      if (current.status !== 'INITIATED' || current.direction === 'MARS_TO_MARS') {
        return reject('ILLEGAL_STATE_TRANSITION', 'Only initiated cross-planet transfers can be queued.');
      }
      return { ok: true, state: { ...current, status: 'QUEUED_FOR_EARTH', lastRecoveryCode: null } };

    case 'SETTLE_LOCAL_M2M':
      if (current.status !== 'INITIATED' || current.direction !== 'MARS_TO_MARS') {
        return reject('ILLEGAL_STATE_TRANSITION', 'Only initiated local M2M transfers settle immediately.');
      }
      return {
        ok: true,
        state: { ...current, status: 'SETTLED', ackArrivedOnOrigin: true, lastRecoveryCode: null },
      };

    case 'DISPATCH':
      if (current.status !== 'QUEUED_FOR_EARTH' && current.status !== 'RETRYING') {
        return reject(
          'ILLEGAL_STATE_TRANSITION',
          `Cannot dispatch transfer from state ${current.status}.`,
        );
      }
      return {
        ok: true,
        state: {
          ...current,
          status: 'IN_TRANSIT',
          attempts: current.attempts + 1,
          lastRecoveryCode: null,
        },
      };

    case 'RECEIVER_COMMIT':
      if (current.status !== 'IN_TRANSIT') {
        return reject(
          'ILLEGAL_STATE_TRANSITION',
          `Receiver commit rejected from state ${current.status}.`,
        );
      }
      return {
        ok: true,
        state: { ...current, status: 'EARTH_RECEIVED', ackArrivedOnOrigin: false },
      };

    case 'RETRY':
      if (current.status !== 'IN_TRANSIT' && current.status !== 'RETRYING') {
        return reject(
          'ILLEGAL_STATE_TRANSITION',
          `Cannot retry transfer from state ${current.status}.`,
        );
      }
      if (current.attempts >= current.maxAttempts) {
        return {
          ok: true,
          state: {
            ...current,
            status: 'DEAD_LETTER',
            lastError: `Exhausted ${current.maxAttempts} attempts: ${event.error}`,
          },
        };
      }
      return {
        ok: true,
        state: { ...current, status: 'RETRYING', lastError: event.error },
      };

    case 'SETTLE_ON_ACK':
      if (current.status !== 'EARTH_RECEIVED' && current.status !== 'IN_TRANSIT') {
        return reject(
          'ILLEGAL_STATE_TRANSITION',
          `Cannot settle on ACK from state ${current.status} (DEAD_LETTER/CANCELLED cannot be overwritten).`,
        );
      }
      return {
        ok: true,
        state: {
          ...current,
          status: 'SETTLED',
          ackArrivedOnOrigin: true,
          lastError: null,
          lastRecoveryCode: null,
        },
      };

    case 'DEAD_LETTER':
      if (
        current.status !== 'QUEUED_FOR_EARTH' &&
        current.status !== 'IN_TRANSIT' &&
        current.status !== 'RETRYING' &&
        current.status !== 'EARTH_RECEIVED'
      ) {
        return reject(
          'ILLEGAL_STATE_TRANSITION',
          `Cannot move transfer from terminal state ${current.status} to DEAD_LETTER.`,
        );
      }
      return {
        ok: true,
        state: {
          ...current,
          status: 'DEAD_LETTER',
          lastError: event.reason,
        },
      };

    case 'CANCEL':
      if (current.status !== 'QUEUED_FOR_EARTH') {
        return reject('ILLEGAL_STATE_TRANSITION');
      }
      if (event.reasonCode === 'OTHER' && (!event.note || event.note.trim().length === 0)) {
        return reject('VALIDATION_FAILED', 'Please provide a reason when selecting "Other".');
      }
      return {
        ok: true,
        state: { ...current, status: 'CANCELLED', lastRecoveryCode: null },
      };

    case 'FAIL':
      if (AUTOMATED_TERMINAL_STATES.has(current.status)) {
        return reject(
          'ILLEGAL_STATE_TRANSITION',
          `Cannot mark terminal state ${current.status} as FAILED.`,
        );
      }
      return { ok: true, state: { ...current, status: 'FAILED', lastError: event.reason } };

    case 'APPROVE_DLQ_RETRY':
      if (current.status !== 'DEAD_LETTER') {
        return reject('ILLEGAL_STATE_TRANSITION', 'DLQ retry applies only to DEAD_LETTER items.');
      }
      if (!event.approvalId.trim() || !event.makerId.trim() || !event.checkerId.trim()) {
        return reject('VALIDATION_FAILED', 'Four-eyes approval ID, maker ID, and checker ID are required.');
      }
      if (event.makerId === event.checkerId) {
        return reject('FORBIDDEN', 'Four-eyes rule violated: checker cannot be the same as maker.');
      }
      return {
        ok: true,
        state: {
          ...current,
          status: 'QUEUED_FOR_EARTH',
          attempts: 0,
          lastError: null,
        },
      };

    case 'REVERSE':
      if (event.actorRole !== 'OPS' && event.actorRole !== 'ADMIN') {
        return reject('FORBIDDEN');
      }
      if (current.status !== 'SETTLED') {
        return reject('ILLEGAL_STATE_TRANSITION', 'Only SETTLED transfers can be reversed.');
      }
      if (current.reversalOf !== null) {
        return reject('ILLEGAL_STATE_TRANSITION', 'Transfer has already been reversed.');
      }
      if (current.direction !== 'MARS_TO_MARS' && !event.checkerApproved) {
        return reject(
          'FORBIDDEN',
          'Cross-planet reversal after finality requires four-eyes checker approval.',
        );
      }
      return {
        ok: true,
        state: { ...current, status: 'REVERSED', reversalOf: event.reversalId },
      };

    case 'DETECT_BREAK':
      return { ok: true, state: { ...current, breakDetected: event.taxonomy } };

    case 'CLEAR_BREAK':
      return { ok: true, state: { ...current, breakDetected: null } };
  }
}

/**
 * Causal visibility filter: origin-planet tracker MUST NOT reveal counterparty
 * receipt before the signed return ACK physically arrives (`PRODUCT_DESIGN.md` §5.3).
 */
export function getVisibleTrackerStatus(
  internalStatus: TransferStatus,
  ackArrivedOnOrigin: boolean,
): TransferStatus {
  if (internalStatus === 'EARTH_RECEIVED' && !ackArrivedOnOrigin) {
    return 'IN_TRANSIT';
  }
  return internalStatus;
}
