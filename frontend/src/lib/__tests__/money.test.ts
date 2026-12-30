import { describe, expect, it } from 'vitest';
import {
  convertMinorIndicative,
  formatFxRate,
  formatMinor,
  formatMinorInput,
  minorToApiNumber,
  parseToMinor,
  sumAccountsInMrsIndicative,
  toMinorBigInt,
} from '../money';

describe('money utilities (exact bigint minor units)', () => {
  it('parses decimal inputs cleanly without float error', () => {
    expect(parseToMinor('0.01')).toBe(1n);
    expect(parseToMinor('2,500.00')).toBe(250_000n);
    expect(parseToMinor('42.5')).toBe(4_250n);
    expect(parseToMinor('19.99')).toBe(1_999n);
    expect(parseToMinor('0.10')).toBe(10n);
    expect(parseToMinor('  00042.5  ')).toBe(4_250n);
    expect(parseToMinor('10.')).toBe(1_000n);
    expect(parseToMinor('0')).toBe(0n);
    expect(parseToMinor('999999999999999999.99')).toBe(99_999_999_999_999_999_999n);
  });

  it('rejects invalid, negative, and >2dp inputs', () => {
    expect(parseToMinor('')).toBeNull();
    expect(parseToMinor('   ')).toBeNull();
    expect(parseToMinor('-5.00')).toBeNull();
    expect(parseToMinor('+5.00')).toBeNull();
    expect(parseToMinor('1.234')).toBeNull();
    expect(parseToMinor('1.2.3')).toBeNull();
    expect(parseToMinor('1e5')).toBeNull();
    expect(parseToMinor('NaN')).toBeNull();
    expect(parseToMinor('Infinity')).toBeNull();
    expect(parseToMinor('abc')).toBeNull();
  });

  it('converts safe minor-unit inputs to bigint and rejects unsafe numbers', () => {
    expect(toMinorBigInt(0)).toBe(0n);
    expect(toMinorBigInt(Number.MAX_SAFE_INTEGER)).toBe(BigInt(Number.MAX_SAFE_INTEGER));
    expect(toMinorBigInt(-Number.MAX_SAFE_INTEGER)).toBe(-BigInt(Number.MAX_SAFE_INTEGER));
    expect(toMinorBigInt(42n)).toBe(42n);
    expect(toMinorBigInt('-9007199254740993')).toBe(-9_007_199_254_740_993n);

    expect(() => toMinorBigInt(1.5)).toThrow(/Unsafe minor-unit integer/);
    expect(() => toMinorBigInt(Number.NaN)).toThrow(/Unsafe minor-unit integer/);
    expect(() => toMinorBigInt(Number.POSITIVE_INFINITY)).toThrow(/Unsafe minor-unit integer/);
    expect(() => toMinorBigInt(Number.MAX_SAFE_INTEGER + 1)).toThrow(/Unsafe minor-unit integer/);
    expect(() => toMinorBigInt(-(Number.MAX_SAFE_INTEGER + 1))).toThrow(/Unsafe minor-unit integer/);
  });

  it('guards minorToApiNumber at MAX_SAFE_INTEGER boundaries', () => {
    const maxSafe = BigInt(Number.MAX_SAFE_INTEGER);
    expect(minorToApiNumber(maxSafe)).toBe(Number.MAX_SAFE_INTEGER);
    expect(minorToApiNumber(-maxSafe)).toBe(-Number.MAX_SAFE_INTEGER);
    expect(() => minorToApiNumber(maxSafe + 1n)).toThrow(/safe integer range/i);
    expect(() => minorToApiNumber(-maxSafe - 1n)).toThrow(/safe integer range/i);
  });

  it('formats minor units with exact grouping, signs, and symbols', () => {
    expect(formatMinor(9_245_018n, 'MRS')).toBe('92,450.18 MRS');
    expect(formatMinor(3_497_160n, 'USD', { showSymbol: true, showCode: false })).toBe('$34,971.60');
    expect(formatMinor(-41_250n, 'MRS')).toBe('-412.50 MRS');
    expect(formatMinor(684_000n, 'MRS', { showPlus: true })).toBe('+6,840.00 MRS');
    expect(formatMinor(0n, 'MRS', { showPlus: true })).toBe('0.00 MRS');
    expect(formatMinor(5n, 'GBP', { showSymbol: true })).toBe('£0.05 GBP');
  });

  it('formats editable minor-unit input values without grouping or symbols', () => {
    expect(formatMinorInput(0n)).toBe('0.00');
    expect(formatMinorInput(5n)).toBe('0.05');
    expect(formatMinorInput(-5n)).toBe('-0.05');
    expect(formatMinorInput(1_234_567n)).toBe('12345.67');
    expect(formatMinorInput(-1_234_567n)).toBe('-12345.67');
  });

  it('formats FX rate strings via pure string slicing', () => {
    expect(formatFxRate('1.27000000', 4)).toBe('1.2700');
    expect(formatFxRate('1.00000000', 4)).toBe('1.0000');
    expect(formatFxRate('1.2', 4)).toBe('1.2000');
    expect(formatFxRate('1.27000000', 0)).toBe('1');
    expect(formatFxRate('invalid', 4)).toBe('invalid');
  });

  it('converts GBP to MRS using exact HALF_EVEN banker rounding across ties and negatives', () => {
    expect(convertMinorIndicative(10_000n, '1.27000000')).toBe(12_700n);
    // Positive exact half ties round to nearest even integer
    expect(convertMinorIndicative(1n, '1.50000000')).toBe(2n);
    expect(convertMinorIndicative(2n, '1.25000000')).toBe(2n);
    expect(convertMinorIndicative(3n, '1.50000000')).toBe(4n);
    expect(convertMinorIndicative(5n, '1.50000000')).toBe(8n);
    // Negative exact half ties round symmetrically toward nearest even magnitude
    expect(convertMinorIndicative(-1n, '1.50000000')).toBe(-2n);
    expect(convertMinorIndicative(-2n, '1.25000000')).toBe(-2n);
    expect(convertMinorIndicative(-3n, '1.50000000')).toBe(-4n);
    expect(convertMinorIndicative(-5n, '1.50000000')).toBe(-8n);
    // Strict below/above half boundaries and zero / invalid rate fallback
    expect(convertMinorIndicative(1n, '1.4999')).toBe(1n);
    expect(convertMinorIndicative(1n, '1.5001')).toBe(2n);
    expect(convertMinorIndicative(-1n, '1.4999')).toBe(-1n);
    expect(convertMinorIndicative(-1n, '1.5001')).toBe(-2n);
    expect(convertMinorIndicative(0n, '1.27000000')).toBe(0n);
    expect(convertMinorIndicative(500n, 'bad-rate')).toBe(500n);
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
