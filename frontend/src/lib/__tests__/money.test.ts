import { describe, expect, it } from 'vitest';
import {
  convertMinorIndicative,
  formatFxRate,
  formatMinor,
  parseToMinor,
  sumAccountsInMrsIndicative,
} from '../money';

describe('money utilities (exact bigint minor units)', () => {
  it('parses decimal inputs cleanly without float error', () => {
    expect(parseToMinor('0.01')).toBe(1n);
    expect(parseToMinor('2,500.00')).toBe(250_000n);
    expect(parseToMinor('42.5')).toBe(4_250n);
    expect(parseToMinor('19.99')).toBe(1_999n);
    expect(parseToMinor('0.10')).toBe(10n);
  });

  it('rejects invalid, negative, and >2dp inputs', () => {
    expect(parseToMinor('')).toBeNull();
    expect(parseToMinor('-5.00')).toBeNull();
    expect(parseToMinor('1.234')).toBeNull();
    expect(parseToMinor('abc')).toBeNull();
  });

  it('formats minor units with exact grouping, signs, and symbols', () => {
    expect(formatMinor(9_245_018n, 'MRS')).toBe('92,450.18 MRS');
    expect(formatMinor(3_497_160n, 'USD', { showSymbol: true, showCode: false })).toBe('$34,971.60');
    expect(formatMinor(-41_250n, 'MRS')).toBe('-412.50 MRS');
    expect(formatMinor(684_000n, 'MRS', { showPlus: true })).toBe('+6,840.00 MRS');
    expect(formatMinor(5n, 'GBP', { showSymbol: true })).toBe('£0.05 GBP');
  });

  it('formats FX rate strings via pure string slicing', () => {
    expect(formatFxRate('1.27000000', 4)).toBe('1.2700');
    expect(formatFxRate('1.00000000', 4)).toBe('1.0000');
  });

  it('converts GBP to MRS using exact HALF_EVEN banker rounding', () => {
    expect(convertMinorIndicative(10_000n, '1.27000000')).toBe(12_700n);
    // 1 * 1.5 = 1.5 -> banker's rounds to even (2)
    expect(convertMinorIndicative(1n, '1.50000000')).toBe(2n);
    // 2 * 1.25 = 2.5 -> banker's rounds to even (2)
    expect(convertMinorIndicative(2n, '1.25000000')).toBe(2n);
  });

  it('sums multi-currency accounts in MRS without floating-point drift', () => {
    const total = sumAccountsInMrsIndicative([
      { balanceMinor: 10, currency: 'MRS' },
      { balanceMinor: 20, currency: 'USD' },
      { balanceMinor: 1000, currency: 'GBP' },
    ]);
    expect(total).toBe(1_300n);
  });
});
