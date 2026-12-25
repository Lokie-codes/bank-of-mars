/**
 * BigInt-safe minor-unit currency arithmetic, formatting, speech text,
 * and explicit FX quote calculations for Bank of Mars.
 *
 * Verified reference constants (`docs/adr/ADR-001-currency-mrs.md` & `docs/db/schema.sql`):
 *  - `MRS` (Ares) is an explicitly **non-ISO 4217 private ticker**.
 *  - Subunit: **cent** (`1 MRS = 100 cents`).
 *  - Peg: **1 MRS = 1.00 USD** (currency board).
 *  - Seed FX: **1 GBP = 1.27 USD** (`0.78740157` USD -> GBP). Never 1:1 GBP.
 *  - Rounding: banker's rounding (half-to-even) to minor unit (`OPERATIONS_AND_ECONOMICS.md` §5.1).
 *  - Text display: `"MRS\u00A0150.00"` (non-breaking space); speech text: `"150.00 Ares"`.
 */

import type { Currency, ProposedFxBreakdownLeg, TransferDirection } from '../types/banking';

export const NON_BREAKING_SPACE = '\u00A0';

/** Fixed-point FX rate scale (`NUMERIC(18,8)` -> `10^8`). */
export const FX_DECIMALS = 8;
export const FX_SCALE = 100_000_000n;

/** Peg & seeded exchange rates matching `docs/db/schema.sql`. */
export const MRS_TO_USD_RATE = '1.00000000';
export const USD_TO_MRS_RATE = '1.00000000';
export const SEED_GBP_TO_USD_RATE = '1.27000000';
export const SEED_USD_TO_GBP_RATE = '0.78740157';

export interface CurrencyMetadata {
  readonly code: Currency;
  readonly name: string;
  readonly pluralName: string;
  readonly subunit: string;
  readonly subunitPlural: string;
  readonly minorUnits: 2;
  readonly isIso4217: boolean;
  readonly displayPrefix: string;
  readonly speechUnitSingular: string;
  readonly speechUnitPlural: string;
}

export const CURRENCIES: Readonly<Record<Currency, CurrencyMetadata>> = {
  MRS: {
    code: 'MRS',
    name: 'Ares',
    pluralName: 'Ares',
    subunit: 'cent',
    subunitPlural: 'cents',
    minorUnits: 2,
    isIso4217: false,
    displayPrefix: 'MRS',
    speechUnitSingular: 'Ares',
    speechUnitPlural: 'Ares',
  },
  USD: {
    code: 'USD',
    name: 'US Dollar',
    pluralName: 'US Dollars',
    subunit: 'cent',
    subunitPlural: 'cents',
    minorUnits: 2,
    isIso4217: true,
    displayPrefix: 'USD',
    speechUnitSingular: 'US dollar',
    speechUnitPlural: 'US dollars',
  },
  GBP: {
    code: 'GBP',
    name: 'Pound Sterling',
    pluralName: 'Pounds Sterling',
    subunit: 'penny',
    subunitPlural: 'pence',
    minorUnits: 2,
    isIso4217: true,
    displayPrefix: 'GBP',
    speechUnitSingular: 'pound sterling',
    speechUnitPlural: 'pounds sterling',
  },
};

const STRICT_RATE_RE = /^(?:0|[1-9]\d*)(?:\.(\d{1,8}))?$/;
const STRICT_MAJOR_AMOUNT_RE = /^(-)?(?:0|[1-9]\d*)(?:\.(\d{1,2}))?$/;

/** Convert a safe integer `number` or `bigint` minor unit amount into `bigint`. */
export function toMinorBigInt(amountMinor: bigint | number): bigint {
  if (typeof amountMinor === 'bigint') {
    return amountMinor;
  }
  if (!Number.isSafeInteger(amountMinor)) {
    throw new RangeError(
      `Minor-unit amount must be a safe integer or bigint (received ${amountMinor}).`,
    );
  }
  return BigInt(amountMinor);
}

/** Convert a `bigint` minor unit amount back into a JSON-safe `number` (`int64` safe range). */
export function toSafeJsonMinor(amountMinor: bigint): number {
  const n = Number(amountMinor);
  if (!Number.isSafeInteger(n)) {
    throw new RangeError(
      `Amount ${amountMinor.toString()} exceeds JS safe integer range for JSON number serialization.`,
    );
  }
  return n;
}

/** Parse a positive decimal FX rate string (up to 8 decimals) into scaled `bigint` (`× 10^8`). */
export function parseRateToScaled(rate: string): bigint {
  const trimmed = rate.trim();
  const match = STRICT_RATE_RE.exec(trimmed);
  if (!match) {
    throw new RangeError(`Invalid FX rate format (expected positive decimal, max 8 dp): "${rate}"`);
  }
  const [intPart = '0', fracPart = ''] = trimmed.split('.');
  const scaled = BigInt(intPart) * FX_SCALE + BigInt(fracPart.padEnd(FX_DECIMALS, '0'));
  if (scaled <= 0n) {
    throw new RangeError(`FX rate must be strictly positive: "${rate}"`);
  }
  return scaled;
}

/** Format a scaled `bigint` (`× 10^8`) back to a canonical 8-decimal string (`^[0-9]+\.[0-9]{8}$`). */
export function formatScaledRate(scaled: bigint): string {
  if (scaled < 0n) {
    throw new RangeError('FX rate cannot be negative.');
  }
  const intPart = scaled / FX_SCALE;
  const fracPart = (scaled % FX_SCALE).toString().padStart(FX_DECIMALS, '0');
  return `${intPart.toString()}.${fracPart}`;
}

/**
 * Integer division with banker's rounding (round half to even).
 * Used for FX conversion to minor units per `OPERATIONS_AND_ECONOMICS.md` §5.1.
 */
export function divRoundHalfEven(numerator: bigint, denominator: bigint): bigint {
  if (denominator <= 0n) {
    throw new RangeError('Denominator must be strictly positive.');
  }
  const sign = numerator < 0n ? -1n : 1n;
  const absNum = numerator < 0n ? -numerator : numerator;
  const quotient = absNum / denominator;
  const remainder = absNum % denominator;
  const doubled = remainder * 2n;

  if (doubled > denominator) {
    return sign * (quotient + 1n);
  }
  if (doubled === denominator && quotient % 2n === 1n) {
    return sign * (quotient + 1n);
  }
  return sign * quotient;
}

/** Apply an 8-decimal FX rate string to integer minor units using banker's rounding. */
export function applyFxRate(
  amountMinor: bigint | number,
  rate: string,
): { resultMinor: bigint; roundingDustScaled: bigint } {
  const minor = toMinorBigInt(amountMinor);
  const scaledRate = parseRateToScaled(rate);
  const exactScaled = minor * scaledRate;
  const resultMinor = divRoundHalfEven(exactScaled, FX_SCALE);
  const roundingDustScaled = exactScaled - resultMinor * FX_SCALE;
  return { resultMinor, roundingDustScaled };
}

/** Invert an amount across an 8-decimal FX rate (`amountMinor / rate`) using banker's rounding. */
export function divideByFxRate(amountMinor: bigint | number, rate: string): bigint {
  const minor = toMinorBigInt(amountMinor);
  const scaledRate = parseRateToScaled(rate);
  return divRoundHalfEven(minor * FX_SCALE, scaledRate);
}

/** Parse a human-entered decimal string (e.g. `"150.00"` or `"150"`) to minor units (`15000n`). */
export function parseMajorToMinor(input: string): bigint {
  const cleaned = input.replace(/,/g, '').trim();
  const match = STRICT_MAJOR_AMOUNT_RE.exec(cleaned);
  if (!match) {
    throw new RangeError(`Invalid monetary amount: "${input}"`);
  }
  const negative = cleaned.startsWith('-');
  const unsigned = negative ? cleaned.slice(1) : cleaned;
  const [intPart = '0', fracPart = ''] = unsigned.split('.');
  const minor = BigInt(intPart) * 100n + BigInt(fracPart.padEnd(2, '0'));
  return negative && minor !== 0n ? -minor : minor;
}

function formatGroupedMinor(absMinor: bigint): string {
  const major = absMinor / 100n;
  const cents = (absMinor % 100n).toString().padStart(2, '0');
  const majorStr = major.toString().replace(/\B(?=(\d{3})+(?!\d))/g, ',');
  return `${majorStr}.${cents}`;
}

/**
 * Canonical ASCII-safe formatted money string using a non-breaking space:
 *  - `formatMoney(15000n)` -> `"MRS\u00A0150.00"`
 *  - `formatMoney(15000n, 'GBP')` -> `"GBP\u00A0150.00"`
 *  - `formatMoney(-5050n, 'MRS')` -> `"-MRS\u00A050.50"`
 */
export function formatMoney(amountMinor: bigint | number, currency: Currency = 'MRS'): string {
  const meta = CURRENCIES[currency];
  const minor = toMinorBigInt(amountMinor);
  const sign = minor < 0n ? '-' : '';
  const absMinor = minor < 0n ? -minor : minor;
  return `${sign}${meta.displayPrefix}${NON_BREAKING_SPACE}${formatGroupedMinor(absMinor)}`;
}

/**
 * Screen-reader speech string so `MRS` is never announced as `"Mrs."`:
 *  - `formatMoneySpeech(15000n, 'MRS')` -> `"150.00 Ares"`
 *  - `formatMoneySpeech(-15000n, 'MRS')` -> `"minus 150.00 Ares"`
 */
export function formatMoneySpeech(
  amountMinor: bigint | number,
  currency: Currency = 'MRS',
): string {
  const meta = CURRENCIES[currency];
  const minor = toMinorBigInt(amountMinor);
  const absMinor = minor < 0n ? -minor : minor;
  const formatted = formatGroupedMinor(absMinor);
  const unit = absMinor === 100n ? meta.speechUnitSingular : meta.speechUnitPlural;
  return minor < 0n ? `minus ${formatted} ${unit}` : `${formatted} ${unit}`;
}

/** Convenience helper pairing visible ASCII text with accessible `aria-label`. */
export function formatMoneyWithA11y(
  amountMinor: bigint | number,
  currency: Currency = 'MRS',
): { readonly text: string; readonly ariaLabel: string } {
  return {
    text: formatMoney(amountMinor, currency),
    ariaLabel: formatMoneySpeech(amountMinor, currency),
  };
}

export interface FxQuoteInput {
  readonly direction: TransferDirection;
  readonly sourceCurrency: Currency;
  readonly targetCurrency: Currency;
  readonly amountMinor: bigint | number;
  readonly feeMinor?: bigint | number;
  readonly gbpToUsdRate?: string;
  readonly usdToGbpRate?: string;
}

export interface FxQuoteCalculation {
  readonly direction: TransferDirection;
  readonly sourceCurrency: Currency;
  readonly targetCurrency: Currency;
  readonly amountMinor: bigint;
  readonly feeMinor: bigint;
  readonly netConvertibleMinor: bigint;
  readonly settlementMinor: bigint;
  /** Effective 8-decimal rate from `sourceCurrency` to `targetCurrency`. */
  readonly effectiveFxRate: string;
  /** Explicit leg breakdown (`GBP -> USD -> MRS`, `MRS -> USD -> GBP`, etc.). */
  readonly fxBreakdown: ProposedFxBreakdownLeg[];
  /** Accumulated rounding dust in scaled units (`× 10^-8` minor units). */
  readonly totalRoundingDustScaled: bigint;
}

/**
 * Explicit FX quote calculator enforcing the `GBP -> USD -> MRS` two-leg peg path
 * (`1 MRS = 1.00 USD`, seed `1 GBP = 1.27 USD`). Never converts GBP 1:1 to MRS.
 */
export function calculateFxQuote(input: FxQuoteInput): FxQuoteCalculation {
  const amountMinor = toMinorBigInt(input.amountMinor);
  const feeMinor = toMinorBigInt(input.feeMinor ?? 0n);
  if (amountMinor <= 0n) {
    throw new RangeError('Transfer amount must be strictly positive.');
  }
  if (feeMinor < 0n) {
    throw new RangeError('Fee cannot be negative.');
  }

  const gbpToUsdRate = input.gbpToUsdRate ?? SEED_GBP_TO_USD_RATE;
  const usdToGbpRate = input.usdToGbpRate ?? SEED_USD_TO_GBP_RATE;
  const legs: ProposedFxBreakdownLeg[] = [];
  let totalDust = 0n;
  let currentMinor = amountMinor;
  let effectiveFxRate = '1.00000000';

  const { sourceCurrency, targetCurrency } = input;

  if (sourceCurrency === targetCurrency) {
    effectiveFxRate = '1.00000000';
  } else if (sourceCurrency === 'GBP' && targetCurrency === 'USD') {
    const leg1 = applyFxRate(currentMinor, gbpToUsdRate);
    legs.push({
      leg: 'GBP_USD',
      rate: gbpToUsdRate,
      inCurrency: 'GBP',
      inMinor: toSafeJsonMinor(currentMinor),
      outCurrency: 'USD',
      outMinor: toSafeJsonMinor(leg1.resultMinor),
    });
    currentMinor = leg1.resultMinor;
    totalDust += leg1.roundingDustScaled;
    effectiveFxRate = gbpToUsdRate;
  } else if (sourceCurrency === 'GBP' && targetCurrency === 'MRS') {
    const leg1 = applyFxRate(currentMinor, gbpToUsdRate);
    legs.push({
      leg: 'GBP_USD',
      rate: gbpToUsdRate,
      inCurrency: 'GBP',
      inMinor: toSafeJsonMinor(currentMinor),
      outCurrency: 'USD',
      outMinor: toSafeJsonMinor(leg1.resultMinor),
    });
    const leg2 = applyFxRate(leg1.resultMinor, USD_TO_MRS_RATE);
    legs.push({
      leg: 'USD_MRS',
      rate: USD_TO_MRS_RATE,
      inCurrency: 'USD',
      inMinor: toSafeJsonMinor(leg1.resultMinor),
      outCurrency: 'MRS',
      outMinor: toSafeJsonMinor(leg2.resultMinor),
    });
    currentMinor = leg2.resultMinor;
    totalDust += leg1.roundingDustScaled + leg2.roundingDustScaled;
    effectiveFxRate = formatScaledRate(
      divRoundHalfEven(parseRateToScaled(gbpToUsdRate) * parseRateToScaled(USD_TO_MRS_RATE), FX_SCALE),
    );
  } else if (sourceCurrency === 'USD' && targetCurrency === 'MRS') {
    const leg = applyFxRate(currentMinor, USD_TO_MRS_RATE);
    legs.push({
      leg: 'USD_MRS',
      rate: USD_TO_MRS_RATE,
      inCurrency: 'USD',
      inMinor: toSafeJsonMinor(currentMinor),
      outCurrency: 'MRS',
      outMinor: toSafeJsonMinor(leg.resultMinor),
    });
    currentMinor = leg.resultMinor;
    totalDust += leg.roundingDustScaled;
    effectiveFxRate = USD_TO_MRS_RATE;
  } else if (sourceCurrency === 'MRS' && targetCurrency === 'USD') {
    const leg = applyFxRate(currentMinor, MRS_TO_USD_RATE);
    legs.push({
      leg: 'MRS_USD',
      rate: MRS_TO_USD_RATE,
      inCurrency: 'MRS',
      inMinor: toSafeJsonMinor(currentMinor),
      outCurrency: 'USD',
      outMinor: toSafeJsonMinor(leg.resultMinor),
    });
    currentMinor = leg.resultMinor;
    totalDust += leg.roundingDustScaled;
    effectiveFxRate = MRS_TO_USD_RATE;
  } else if (sourceCurrency === 'MRS' && targetCurrency === 'GBP') {
    const leg1 = applyFxRate(currentMinor, MRS_TO_USD_RATE);
    legs.push({
      leg: 'MRS_USD',
      rate: MRS_TO_USD_RATE,
      inCurrency: 'MRS',
      inMinor: toSafeJsonMinor(currentMinor),
      outCurrency: 'USD',
      outMinor: toSafeJsonMinor(leg1.resultMinor),
    });
    const leg2 = applyFxRate(leg1.resultMinor, usdToGbpRate);
    legs.push({
      leg: 'USD_GBP',
      rate: usdToGbpRate,
      inCurrency: 'USD',
      inMinor: toSafeJsonMinor(leg1.resultMinor),
      outCurrency: 'GBP',
      outMinor: toSafeJsonMinor(leg2.resultMinor),
    });
    currentMinor = leg2.resultMinor;
    totalDust += leg1.roundingDustScaled + leg2.roundingDustScaled;
    effectiveFxRate = formatScaledRate(
      divRoundHalfEven(parseRateToScaled(MRS_TO_USD_RATE) * parseRateToScaled(usdToGbpRate), FX_SCALE),
    );
  } else if (sourceCurrency === 'USD' && targetCurrency === 'GBP') {
    const leg = applyFxRate(currentMinor, usdToGbpRate);
    legs.push({
      leg: 'USD_GBP',
      rate: usdToGbpRate,
      inCurrency: 'USD',
      inMinor: toSafeJsonMinor(currentMinor),
      outCurrency: 'GBP',
      outMinor: toSafeJsonMinor(leg.resultMinor),
    });
    currentMinor = leg.resultMinor;
    totalDust += leg.roundingDustScaled;
    effectiveFxRate = usdToGbpRate;
  } else {
    throw new RangeError(`Unsupported FX pair: ${sourceCurrency} -> ${targetCurrency}`);
  }

  return {
    direction: input.direction,
    sourceCurrency,
    targetCurrency,
    amountMinor,
    feeMinor,
    netConvertibleMinor: amountMinor,
    settlementMinor: currentMinor,
    effectiveFxRate,
    fxBreakdown: legs,
    totalRoundingDustScaled: totalDust,
  };
}

/**
 * Given a desired exact target in `MRS` (e.g. Mum sends `MRS 150.00` to Maya),
 * compute the exact source funding amount in `GBP`, `USD`, or `MRS`.
 */
export function calculateSourceForTargetMrs(
  targetMrsMinor: bigint | number,
  sourceCurrency: Currency,
  gbpToUsdRate: string = SEED_GBP_TO_USD_RATE,
): {
  readonly sourceCurrency: Currency;
  readonly sourceMinor: bigint;
  readonly usdMinor: bigint;
  readonly targetMrsMinor: bigint;
  readonly fxBreakdown: ProposedFxBreakdownLeg[];
} {
  const mrs = toMinorBigInt(targetMrsMinor);
  if (mrs <= 0n) {
    throw new RangeError('Target MRS amount must be strictly positive.');
  }

  if (sourceCurrency === 'MRS') {
    return { sourceCurrency, sourceMinor: mrs, usdMinor: mrs, targetMrsMinor: mrs, fxBreakdown: [] };
  }

  if (sourceCurrency === 'USD') {
    return {
      sourceCurrency,
      sourceMinor: mrs,
      usdMinor: mrs,
      targetMrsMinor: mrs,
      fxBreakdown: [
        {
          leg: 'USD_MRS',
          rate: USD_TO_MRS_RATE,
          inCurrency: 'USD',
          inMinor: toSafeJsonMinor(mrs),
          outCurrency: 'MRS',
          outMinor: toSafeJsonMinor(mrs),
        },
      ],
    };
  }

  const gbpMinor = divideByFxRate(mrs, gbpToUsdRate);
  return {
    sourceCurrency: 'GBP',
    sourceMinor: gbpMinor,
    usdMinor: mrs,
    targetMrsMinor: mrs,
    fxBreakdown: [
      {
        leg: 'GBP_USD',
        rate: gbpToUsdRate,
        inCurrency: 'GBP',
        inMinor: toSafeJsonMinor(gbpMinor),
        outCurrency: 'USD',
        outMinor: toSafeJsonMinor(mrs),
      },
      {
        leg: 'USD_MRS',
        rate: USD_TO_MRS_RATE,
        inCurrency: 'USD',
        inMinor: toSafeJsonMinor(mrs),
        outCurrency: 'MRS',
        outMinor: toSafeJsonMinor(mrs),
      },
    ],
  };
}
