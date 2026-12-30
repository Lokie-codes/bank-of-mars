export interface IdempotencyEntry {
  fingerprint: string;
  key: string;
}

function generateUuid(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  // Fallback for non-secure dev environments
  return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (c) => {
    const r = (Math.random() * 16) | 0;
    const v = c === 'x' ? r : (r & 0x3) | 0x8;
    return v.toString(16);
  });
}

/**
 * Returns a stable UUID Idempotency-Key for a canonical payload fingerprint.
 * Reuses the exact same key on retry of an identical user intent; rotates when
 * the payload changes or after explicit reset on terminal response.
 */
export class IdempotencyTracker {
  private current: IdempotencyEntry | null = null;

  keyFor(payload: unknown): string {
    const fingerprint = JSON.stringify(payload);
    if (this.current && this.current.fingerprint === fingerprint) {
      return this.current.key;
    }
    const next: IdempotencyEntry = { fingerprint, key: generateUuid() };
    this.current = next;
    return next.key;
  }

  reset(): void {
    this.current = null;
  }

  getActiveKey(): string | null {
    return this.current?.key ?? null;
  }
}
