import { describe, expect, it } from 'vitest';
import { IdempotencyTracker } from '../idempotency';

describe('IdempotencyTracker', () => {
  it('reuses the exact same UUID for identical retry payloads', () => {
    const tracker = new IdempotencyTracker();
    const k1 = tracker.keyFor({ amountMinor: 250000, to: 'abc' });
    const k2 = tracker.keyFor({ amountMinor: 250000, to: 'abc' });
    expect(k1).toBe(k2);
    expect(k1).toMatch(/^[0-9a-f-]{36}$/i);
  });

  it('rotates UUID when payload changes or after explicit reset', () => {
    const tracker = new IdempotencyTracker();
    const k1 = tracker.keyFor({ amountMinor: 250000 });
    const k2 = tracker.keyFor({ amountMinor: 260000 });
    expect(k2).not.toBe(k1);

    tracker.reset();
    const k3 = tracker.keyFor({ amountMinor: 260000 });
    expect(k3).not.toBe(k2);
  });
});
