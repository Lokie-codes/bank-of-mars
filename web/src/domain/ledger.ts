/**
 * Double-entry journal leg generator & balance-sheet invariants (`ADR-004`).
 *
 * Powers the expandable "Engineering / Ledger X-Ray" layer with verified
 * balanced postings (`ΣDR = ΣCR` per `(journalId, currency)`, `>= 2` legs).
 *
 * Strictly preserves gross clearing separation:
 *  - `EARTH_CLEARING_OUT` (M2E pending)
 *  - `EARTH_CLEARING_IN`  (E2M pending)
 * NEVER netted on balance sheets or reconciliation summaries.
 */

import type {
  AccountClass,
  Currency,
  EarthCorrespondentAccountType,
  LedgerSide,
  LedgerSourceType,
  MarsAccountType,
  NormalSide,
} from '../types/banking';
import { toMinorBigInt } from './currency';

export interface AccountDefinition<TType extends string> {
  readonly accountNumber: string;
  readonly type: TType;
  readonly accountClass: AccountClass;
  readonly normalSide: NormalSide;
  readonly currency: Currency;
  readonly allowNegative: boolean;
  readonly roleSummary: string;
}

/** Mars Core Chart of Accounts aligned 1:1 with `docs/db/schema.sql`. */
export const MARS_SYSTEM_ACCOUNTS: Readonly<
  Record<Exclude<MarsAccountType, 'CHECKING' | 'SAVINGS'>, AccountDefinition<MarsAccountType>>
> = {
  RESERVE_USD: {
    accountNumber: 'MRS-SYS-RESERVE-USD',
    type: 'RESERVE_USD',
    accountClass: 'ASSET',
    normalSide: 'DEBIT',
    currency: 'USD',
    allowNegative: false,
    roleSummary: 'USD reserve asset claim held against custodian.',
  },
  RESERVE_GBP: {
    accountNumber: 'MRS-SYS-RESERVE-GBP',
    type: 'RESERVE_GBP',
    accountClass: 'ASSET',
    normalSide: 'DEBIT',
    currency: 'GBP',
    allowNegative: false,
    roleSummary: 'GBP reserve transit asset prior to USD conversion.',
  },
  RESERVE_BACKING_MRS: {
    accountNumber: 'MRS-SYS-RESERVE-BACK-MRS',
    type: 'RESERVE_BACKING_MRS',
    accountClass: 'ASSET',
    normalSide: 'DEBIT',
    currency: 'MRS',
    allowNegative: false,
    roleSummary: 'Currency-board MRS backing asset matched 1:1 to USD reserves.',
  },
  EARTH_NOSTRO_USD: {
    accountNumber: 'MRS-SYS-NOSTRO-USD',
    type: 'EARTH_NOSTRO_USD',
    accountClass: 'ASSET',
    normalSide: 'DEBIT',
    currency: 'USD',
    allowNegative: false,
    roleSummary: "Bank of Mars's vostro/nostro asset held at Earth correspondent.",
  },
  VAULT_CASH: {
    accountNumber: 'MRS-SYS-VAULT-CASH',
    type: 'VAULT_CASH',
    accountClass: 'ASSET',
    normalSide: 'DEBIT',
    currency: 'MRS',
    allowNegative: false,
    roleSummary: 'Phase 2 physical Mars cash asset.',
  },
  ISSUANCE: {
    accountNumber: 'MRS-SYS-ISSUANCE',
    type: 'ISSUANCE',
    accountClass: 'EQUITY',
    normalSide: 'CREDIT',
    currency: 'MRS',
    allowNegative: false,
    roleSummary: 'Currency-board contra issuance equity account.',
  },
  EQUITY: {
    accountNumber: 'MRS-SYS-EQUITY',
    type: 'EQUITY',
    accountClass: 'EQUITY',
    normalSide: 'CREDIT',
    currency: 'MRS',
    allowNegative: false,
    roleSummary: 'Core capital equity.',
  },
  EARTH_CLEARING_OUT: {
    accountNumber: 'MRS-SYS-EARTH-CLR-OUT',
    type: 'EARTH_CLEARING_OUT',
    accountClass: 'LIABILITY',
    normalSide: 'CREDIT',
    currency: 'MRS',
    allowNegative: false,
    roleSummary: 'Gross outbound Mars→Earth clearing (never netted with IN).',
  },
  EARTH_CLEARING_IN: {
    accountNumber: 'MRS-SYS-EARTH-CLR-IN',
    type: 'EARTH_CLEARING_IN',
    accountClass: 'LIABILITY',
    normalSide: 'CREDIT',
    currency: 'MRS',
    allowNegative: false,
    roleSummary: 'Gross inbound Earth→Mars clearing (never netted with OUT).',
  },
  CARD_CLEARING: {
    accountNumber: 'MRS-SYS-CARD-CLR',
    type: 'CARD_CLEARING',
    accountClass: 'LIABILITY',
    normalSide: 'CREDIT',
    currency: 'MRS',
    allowNegative: false,
    roleSummary: 'Phase 2 card network clearing liability.',
  },
  FEE_INCOME: {
    accountNumber: 'MRS-SYS-FEE-INCOME',
    type: 'FEE_INCOME',
    accountClass: 'REVENUE',
    normalSide: 'CREDIT',
    currency: 'MRS',
    allowNegative: false,
    roleSummary: 'Transparent flat interplanetary and service fee revenue.',
  },
  CORRESPONDENT_FEE_EXPENSE: {
    accountNumber: 'MRS-SYS-CORR-FEE-EXP',
    type: 'CORRESPONDENT_FEE_EXPENSE',
    accountClass: 'EXPENSE',
    normalSide: 'DEBIT',
    currency: 'USD',
    allowNegative: false,
    roleSummary: 'Non-refundable third-party Earth correspondent fees.',
  },
  BAD_DEBT: {
    accountNumber: 'MRS-SYS-BAD-DEBT',
    type: 'BAD_DEBT',
    accountClass: 'EXPENSE',
    normalSide: 'DEBIT',
    currency: 'MRS',
    allowNegative: false,
    roleSummary: 'Approved write-off expense (requires four-eyes approval).',
  },
  SUSPENSE: {
    accountNumber: 'MRS-SYS-SUSPENSE-MRS',
    type: 'SUSPENSE',
    accountClass: 'LIABILITY',
    normalSide: 'CREDIT',
    currency: 'MRS',
    allowNegative: true,
    roleSummary: 'Explicit owned suspense for reconciliation breaks.',
  },
  FX_GAIN_LOSS: {
    accountNumber: 'MRS-SYS-FX-GAIN-LOSS-MRS',
    type: 'FX_GAIN_LOSS',
    accountClass: 'REVENUE',
    normalSide: 'CREDIT',
    currency: 'MRS',
    allowNegative: true,
    roleSummary: "Banker's rounding dust and FX variance P&L.",
  },
};

/** Earth Correspondent Chart of Accounts aligned 1:1 with `docs/db/earth_correspondent.sql`. */
export const EARTH_SYSTEM_ACCOUNTS: Readonly<
  Record<EarthCorrespondentAccountType, AccountDefinition<EarthCorrespondentAccountType>>
> = {
  CUSTOMER_FUNDING: {
    accountNumber: 'EARTH-CUST-FUNDING',
    type: 'CUSTOMER_FUNDING',
    accountClass: 'LIABILITY',
    normalSide: 'CREDIT',
    currency: 'USD',
    allowNegative: true,
    roleSummary: 'External Earth customer funding / payout leg.',
  },
  BANK_OF_MARS_VOSTRO: {
    accountNumber: 'EARTH-BOM-VOSTRO-USD',
    type: 'BANK_OF_MARS_VOSTRO',
    accountClass: 'LIABILITY',
    normalSide: 'CREDIT',
    currency: 'USD',
    allowNegative: false,
    roleSummary: 'Correspondent USD liability held for Bank of Mars.',
  },
  CUSTODIAN_RESERVE_USD: {
    accountNumber: 'EARTH-CUST-RESERVE-USD',
    type: 'CUSTODIAN_RESERVE_USD',
    accountClass: 'ASSET',
    normalSide: 'DEBIT',
    currency: 'USD',
    allowNegative: false,
    roleSummary: 'Segregated custodian USD reserve backing 1:1 MRS peg.',
  },
  CUSTODIAN_RESERVE_GBP: {
    accountNumber: 'EARTH-CUST-RESERVE-GBP',
    type: 'CUSTODIAN_RESERVE_GBP',
    accountClass: 'ASSET',
    normalSide: 'DEBIT',
    currency: 'GBP',
    allowNegative: false,
    roleSummary: 'Segregated custodian GBP clearing reserve.',
  },
  MARS_CLEARING_OUT: {
    accountNumber: 'EARTH-MARS-CLR-OUT',
    type: 'MARS_CLEARING_OUT',
    accountClass: 'LIABILITY',
    normalSide: 'CREDIT',
    currency: 'MRS',
    allowNegative: false,
    roleSummary: 'Gross Earth→Mars outbound wire clearing.',
  },
  MARS_CLEARING_IN: {
    accountNumber: 'EARTH-MARS-CLR-IN',
    type: 'MARS_CLEARING_IN',
    accountClass: 'LIABILITY',
    normalSide: 'CREDIT',
    currency: 'MRS',
    allowNegative: false,
    roleSummary: 'Gross Mars→Earth inbound wire clearing.',
  },
  SUSPENSE: {
    accountNumber: 'EARTH-SUSPENSE-USD',
    type: 'SUSPENSE',
    accountClass: 'LIABILITY',
    normalSide: 'CREDIT',
    currency: 'USD',
    allowNegative: true,
    roleSummary: 'Earth correspondent reconciliation suspense.',
  },
  CORRESPONDENT_FEE_INCOME: {
    accountNumber: 'EARTH-CORR-FEE-INC',
    type: 'CORRESPONDENT_FEE_INCOME',
    accountClass: 'REVENUE',
    normalSide: 'CREDIT',
    currency: 'USD',
    allowNegative: false,
    roleSummary: 'Earth correspondent fee income.',
  },
  FX_POSITION: {
    accountNumber: 'EARTH-FX-POSITION',
    type: 'FX_POSITION',
    accountClass: 'ASSET',
    normalSide: 'DEBIT',
    currency: 'USD',
    allowNegative: true,
    roleSummary: 'Correspondent FX conversion position.',
  },
};

export type LedgerPlanet = 'MARS' | 'EARTH';

export interface JournalLeg {
  readonly accountNumber: string;
  readonly accountType: MarsAccountType | EarthCorrespondentAccountType;
  readonly accountClass: AccountClass;
  readonly normalSide: NormalSide;
  readonly side: LedgerSide;
  readonly amountMinor: bigint;
  readonly currency: Currency;
  readonly description: string;
}

export interface CurrencyBalanceCheck {
  readonly currency: Currency;
  readonly legCount: number;
  readonly totalDebitMinor: bigint;
  readonly totalCreditMinor: bigint;
  readonly balanced: boolean;
}

export interface JournalPosting {
  readonly journalId: string;
  readonly planet: LedgerPlanet;
  readonly sourceType: LedgerSourceType;
  readonly transferId: string | null;
  readonly reversalOf: string | null;
  readonly description: string;
  readonly msdValueDate: number;
  readonly earthValueDate: string;
  readonly legs: readonly JournalLeg[];
  readonly totalsByCurrency: readonly CurrencyBalanceCheck[];
}

export class UnbalancedJournalError extends Error {
  constructor(message: string) {
    super(message);
    this.name = 'UnbalancedJournalError';
  }
}

/**
 * Compute an account's normal-signed balance per ADR-004:
 *  - `DEBIT`-normal (`ASSET`, `EXPENSE`):     `Σ debits − Σ credits`
 *  - `CREDIT`-normal (`LIABILITY`, `EQUITY`, `REVENUE`): `Σ credits − Σ debits`
 */
export function computeAccountBalance(
  normalSide: NormalSide,
  legs: readonly Pick<JournalLeg, 'side' | 'amountMinor'>[],
): bigint {
  let debits = 0n;
  let credits = 0n;
  for (const leg of legs) {
    if (leg.side === 'DEBIT') {
      debits += leg.amountMinor;
    } else {
      credits += leg.amountMinor;
    }
  }
  return normalSide === 'DEBIT' ? debits - credits : credits - debits;
}

/**
 * Verify `trg_ledger_balanced` rules client-side:
 *  - Every leg has strictly positive `amountMinor > 0n`
 *  - Each currency inside the journal has `>= 2` legs
 *  - `Σ DEBIT === Σ CREDIT` per currency
 */
export function computeAndAssertJournalBalances(
  journalId: string,
  legs: readonly JournalLeg[],
): CurrencyBalanceCheck[] {
  if (legs.length < 2) {
    throw new UnbalancedJournalError(
      `Journal ${journalId} must contain at least 2 legs, received ${legs.length}.`,
    );
  }

  const map = new Map<Currency, { count: number; debit: bigint; credit: bigint }>();

  for (const leg of legs) {
    if (leg.amountMinor <= 0n) {
      throw new UnbalancedJournalError(
        `Journal ${journalId} leg on ${leg.accountNumber} has non-positive amount ${leg.amountMinor.toString()}.`,
      );
    }
    const bucket = map.get(leg.currency) ?? { count: 0, debit: 0n, credit: 0n };
    bucket.count += 1;
    if (leg.side === 'DEBIT') {
      bucket.debit += leg.amountMinor;
    } else {
      bucket.credit += leg.amountMinor;
    }
    map.set(leg.currency, bucket);
  }

  const checks: CurrencyBalanceCheck[] = [];
  for (const [currency, totals] of map.entries()) {
    if (totals.count < 2) {
      throw new UnbalancedJournalError(
        `Journal ${journalId} (${currency}) must have at least 2 legs, got ${totals.count}.`,
      );
    }
    if (totals.debit !== totals.credit) {
      throw new UnbalancedJournalError(
        `Unbalanced journal ${journalId} (${currency}): DR=${totals.debit.toString()} CR=${totals.credit.toString()}.`,
      );
    }
    checks.push({
      currency,
      legCount: totals.count,
      totalDebitMinor: totals.debit,
      totalCreditMinor: totals.credit,
      balanced: true,
    });
  }

  return checks;
}

export function assertBalancedJournal(journal: JournalPosting): void {
  computeAndAssertJournalBalances(journal.journalId, journal.legs);
}

function finalizeJournal(
  params: Omit<JournalPosting, 'totalsByCurrency'>,
): JournalPosting {
  const totalsByCurrency = computeAndAssertJournalBalances(params.journalId, params.legs);
  return { ...params, totalsByCurrency };
}

function customerLeg(
  accountNumber: string,
  side: LedgerSide,
  amountMinor: bigint,
  currency: Currency,
  description: string,
): JournalLeg {
  return {
    accountNumber,
    accountType: 'CHECKING',
    accountClass: 'LIABILITY',
    normalSide: 'CREDIT',
    side,
    amountMinor,
    currency,
    description,
  };
}

function marsSystemLeg(
  type: Exclude<MarsAccountType, 'CHECKING' | 'SAVINGS'>,
  side: LedgerSide,
  amountMinor: bigint,
  description: string,
  currencyOverride?: Currency,
): JournalLeg {
  const def = MARS_SYSTEM_ACCOUNTS[type];
  return {
    accountNumber: def.accountNumber,
    accountType: def.type,
    accountClass: def.accountClass,
    normalSide: def.normalSide,
    side,
    amountMinor,
    currency: currencyOverride ?? def.currency,
    description,
  };
}

function earthSystemLeg(
  type: EarthCorrespondentAccountType,
  side: LedgerSide,
  amountMinor: bigint,
  description: string,
  currencyOverride?: Currency,
): JournalLeg {
  const def = EARTH_SYSTEM_ACCOUNTS[type];
  return {
    accountNumber: def.accountNumber,
    accountType: def.type,
    accountClass: def.accountClass,
    normalSide: def.normalSide,
    side,
    amountMinor,
    currency: currencyOverride ?? def.currency,
    description,
  };
}

export interface JournalMeta {
  readonly journalId: string;
  readonly transferId?: string | null;
  readonly msdValueDate: number;
  readonly earthValueDate: string;
}

/** Instant Mars-to-Mars local transfer (`DR Sender CHECKING`, `CR Recipient CHECKING`, optional `CR FEE_INCOME`). */
export function buildM2MJournal(
  meta: JournalMeta & {
    readonly fromAccountNumber: string;
    readonly toAccountNumber: string;
    readonly amountMinor: bigint | number;
    readonly feeMinor?: bigint | number;
  },
): JournalPosting {
  const amount = toMinorBigInt(meta.amountMinor);
  const fee = toMinorBigInt(meta.feeMinor ?? 0n);
  const legs: JournalLeg[] = [
    customerLeg(meta.fromAccountNumber, 'DEBIT', amount + fee, 'MRS', 'Sender local debit (incl. fee)'),
    customerLeg(meta.toAccountNumber, 'CREDIT', amount, 'MRS', 'Recipient instant local credit'),
  ];
  if (fee > 0n) {
    legs.push(marsSystemLeg('FEE_INCOME', 'CREDIT', fee, 'Internal transfer fee income'));
  }
  return finalizeJournal({
    journalId: meta.journalId,
    planet: 'MARS',
    sourceType: 'TRANSFER',
    transferId: meta.transferId ?? null,
    reversalOf: null,
    description: 'Instant local M2M settlement (single ACID commit)',
    msdValueDate: meta.msdValueDate,
    earthValueDate: meta.earthValueDate,
    legs,
  });
}

/** Mars→Earth initiation (`DR Sender CHECKING`, `CR EARTH_CLEARING_OUT`, optional `CR FEE_INCOME`). */
export function buildM2EInitiateJournal(
  meta: JournalMeta & {
    readonly fromAccountNumber: string;
    readonly amountMinor: bigint | number;
    readonly feeMinor?: bigint | number;
  },
): JournalPosting {
  const amount = toMinorBigInt(meta.amountMinor);
  const fee = toMinorBigInt(meta.feeMinor ?? 0n);
  const legs: JournalLeg[] = [
    customerLeg(meta.fromAccountNumber, 'DEBIT', amount + fee, 'MRS', 'Sender debit escrowed for Earth'),
    marsSystemLeg('EARTH_CLEARING_OUT', 'CREDIT', amount, 'Gross outbound Earth clearing'),
  ];
  if (fee > 0n) {
    legs.push(marsSystemLeg('FEE_INCOME', 'CREDIT', fee, 'Interplanetary M2E fee income'));
  }
  return finalizeJournal({
    journalId: meta.journalId,
    planet: 'MARS',
    sourceType: 'TRANSFER',
    transferId: meta.transferId ?? null,
    reversalOf: null,
    description: 'M2E initiated — principal parked gross in EARTH_CLEARING_OUT',
    msdValueDate: meta.msdValueDate,
    earthValueDate: meta.earthValueDate,
    legs,
  });
}

/** Mars→Earth settlement after verified Earth ACK (`DR EARTH_CLEARING_OUT`, `CR RESERVE_BACKING_MRS` + Earth USD leg). */
export function buildM2ESettleJournals(
  meta: JournalMeta & {
    readonly amountMinor: bigint | number;
    readonly correspondentFeeUsdMinor?: bigint | number;
  },
): { readonly marsJournal: JournalPosting; readonly earthJournal: JournalPosting } {
  const amount = toMinorBigInt(meta.amountMinor);
  const corrFee = toMinorBigInt(meta.correspondentFeeUsdMinor ?? 0n);

  const marsJournal = finalizeJournal({
    journalId: `${meta.journalId}-mars`,
    planet: 'MARS',
    sourceType: 'REDEMPTION',
    transferId: meta.transferId ?? null,
    reversalOf: null,
    description: 'M2E settled on verified Earth ACK — clears EARTH_CLEARING_OUT',
    msdValueDate: meta.msdValueDate,
    earthValueDate: meta.earthValueDate,
    legs: [
      marsSystemLeg('EARTH_CLEARING_OUT', 'DEBIT', amount, 'Release gross outbound clearing'),
      marsSystemLeg('RESERVE_BACKING_MRS', 'CREDIT', amount, 'Retire 1:1 MRS backing against USD payout'),
    ],
  });

  const earthLegs: JournalLeg[] = [
    earthSystemLeg('BANK_OF_MARS_VOSTRO', 'DEBIT', amount, 'Draw down BoM vostro USD balance'),
    earthSystemLeg('CUSTOMER_FUNDING', 'CREDIT', amount - corrFee, 'Earth recipient USD payout'),
  ];
  if (corrFee > 0n) {
    earthLegs.push(
      earthSystemLeg('CORRESPONDENT_FEE_INCOME', 'CREDIT', corrFee, 'Earth correspondent payout fee'),
    );
  }

  const earthJournal = finalizeJournal({
    journalId: `${meta.journalId}-earth`,
    planet: 'EARTH',
    sourceType: 'REDEMPTION',
    transferId: meta.transferId ?? null,
    reversalOf: null,
    description: 'Earth correspondent USD payout for settled M2E transfer',
    msdValueDate: meta.msdValueDate,
    earthValueDate: meta.earthValueDate,
    legs: earthLegs,
  });

  return { marsJournal, earthJournal };
}

/** Pre-dispatch M2E cancellation (`DR EARTH_CLEARING_OUT`, optional `DR FEE_INCOME`, `CR Sender CHECKING`). */
export function buildM2ECancelJournal(
  meta: JournalMeta & {
    readonly fromAccountNumber: string;
    readonly amountMinor: bigint | number;
    readonly feeMinor?: bigint | number;
  },
): JournalPosting {
  const amount = toMinorBigInt(meta.amountMinor);
  const fee = toMinorBigInt(meta.feeMinor ?? 0n);
  const legs: JournalLeg[] = [
    marsSystemLeg('EARTH_CLEARING_OUT', 'DEBIT', amount, 'Release un-dispatched outbound clearing'),
  ];
  if (fee > 0n) {
    legs.push(marsSystemLeg('FEE_INCOME', 'DEBIT', fee, 'Refund interplanetary fee'));
  }
  legs.push(customerLeg(meta.fromAccountNumber, 'CREDIT', amount + fee, 'MRS', 'Refund cancelled M2E transfer'));
  return finalizeJournal({
    journalId: meta.journalId,
    planet: 'MARS',
    sourceType: 'REVERSAL',
    transferId: meta.transferId ?? null,
    reversalOf: null,
    description: 'Pre-dispatch cancel — compensating refund of principal and fee',
    msdValueDate: meta.msdValueDate,
    earthValueDate: meta.earthValueDate,
    legs,
  });
}

/**
 * Earth→Mars gross clearing & customer credit (`ADR-004` §4):
 *  - Step 1 (Earth correspondent USD collection): `DR CUSTODIAN_RESERVE_USD`, `CR BANK_OF_MARS_VOSTRO`
 *  - Step 2 (Mars receive into gross clearing): `DR RESERVE_BACKING_MRS`, `CR EARTH_CLEARING_IN`
 *  - Step 3 (Mars irrevocable customer credit): `DR EARTH_CLEARING_IN`, `CR Recipient CHECKING`
 * Keeping Step 2 and Step 3 distinct ensures `EARTH_CLEARING_IN` stays strictly gross while in-flight.
 */
export function buildE2MJournals(
  meta: JournalMeta & {
    readonly toAccountNumber: string;
    readonly amountMrsMinor: bigint | number;
    readonly feeMrsMinor?: bigint | number;
    readonly sourceGbpMinor?: bigint | number;
  },
): {
  readonly earthCollectionJournal: JournalPosting;
  readonly marsClearingInJournal: JournalPosting;
  readonly marsCustomerCreditJournal: JournalPosting;
} {
  const amount = toMinorBigInt(meta.amountMrsMinor);
  const fee = toMinorBigInt(meta.feeMrsMinor ?? 0n);

  const earthLegs: JournalLeg[] = [
    earthSystemLeg('CUSTODIAN_RESERVE_USD', 'DEBIT', amount + fee, 'USD reserve received for E2M peg'),
    earthSystemLeg('BANK_OF_MARS_VOSTRO', 'CREDIT', amount + fee, 'Credit BoM vostro USD liability'),
  ];
  if (meta.sourceGbpMinor !== undefined) {
    const gbp = toMinorBigInt(meta.sourceGbpMinor);
    earthLegs.push(
      earthSystemLeg('CUSTODIAN_RESERVE_GBP', 'DEBIT', gbp, 'Incoming GBP held in custodian reserve', 'GBP'),
      earthSystemLeg('CUSTOMER_FUNDING', 'CREDIT', gbp, 'Earth family GBP funding leg', 'GBP'),
    );
  }

  const earthCollectionJournal = finalizeJournal({
    journalId: `${meta.journalId}-earth-collect`,
    planet: 'EARTH',
    sourceType: 'ISSUANCE',
    transferId: meta.transferId ?? null,
    reversalOf: null,
    description: 'Earth correspondent funding collection (GBP→USD) backing 1:1 MRS peg',
    msdValueDate: meta.msdValueDate,
    earthValueDate: meta.earthValueDate,
    legs: earthLegs,
  });

  const marsClearingInJournal = finalizeJournal({
    journalId: `${meta.journalId}-mars-clr-in`,
    planet: 'MARS',
    sourceType: 'ISSUANCE',
    transferId: meta.transferId ?? null,
    reversalOf: null,
    description: 'E2M arrival — gross inbound clearing in EARTH_CLEARING_IN',
    msdValueDate: meta.msdValueDate,
    earthValueDate: meta.earthValueDate,
    legs: [
      marsSystemLeg('RESERVE_BACKING_MRS', 'DEBIT', amount + fee, 'Record 1:1 MRS backing against USD'),
      marsSystemLeg('EARTH_CLEARING_IN', 'CREDIT', amount + fee, 'Park inbound E2M gross in clearing'),
    ],
  });

  const creditLegs: JournalLeg[] = [
    marsSystemLeg('EARTH_CLEARING_IN', 'DEBIT', amount + fee, 'Clear gross inbound E2M obligation'),
    customerLeg(meta.toAccountNumber, 'CREDIT', amount, 'MRS', 'Irrevocable recipient credit on Mars'),
  ];
  if (fee > 0n) {
    creditLegs.push(marsSystemLeg('FEE_INCOME', 'CREDIT', fee, 'Interplanetary E2M fee income'));
  }

  const marsCustomerCreditJournal = finalizeJournal({
    journalId: `${meta.journalId}-mars-credit`,
    planet: 'MARS',
    sourceType: 'TRANSFER',
    transferId: meta.transferId ?? null,
    reversalOf: null,
    description: 'E2M final customer credit on Mars (irrevocable receiver finality)',
    msdValueDate: meta.msdValueDate,
    earthValueDate: meta.earthValueDate,
    legs: creditLegs,
  });

  return { earthCollectionJournal, marsClearingInJournal, marsCustomerCreditJournal };
}

/**
 * Full currency-board Reserve / Issuance model (`ADR-004` §4):
 * Mint `MRS` against verified `USD` custodian deposit.
 * Optionally uses `ISSUANCE` contra equity for explicit treasury issuance X-Ray.
 */
export function buildReserveIssuanceJournals(
  meta: JournalMeta & {
    readonly toAccountNumber: string;
    readonly amountMinor: bigint | number;
    readonly viaIssuanceContra?: boolean;
  },
): {
  readonly earthJournal: JournalPosting;
  readonly marsJournal: JournalPosting;
} {
  const amount = toMinorBigInt(meta.amountMinor);

  const earthJournal = finalizeJournal({
    journalId: `${meta.journalId}-earth`,
    planet: 'EARTH',
    sourceType: 'ISSUANCE',
    transferId: meta.transferId ?? null,
    reversalOf: null,
    description: 'Custodian USD deposit backing new MRS issuance (1:1 peg)',
    msdValueDate: meta.msdValueDate,
    earthValueDate: meta.earthValueDate,
    legs: [
      earthSystemLeg('CUSTODIAN_RESERVE_USD', 'DEBIT', amount, 'Verified USD deposit at custodian'),
      earthSystemLeg('BANK_OF_MARS_VOSTRO', 'CREDIT', amount, 'Vostro USD liability owed to BoM'),
    ],
  });

  const marsLegs: JournalLeg[] = meta.viaIssuanceContra
    ? [
        marsSystemLeg('RESERVE_BACKING_MRS', 'DEBIT', amount, 'Currency-board backing asset'),
        marsSystemLeg('ISSUANCE', 'CREDIT', amount, 'Record gross MRS issuance contra equity'),
        marsSystemLeg('ISSUANCE', 'DEBIT', amount, 'Allocate issued MRS to customer'),
        customerLeg(meta.toAccountNumber, 'CREDIT', amount, 'MRS', 'Credit newly issued MRS to customer'),
      ]
    : [
        marsSystemLeg('RESERVE_BACKING_MRS', 'DEBIT', amount, 'Currency-board backing asset'),
        customerLeg(meta.toAccountNumber, 'CREDIT', amount, 'MRS', 'Credit newly issued MRS to customer'),
      ];

  const marsJournal = finalizeJournal({
    journalId: `${meta.journalId}-mars`,
    planet: 'MARS',
    sourceType: 'ISSUANCE',
    transferId: meta.transferId ?? null,
    reversalOf: null,
    description: 'Mars currency-board MRS mint against verified USD reserve',
    msdValueDate: meta.msdValueDate,
    earthValueDate: meta.earthValueDate,
    legs: marsLegs,
  });

  return { earthJournal, marsJournal };
}

/**
 * Explicit `SUSPENSE` posting for a reconciliation break (`BREAK_DETECTED`) so funds are never hidden.
 * - `OVERAGE` (default): `DR clearingAccount` / `CR SUSPENSE` (positive credit-normal suspense balance).
 * - `SHORTFALL`: `DR SUSPENSE` / `CR clearingAccount` (debit-side shortfall eligible for `BAD_DEBT` write-off).
 */
export function buildSuspenseBreakJournal(
  meta: JournalMeta & {
    readonly clearingAccount: 'EARTH_CLEARING_OUT' | 'EARTH_CLEARING_IN';
    readonly deltaMinor: bigint | number;
    readonly reason: string;
    readonly breakSide?: 'OVERAGE' | 'SHORTFALL';
  },
): JournalPosting {
  const delta = toMinorBigInt(meta.deltaMinor);
  const breakSide = meta.breakSide ?? 'OVERAGE';
  const legs =
    breakSide === 'SHORTFALL'
      ? [
          marsSystemLeg('SUSPENSE', 'DEBIT', delta, 'Record shortfall receivable in owned suspense'),
          marsSystemLeg(meta.clearingAccount, 'CREDIT', delta, `Cover unmatched shortfall on ${meta.clearingAccount}`),
        ]
      : [
          marsSystemLeg(meta.clearingAccount, 'DEBIT', delta, `Isolate unmatched balance on ${meta.clearingAccount}`),
          marsSystemLeg('SUSPENSE', 'CREDIT', delta, 'Owned reconciliation suspense pending investigation'),
        ];
  return finalizeJournal({
    journalId: meta.journalId,
    planet: 'MARS',
    sourceType: 'SUSPENSE_BREAK',
    transferId: meta.transferId ?? null,
    reversalOf: null,
    description: `Reconciliation break (${breakSide}) parked in SUSPENSE: ${meta.reason}`,
    msdValueDate: meta.msdValueDate,
    earthValueDate: meta.earthValueDate,
    legs,
  });
}

/** Resolve an open credit-side (`OVERAGE`) `SUSPENSE` balance back to a `CREDIT`-normal clearing liability. */
export function buildSuspenseResolutionJournal(
  meta: JournalMeta & {
    readonly targetAccount: 'EARTH_CLEARING_OUT' | 'EARTH_CLEARING_IN';
    readonly amountMinor: bigint | number;
    readonly approvalId: string;
  },
): JournalPosting {
  const amount = toMinorBigInt(meta.amountMinor);
  return finalizeJournal({
    journalId: meta.journalId,
    planet: 'MARS',
    sourceType: 'SUSPENSE_RESOLUTION',
    transferId: meta.transferId ?? null,
    reversalOf: null,
    description: `Suspense resolved under approval ${meta.approvalId}`,
    msdValueDate: meta.msdValueDate,
    earthValueDate: meta.earthValueDate,
    legs: [
      marsSystemLeg('SUSPENSE', 'DEBIT', amount, 'Clear owned credit-side suspense balance'),
      marsSystemLeg(meta.targetAccount, 'CREDIT', amount, `Resolve suspense to ${meta.targetAccount}`),
    ],
  });
}

/**
 * Write off a debit-side (`SHORTFALL`) `SUSPENSE` break to `BAD_DEBT` (`EXPENSE`, `DEBIT`-normal).
 * Requires four-eyes `SUSPENSE_WRITE_OFF` approval (`ADR-004`, `OPERATIONS_AND_ECONOMICS.md` §4).
 */
export function buildSuspenseWriteOffJournal(
  meta: JournalMeta & {
    readonly amountMinor: bigint | number;
    readonly approvalId: string;
  },
): JournalPosting {
  const amount = toMinorBigInt(meta.amountMinor);
  return finalizeJournal({
    journalId: meta.journalId,
    planet: 'MARS',
    sourceType: 'WRITE_OFF',
    transferId: meta.transferId ?? null,
    reversalOf: null,
    description: `Shortfall suspense written off to BAD_DEBT under approval ${meta.approvalId}`,
    msdValueDate: meta.msdValueDate,
    earthValueDate: meta.earthValueDate,
    legs: [
      marsSystemLeg('BAD_DEBT', 'DEBIT', amount, 'Recognise approved bad-debt write-off expense'),
      marsSystemLeg('SUSPENSE', 'CREDIT', amount, 'Clear owned shortfall suspense balance'),
    ],
  });
}

/** Compensating reversal journal flipping every leg's side (`DEBIT <-> CREDIT`). */
export function buildReversalJournal(
  original: JournalPosting,
  reversalJournalId: string,
  meta: { readonly msdValueDate: number; readonly earthValueDate: string; readonly reason: string },
): JournalPosting {
  if (original.reversalOf !== null) {
    throw new Error(`Refusing double reversal of journal ${original.journalId}.`);
  }
  const legs = original.legs.map((leg) => ({
    ...leg,
    side: (leg.side === 'DEBIT' ? 'CREDIT' : 'DEBIT') as LedgerSide,
    description: `Reversal: ${leg.description}`,
  }));
  return finalizeJournal({
    journalId: reversalJournalId,
    planet: original.planet,
    sourceType: 'REVERSAL',
    transferId: original.transferId,
    reversalOf: original.journalId,
    description: `Compensating reversal of ${original.journalId}: ${meta.reason}`,
    msdValueDate: meta.msdValueDate,
    earthValueDate: meta.earthValueDate,
    legs,
  });
}

export interface BatchLedgerSummary {
  readonly allBalanced: boolean;
  readonly journalCount: number;
  /** Gross outbound clearing (`EARTH_CLEARING_OUT`, CREDIT-normal). NEVER netted with IN. */
  readonly grossEarthClearingOutMinor: bigint;
  /** Gross inbound clearing (`EARTH_CLEARING_IN`, CREDIT-normal). NEVER netted with OUT. */
  readonly grossEarthClearingInMinor: bigint;
  /** Owned reconciliation suspense (`SUSPENSE`, CREDIT-normal, Mars MRS). */
  readonly openSuspenseMinor: bigint;
  readonly feeIncomeMinor: bigint;
}

/** Verify a batch of journals individually and compute gross (non-netted) clearing balances. */
export function verifyJournalBatch(journals: readonly JournalPosting[]): BatchLedgerSummary {
  const clearingOut: JournalLeg[] = [];
  const clearingIn: JournalLeg[] = [];
  const suspense: JournalLeg[] = [];
  const fees: JournalLeg[] = [];

  for (const journal of journals) {
    assertBalancedJournal(journal);
    if (journal.planet !== 'MARS') continue;
    for (const leg of journal.legs) {
      if (leg.accountType === 'EARTH_CLEARING_OUT') clearingOut.push(leg);
      else if (leg.accountType === 'EARTH_CLEARING_IN') clearingIn.push(leg);
      else if (leg.accountType === 'SUSPENSE' && leg.currency === 'MRS') suspense.push(leg);
      else if (leg.accountType === 'FEE_INCOME' && leg.currency === 'MRS') fees.push(leg);
    }
  }

  return {
    allBalanced: true,
    journalCount: journals.length,
    grossEarthClearingOutMinor: computeAccountBalance('CREDIT', clearingOut),
    grossEarthClearingInMinor: computeAccountBalance('CREDIT', clearingIn),
    openSuspenseMinor: computeAccountBalance('CREDIT', suspense),
    feeIncomeMinor: computeAccountBalance('CREDIT', fees),
  };
}
