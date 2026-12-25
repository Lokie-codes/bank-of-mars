import { describe, expect, it } from 'vitest';
import {
  CURRENCIES,
  MRS_TO_USD_RATE,
  NON_BREAKING_SPACE,
  SEED_GBP_TO_USD_RATE,
  calculateFxQuote,
  calculateSourceForTargetMrs,
  divRoundHalfEven,
  formatMoney,
  formatMoneySpeech,
  formatMoneyWithA11y,
  parseMajorToMinor,
  parseRateToScaled,
} from './currency';

describe('currency (MRS / Ares BigInt-safe arithmetic)', () => {
  it('declares MRS as non-ISO 4217 Ares with subunit cent and 1:1 USD peg', () => {
    expect(CURRENCIES.MRS.isIso4217).toBe(false);
    expect(CURRENCIES.MRS.name).toBe('Ares');
    expect(CURRENCIES.MRS.subunit).toBe('cent');
    expect(MRS_TO_USD_RATE).toBe('1.00000000');
    expect(SEED_GBP_TO_USD_RATE).toBe('1.27000000');
  });

  it('formats MRS using non-breaking space and accessible Ares speech text', () => {
    expect(formatMoney(15_000n)).toBe(`MRS${NON_BREAKING_SPACE}150.00`);
    expect(formatMoney(123_456_789n, 'MRS')).toBe(`MRS${NON_BREAKING_SPACE}1,234,567.89`);
    expect(formatMoney(-5_050n, 'MRS')).toBe(`-MRS${NON_BREAKING_SPACE}50.50`);
    expect(formatMoney(11_811n, 'GBP')).toBe(`GBP${NON_BREAKING_SPACE}118.11`);

    expect(formatMoneySpeech(15_000n, 'MRS')).toBe('150.00 Ares');
    expect(formatMoneySpeech(-15_000n, 'MRS')).toBe('minus 150.00 Ares');
    expect(formatMoneySpeech(100n, 'GBP')).toBe('1.00 pound sterling');
    expect(formatMoneySpeech(200n, 'GBP')).toBe('2.00 pounds sterling');

    expect(formatMoneyWithA11y(15_000n, 'MRS')).toEqual({
      text: 'MRS\u00A0150.00',
      ariaLabel: '150.00 Ares',
    });
  });

  it('handles huge BigInt minor units without floating-point precision loss', () => {
    const huge = 90_071_992_547_409_931n;
    expect(formatMoney(huge, 'MRS')).toBe(`MRS${NON_BREAKING_SPACE}900,719,925,474,099.31`);
    expect(() => formatMoney(Number.MAX_SAFE_INTEGER + 1)).toThrow(RangeError);
  });

  it('uses banker’s rounding (half-to-even) for sub-cent FX conversion', () => {
    expect(divRoundHalfEven(5n, 2n)).toBe(2n);
    expect(divRoundHalfEven(7n, 2n)).toBe(4n);
    expect(divRoundHalfEven(-5n, 2n)).toBe(-2n);
    expect(divRoundHalfEven(-7n, 2n)).toBe(-4n);
  });

  it('calculates explicit GBP -> USD -> MRS FX quote (never 1:1 GBP)', () => {
    const quote = calculateFxQuote({
      direction: 'EARTH_TO_MARS',
      sourceCurrency: 'GBP',
      targetCurrency: 'MRS',
      amountMinor: 10_000n, // GBP 100.00
      feeMinor: 150n,
    });

    expect(quote.settlementMinor).toBe(12_700n); // MRS 127.00
    expect(quote.effectiveFxRate).toBe('1.27000000');
    expect(quote.fxBreakdown).toEqual([
      {
        leg: 'GBP_USD',
        rate: '1.27000000',
        inCurrency: 'GBP',
        inMinor: 10_000,
        outCurrency: 'USD',
        outMinor: 12_700,
      },
      {
        leg: 'USD_MRS',
        rate: '1.00000000',
        inCurrency: 'USD',
        inMinor: 12_700,
        outCurrency: 'MRS',
        outMinor: 12_700,
      },
    ]);
  });

  it('computes exact GBP source funding for target MRS 150.00', () => {
    const res = calculateSourceForTargetMrs(15_000n, 'GBP');
    expect(res.sourceMinor).toBe(11_811n); // GBP 118.11 * 1.27 = 149.9997 -> USD/MRS 150.00
    expect(res.usdMinor).toBe(15_000n);
    expect(res.targetMrsMinor).toBe(15_000n);
    expect(res.fxBreakdown.map((l) => l.leg)).toEqual(['GBP_USD', 'USD_MRS']);
  });

  it('parses major decimal strings and rejects invalid rates', () => {
    expect(parseMajorToMinor('150.00')).toBe(15_000n);
    expect(parseMajorToMinor('1,234.5')).toBe(123_450n);
    expect(parseMajorToMinor('-0.00')).toBe(0n);
    expect(parseRateToScaled('1.27')).toBe(127_000_000n);
    expect(() => parseRateToScaled('0')).toThrow(RangeError);
    expect(() => parseRateToScaled('1.123456789')).toThrow(RangeError);
  });
});
