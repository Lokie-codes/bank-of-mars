export type CurrencyCode = 'MRS' | 'USD' | 'GBP';

export interface CurrencyMeta {
  code: CurrencyCode;
  name: string;
  symbol: string;
  minorUnitDigits: 2;
  /** Indicative peg/rate to MRS (1 MRS = 1.00 USD; seed 1 GBP = 1.27 USD) expressed as 8dp string */
  indicativeToMrsRate: string;
  label: string;
}

export const CURRENCIES: Record<CurrencyCode, CurrencyMeta> = {
  MRS: {
    code: 'MRS',
    name: 'Ares',
    symbol: '',
    minorUnitDigits: 2,
    indicativeToMrsRate: '1.00000000',
    label: 'Martian Ares (MRS)',
  },
  USD: {
    code: 'USD',
    name: 'US Dollar',
    symbol: '$',
    minorUnitDigits: 2,
    indicativeToMrsRate: '1.00000000',
    label: 'Earth USD (USD)',
  },
  GBP: {
    code: 'GBP',
    name: 'British Pound',
    symbol: '£',
    minorUnitDigits: 2,
    indicativeToMrsRate: '1.27000000',
    label: 'British Pound (GBP)',
  },
};

export const CURRENCY_LIST: CurrencyMeta[] = [CURRENCIES.MRS, CURRENCIES.USD, CURRENCIES.GBP];
