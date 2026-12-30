import { CURRENCIES, type CurrencyCode } from './currencies';

const DECIMAL_INPUT_RE = /^(\d+)(?:\.(\d{0,2}))?$/;
const FX_RATE_RE = /^(\d+)\.(\d+)$/;

/**
 * Parse a user-entered decimal currency string (e.g. "2,500.00" or "42.5")
 * into exact bigint minor units. Never uses floating-point arithmetic.
 * Returns null if invalid, negative, or exceeds 2 decimal places.
 */
export function parseToMinor(raw: string): bigint | null {
  const cleaned = raw.trim().replaceAll(',', '');
  if (!cleaned) return null;
  const match = DECIMAL_INPUT_RE.exec(cleaned);
  if (!match) return null;
  const whole = match[1] ?? '0';
  const frac = (match[2] ?? '').padEnd(2, '0');
  try {
    return BigInt(whole) * 100n + BigInt(frac);
  } catch {
    return null;
  }
}

/**
 * Convert an int64 API minor-unit value (number or bigint) safely to bigint.
 */
export function toMinorBigInt(minor: number | bigint | string): bigint {
  if (typeof minor === 'bigint') return minor;
  if (typeof minor === 'string') return BigInt(minor);
  if (!Number.isInteger(minor) || !Number.isSafeInteger(minor)) {
    throw new Error(`Unsafe minor-unit integer: ${String(minor)}`);
  }
  return BigInt(minor);
}

/**
 * Add commas to a non-negative integer string using pure string grouping.
 */
function groupInteger(digits: string): string {
  return digits.replace(/\B(?=(\d{3})+(?!\d))/g, ',');
}

export interface FormatMinorOptions {
  /** Include currency ticker suffix (e.g. " UNI"). Default true. */
  showCode?: boolean;
  /** Prefix symbol for USD/GBP (e.g. "$"). Default false. */
  showSymbol?: boolean;
  /** Prefix "+" for positive values. Default false. */
  showPlus?: boolean;
}

/**
 * Format exact integer minor units into display text with 2 decimals.
 * Never uses floating-point division.
 */
export function formatMinor(
  minorInput: number | bigint | string,
  currency: CurrencyCode,
  options: FormatMinorOptions = {},
): string {
  const { showCode = true, showSymbol = false, showPlus = false } = options;
  const minor = toMinorBigInt(minorInput);
  const isNegative = minor < 0n;
  const abs = isNegative ? -minor : minor;
  const whole = abs / 100n;
  const frac = (abs % 100n).toString().padStart(2, '0');
  const sign = isNegative ? '-' : showPlus && abs > 0n ? '+' : '';
  const symbol = showSymbol ? CURRENCIES[currency].symbol : '';
  const codeSuffix = showCode ? ` ${currency}` : '';
  return `${sign}${symbol}${groupInteger(whole.toString())}.${frac}${codeSuffix}`;
}

/**
 * Format minor units for plain editable input value (no commas, no symbol).
 */
export function formatMinorInput(minorInput: number | bigint | string): string {
  const minor = toMinorBigInt(minorInput);
  const isNegative = minor < 0n;
  const abs = isNegative ? -minor : minor;
  const whole = abs / 100n;
  const frac = (abs % 100n).toString().padStart(2, '0');
  return `${isNegative ? '-' : ''}${whole.toString()}.${frac}`;
}

/**
 * Format a fixed-scale decimal FX rate string (e.g. "1.27000000") to desired decimals
 * using pure string slicing (no float rounding).
 */
export function formatFxRate(rate: string, decimals = 4): string {
  const match = FX_RATE_RE.exec(rate.trim());
  if (!match) return rate;
  const whole = match[1] ?? '0';
  const frac = (match[2] ?? '').padEnd(decimals, '0').slice(0, decimals);
  return decimals > 0 ? `${whole}.${frac}` : whole;
}

/**
 * Multiply exact integer minor units by a fixed decimal FX rate string using BigInt
 * with HALF_EVEN (banker's rounding) strictly for indicative display estimates.
 * Authoritative settlement amounts always come from the server quote endpoint.
 */
export function convertMinorIndicative(minorInput: number | bigint, rate: string): bigint {
  const minor = toMinorBigInt(minorInput);
  const match = FX_RATE_RE.exec(rate.trim());
  if (!match) return minor;
  const whole = match[1] ?? '0';
  const frac = match[2] ?? '';
  const scale = 10n ** BigInt(frac.length);
  const rateScaled = BigInt(`${whole}${frac}`);
  const product = minor * rateScaled;
  const absProduct = product < 0n ? -product : product;
  const quotient = absProduct / scale;
  const remainder = absProduct % scale;
  const twiceRem = remainder * 2n;
  let rounded = quotient;
  if (twiceRem > scale || (twiceRem === scale && quotient % 2n === 1n)) {
    rounded += 1n;
  }
  return product < 0n ? -rounded : rounded;
}

/**
 * Convert an UNI-equivalent bigint total across accounts strictly for display KPIs.
 */
export function sumAccountsInUniIndicative(
  accounts: ReadonlyArray<{ balanceMinor: number | bigint; currency: CurrencyCode }>,
): bigint {
  return accounts.reduce((acc, account) => {
    const rate = CURRENCIES[account.currency].indicativeToUniRate;
    return acc + convertMinorIndicative(account.balanceMinor, rate);
  }, 0n);
}

/**
 * Safe API boundary cast when submitting an int64 minor unit amount within JS safe integer range.
 */
export function minorToApiNumber(minor: bigint): number {
  const maxSafe = BigInt(Number.MAX_SAFE_INTEGER);
  if (minor > maxSafe || minor < -maxSafe) {
    throw new Error('Amount exceeds safe integer range');
  }
  return Number(minor);
}
