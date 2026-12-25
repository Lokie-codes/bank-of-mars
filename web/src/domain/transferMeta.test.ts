import { describe, expect, it } from 'vitest';
import { createScenarioSnapshot } from './scenario';
import {
  buildActiveTransferMeta,
  buildHashPath,
  buildSharedClearingSnapshot,
  getScenarioCutoffReference,
  parseHashRoute,
} from './transferMeta';

describe('transferMeta (corridors, shared clearing, hash routing)', () => {
  it('parses and builds hash routes including /track/:shareToken', () => {
    expect(parseHashRoute('')).toEqual({ route: 'journey', shareToken: null });
    expect(parseHashRoute('#/')).toEqual({ route: 'journey', shareToken: null });
    expect(parseHashRoute('#/send')).toEqual({ route: 'send', shareToken: null });
    expect(parseHashRoute('#/status')).toEqual({ route: 'status', shareToken: null });
    expect(parseHashRoute('#/architecture')).toEqual({ route: 'architecture', shareToken: null });
    expect(parseHashRoute('#/track/demo-share-54382')).toEqual({
      route: 'track',
      shareToken: 'demo-share-54382',
    });
    expect(buildHashPath('track', 'demo-share-54382')).toBe('#/track/demo-share-54382');
  });

  it('builds consistent E2M, M2E, and M2M metadata without leaking Gale/Maya onto M2E', () => {
    const clear = createScenarioSnapshot('clear2026');

    const e2m = buildActiveTransferMeta({
      snapshot: clear,
      direction: 'EARTH_TO_MARS',
      amountMrsMinor: 15_000n,
    });
    expect(e2m.sourceFormatted).toContain('GBP\u00A0118.11');
    expect(e2m.sourceFormatted).toContain('GBP\u00A0119.29');
    expect(e2m.sourceFormatted).toContain('MRS\u00A01.50 fee');

    const m2e = buildActiveTransferMeta({
      snapshot: clear,
      direction: 'MARS_TO_EARTH',
      amountMrsMinor: 15_000n,
      recipientName: 'Maya’s mum',
      recipientLocation: 'Solihull, UK',
      recipientAccountNumber: 'GB-****-1234',
    });
    expect(m2e.payoutGbpMinor).toBe(11_811n);
    expect(m2e.totalDebitFormatted).toBe('MRS\u00A0151.50');
    expect(m2e.bridgeFormatted).toContain('0.78740157');
    expect(m2e.ctaLabel).toBe('Send to Solihull');

    const conj = createScenarioSnapshot('conj2028');
    const m2m = buildActiveTransferMeta({
      snapshot: conj,
      direction: 'MARS_TO_MARS',
      amountMrsMinor: 5_000n,
      recipientName: 'Maya Patel',
      recipientLocation: 'Gale Crater, Mars',
      recipientAccountNumber: 'MRS-GALE-0001-000007',
    });
    expect(m2m.feeMrsMinor).toBe(0n);
    expect(m2m.timelineSteps.length).toBe(2);
    expect(m2m.ctaLabel).toBe('Send local transfer');
  });

  it('keeps gross clearing non-negative and updates cert suffix + DLQ on BREAK_DETECTED', () => {
    const clear = createScenarioSnapshot('clear2026');
    const e2mBreak = buildSharedClearingSnapshot({
      snapshot: clear,
      activeDirection: 'EARTH_TO_MARS',
      breakDetected: true,
      deadLetterCount: 1,
    });
    expect(e2mBreak.breakClearingAccount).toBe('EARTH_CLEARING_IN');
    expect(e2mBreak.clearingOutMinor).toBe(45_000n);
    expect(e2mBreak.clearingInMinor).toBe(12_500n);
    expect(e2mBreak.suspenseMinor).toBe(2_500n);
    expect(e2mBreak.dlqDepth).toBe(1);
    expect(e2mBreak.openBreakCount).toBe(1);
    expect(e2mBreak.certificateHash).toContain('-break-detected');

    const conj = createScenarioSnapshot('conj2028');
    const conjBreak = buildSharedClearingSnapshot({
      snapshot: conj,
      activeDirection: 'MARS_TO_EARTH',
      breakDetected: true,
      deadLetterCount: 0,
    });
    expect(conjBreak.breakClearingAccount).toBe('EARTH_CLEARING_OUT');
    expect(conjBreak.clearingOutMinor).toBe(124_497_500n);
    expect(conjBreak.suspenseNotToScale).toBe(true);
    expect(conjBreak.certificateHash).not.toContain('-clean');
    expect(conjBreak.certificateHash).not.toContain('-in-flight-only');
  });

  it('derives cut-off reference dynamically from active scenario (never 25 Dec 2026 on conj2028)', () => {
    const conj = createScenarioSnapshot('conj2028');
    const ref = getScenarioCutoffReference(conj);
    expect(ref.dateLabel).toContain('2028');
    expect(ref.dateLabel).not.toContain('2026');
    expect(ref.postMsd).toBe(ref.preMsd + 1);
  });
});
