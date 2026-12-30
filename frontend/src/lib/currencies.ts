export type CurrencyCode = 'UNI' | 'USD' | 'GBP';

export interface CurrencyMeta {
  code: CurrencyCode;
  name: string;
  symbol: string;
  minorUnitDigits: 2;
  /** Indicative peg/rate to UNI (1 UNI = 1.00 USD; seed 1 GBP = 1.27 USD) expressed as 8dp string */
  indicativeToUniRate: string;
  label: string;
}

export const CURRENCIES: Record<CurrencyCode, CurrencyMeta> = {
  UNI: {
    code: 'UNI',
    name: 'Universal Credit',
    symbol: '',
    minorUnitDigits: 2,
    indicativeToUniRate: '1.00000000',
    label: 'Universal Credit (UNI)',
  },
  USD: {
    code: 'USD',
    name: 'US Dollar',
    symbol: '$',
    minorUnitDigits: 2,
    indicativeToUniRate: '1.00000000',
    label: 'Earth USD (USD)',
  },
  GBP: {
    code: 'GBP',
    name: 'British Pound',
    symbol: '£',
    minorUnitDigits: 2,
    indicativeToUniRate: '1.27000000',
    label: 'British Pound (GBP)',
  },
};

export const CURRENCY_LIST: CurrencyMeta[] = [CURRENCIES.UNI, CURRENCIES.USD, CURRENCIES.GBP];
