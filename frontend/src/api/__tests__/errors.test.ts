import { describe, expect, it } from 'vitest';
import { BomApiError, getErrorCodeForStatus, isErrorResponse, parseRetryAfter } from '../errors';

describe('API error utilities', () => {
  it('parses Retry-After integer seconds and clamps negatives', () => {
    expect(parseRetryAfter('45')).toBe(45);
    expect(parseRetryAfter('0')).toBe(0);
    expect(parseRetryAfter(null)).toBeNull();
    expect(parseRetryAfter('invalid')).toBeNull();
  });

  it('detects structured ErrorResponse payloads', () => {
    expect(isErrorResponse({ error: { code: 'INSUFFICIENT_FUNDS', message: 'Low balance' } })).toBe(true);
    expect(isErrorResponse({ message: 'nope' })).toBe(false);
    expect(isErrorResponse(null)).toBe(false);
  });

  it('maps HTTP statuses to canonical BomErrorCodes', () => {
    expect(getErrorCodeForStatus(401)).toBe('UNAUTHORIZED');
    expect(getErrorCodeForStatus(423)).toBe('ACCOUNT_LOCKED');
    expect(getErrorCodeForStatus(429)).toBe('RATE_LIMITED');
    expect(getErrorCodeForStatus(503)).toBe('DEPENDENCY_UNAVAILABLE');
  });

  it('preserves traceId and userMessage on BomApiError', () => {
    const err = new BomApiError({
      status: 422,
      code: 'QUOTE_EXPIRED',
      traceId: 'trace-xyz-123',
      retryAfterSeconds: 10,
    });
    expect(err.traceId).toBe('trace-xyz-123');
    expect(err.retryAfterSeconds).toBe(10);
    expect(err.userMessage).toMatch(/expired/i);
  });
});
