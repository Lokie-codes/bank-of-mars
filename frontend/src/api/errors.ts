import type { BomErrorCode, ErrorDetail, ErrorResponse } from './types';

const ERROR_COPY: Record<BomErrorCode, string> = {
  VALIDATION_FAILED: 'Please review the highlighted fields and try again.',
  UNAUTHORIZED: 'Your session is no longer valid. Please sign in again.',
  TOKEN_REUSE_DETECTED: 'Security notice: a superseded session token was reused. All sessions were revoked.',
  ACCOUNT_LOCKED: 'Too many failed sign-in attempts. This account is temporarily locked.',
  FORBIDDEN: 'You do not have permission to perform this action.',
  NOT_FOUND: 'The requested record could not be found.',
  IDEMPOTENCY_CONFLICT: 'A different transfer was already submitted with this idempotency key.',
  IDEMPOTENCY_IN_PROGRESS: 'This settlement request is currently being processed. Retrying safely.',
  ILLEGAL_STATE_TRANSITION: 'This transfer can no longer move into the requested state.',
  INSUFFICIENT_FUNDS: 'Available balance is insufficient to cover this transfer and relay fee.',
  QUOTE_EXPIRED: 'This FX rate lock expired. Request a fresh quote to continue.',
  KYC_REQUIRED: 'Active identity verification is required before opening a new account.',
  LIMIT_EXCEEDED: 'This transfer exceeds the maximum permitted amount.',
  RATE_LIMITED: 'Too many requests in a short window. Please wait before retrying.',
  DEPENDENCY_UNAVAILABLE: 'A core banking service is temporarily unreachable. Please retry shortly.',
  INTERNAL_ERROR: 'An unexpected error occurred on Mars Core. Quote the trace ID if contacting ops.',
};

export class BomApiError extends Error {
  readonly status: number;
  readonly code: BomErrorCode;
  readonly traceId?: string;
  readonly details: ErrorDetail[];
  readonly retryAfterSeconds: number | null;

  constructor(params: {
    status: number;
    code: BomErrorCode;
    message?: string;
    traceId?: string;
    details?: ErrorDetail[];
    retryAfterSeconds?: number | null;
  }) {
    const resolvedMessage = params.message?.trim() || ERROR_COPY[params.code] || 'Request failed.';
    super(resolvedMessage);
    this.name = 'BomApiError';
    this.status = params.status;
    this.code = params.code;
    this.traceId = params.traceId;
    this.details = params.details ?? [];
    this.retryAfterSeconds = params.retryAfterSeconds ?? null;
  }

  get userMessage(): string {
    return ERROR_COPY[this.code] || this.message;
  }
}

export function parseRetryAfter(headerValue: string | null): number | null {
  if (!headerValue) return null;
  const trimmed = headerValue.trim();
  if (/^\d+$/.test(trimmed)) {
    return Math.max(0, Number.parseInt(trimmed, 10));
  }
  const dateMs = Date.parse(trimmed);
  if (!Number.isNaN(dateMs)) {
    return Math.max(0, Math.ceil((dateMs - Date.now()) / 1000));
  }
  return null;
}

export function isErrorResponse(body: unknown): body is ErrorResponse {
  if (!body || typeof body !== 'object') return false;
  const err = (body as { error?: unknown }).error;
  return Boolean(err && typeof err === 'object' && typeof (err as { code?: unknown }).code === 'string');
}

export function getErrorCodeForStatus(status: number): BomErrorCode {
  if (status === 401) return 'UNAUTHORIZED';
  if (status === 403) return 'FORBIDDEN';
  if (status === 404) return 'NOT_FOUND';
  if (status === 409) return 'IDEMPOTENCY_CONFLICT';
  if (status === 423) return 'ACCOUNT_LOCKED';
  if (status === 429) return 'RATE_LIMITED';
  if (status === 503) return 'DEPENDENCY_UNAVAILABLE';
  return 'INTERNAL_ERROR';
}
