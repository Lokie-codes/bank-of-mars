import { describe, expect, it } from 'vitest';
import {
  EARTH_SYSTEM_ACCOUNTS,
  MARS_SYSTEM_ACCOUNTS,
  UnbalancedJournalError,
  assertBalancedJournal,
  buildE2MJournals,
  buildM2ECancelJournal,
  buildM2EInitiateJournal,
  buildM2ESettleJournals,
  buildM2MJournal,
  buildReserveIssuanceJournals,
  buildReversalJournal,
  buildSuspenseBreakJournal,
  buildSuspenseResolutionJournal,
  buildSuspenseWriteOffJournal,
  computeAccountBalance,
  computeAndAssertJournalBalances,
  verifyJournalBatch,
} from './ledger';

const META = {
  transferId: 'tx-demo-0001',
  msdValueDate: 54_382,
  earthValueDate: '2026-12-24',
};

describe('ledger (ADR-004 double-entry invariants)', () => {
  it('defines matching Mars and Earth system chart of accounts with correct normal sides', () => {
    expect(MARS_SYSTEM_ACCOUNTS.RESERVE_BACKING_MRS.normalSide).toBe('DEBIT');
    expect(MARS_SYSTEM_ACCOUNTS.ISSUANCE.normalSide).toBe('CREDIT');
    expect(MARS_SYSTEM_ACCOUNTS.EARTH_CLEARING_OUT.normalSide).toBe('CREDIT');
    expect(MARS_SYSTEM_ACCOUNTS.EARTH_CLEARING_IN.normalSide).toBe('CREDIT');
    expect(MARS_SYSTEM_ACCOUNTS.SUSPENSE.allowNegative).toBe(true);
    expect(EARTH_SYSTEM_ACCOUNTS.CUSTODIAN_RESERVE_USD.normalSide).toBe('DEBIT');
    expect(EARTH_SYSTEM_ACCOUNTS.BANK_OF_MARS_VOSTRO.normalSide).toBe('CREDIT');
  });

  it('generates balanced M2M instant local transfer legs (ADR-004)', () => {
    const j = buildM2MJournal({
      ...META,
      journalId: 'j-m2m-1',
      fromAccountNumber: 'MRS-GALE-0001-000001',
      toAccountNumber: 'MRS-HELLAS-0001-000002',
      amountMinor: 15_000n,
      feeMinor: 50n,
    });

    assertBalancedJournal(j);
    expect(j.totalsByCurrency[0]).toEqual({
      currency: 'MRS',
      legCount: 3,
      totalDebitMinor: 15_050n,
      totalCreditMinor: 15_050n,
      balanced: true,
    });
  });

  it('generates balanced E2M gross clearing journals (GBP -> USD -> MRS)', () => {
    const { earthCollectionJournal, marsClearingInJournal, marsCustomerCreditJournal } =
      buildE2MJournals({
        ...META,
        journalId: 'j-e2m-1',
        toAccountNumber: 'MRS-GALE-0001-000001',
        amountMrsMinor: 15_000n,
        feeMrsMinor: 150n,
        sourceGbpMinor: 11_929n,
      });

    assertBalancedJournal(earthCollectionJournal);
    assertBalancedJournal(marsClearingInJournal);
    assertBalancedJournal(marsCustomerCreditJournal);
    expect(earthCollectionJournal.totalsByCurrency.map((t) => t.currency)).toEqual(['USD', 'GBP']);

    // Normal-side polarity check: ASSET accounts MUST stay positive on incoming reserves.
    const gbpReserveLegs = earthCollectionJournal.legs.filter(
      (l) => l.accountType === 'CUSTODIAN_RESERVE_GBP',
    );
    const usdReserveLegs = earthCollectionJournal.legs.filter(
      (l) => l.accountType === 'CUSTODIAN_RESERVE_USD',
    );
    const gbpFundingLegs = earthCollectionJournal.legs.filter(
      (l) => l.accountType === 'CUSTOMER_FUNDING' && l.currency === 'GBP',
    );
    expect(computeAccountBalance('DEBIT', gbpReserveLegs)).toBe(11_929n);
    expect(computeAccountBalance('DEBIT', usdReserveLegs)).toBe(15_150n);
    expect(computeAccountBalance('CREDIT', gbpFundingLegs)).toBe(11_929n);

    // While in-flight (before step 3 customer credit), EARTH_CLEARING_IN stays strictly gross.
    const inFlightSummary = verifyJournalBatch([marsClearingInJournal]);
    expect(inFlightSummary.grossEarthClearingInMinor).toBe(15_150n);
    expect(inFlightSummary.grossEarthClearingOutMinor).toBe(0n);

    // After customer credit, EARTH_CLEARING_IN nets to 0 cleanly.
    const settledSummary = verifyJournalBatch([marsClearingInJournal, marsCustomerCreditJournal]);
    expect(settledSummary.grossEarthClearingInMinor).toBe(0n);
    expect(settledSummary.feeIncomeMinor).toBe(150n);
  });

  it('never nets EARTH_CLEARING_OUT and EARTH_CLEARING_IN across opposite corridors', () => {
    const m2eInit = buildM2EInitiateJournal({
      ...META,
      journalId: 'j-m2e-init',
      fromAccountNumber: 'MRS-GALE-0001-000001',
      amountMinor: 15_000n,
      feeMinor: 150n,
    });
    const { marsClearingInJournal } = buildE2MJournals({
      ...META,
      journalId: 'j-e2m-2',
      toAccountNumber: 'MRS-GALE-0001-000001',
      amountMrsMinor: 15_000n,
      feeMrsMinor: 0n,
    });

    const summary = verifyJournalBatch([m2eInit, marsClearingInJournal]);
    expect(summary.grossEarthClearingOutMinor).toBe(15_000n);
    expect(summary.grossEarthClearingInMinor).toBe(15_000n);
    expect(summary.allBalanced).toBe(true);
  });

  it('balances M2E settle, cancel, reserve/issuance (with ISSUANCE contra), suspense, and reversals', () => {
    const m2eInit = buildM2EInitiateJournal({
      ...META,
      journalId: 'j-m2e-3',
      fromAccountNumber: 'MRS-GALE-0001-000001',
      amountMinor: 15_000n,
      feeMinor: 150n,
    });
    const { marsJournal: m2eSettleMars, earthJournal: m2eSettleEarth } = buildM2ESettleJournals({
      ...META,
      journalId: 'j-m2e-settle',
      amountMinor: 15_000n,
      correspondentFeeUsdMinor: 100n,
    });
    const m2eCancel = buildM2ECancelJournal({
      ...META,
      journalId: 'j-m2e-cancel',
      fromAccountNumber: 'MRS-GALE-0001-000001',
      amountMinor: 15_000n,
      feeMinor: 150n,
    });
    const mint = buildReserveIssuanceJournals({
      ...META,
      journalId: 'j-mint-1',
      toAccountNumber: 'MRS-GALE-0001-000001',
      amountMinor: 10_000n,
      viaIssuanceContra: true,
    });
    const suspenseBreak = buildSuspenseBreakJournal({
      ...META,
      journalId: 'j-susp-1',
      clearingAccount: 'EARTH_CLEARING_OUT',
      deltaMinor: 2_500n,
      reason: 'MISSING_LEG pending ACK',
    });
    const suspenseResolve = buildSuspenseResolutionJournal({
      ...META,
      journalId: 'j-susp-res-1',
      targetAccount: 'EARTH_CLEARING_OUT',
      amountMinor: 2_500n,
      approvalId: 'apr-001',
    });
    const shortfallBreak = buildSuspenseBreakJournal({
      ...META,
      journalId: 'j-susp-short-1',
      clearingAccount: 'EARTH_CLEARING_IN',
      deltaMinor: 800n,
      reason: 'Unrecoverable shortfall',
      breakSide: 'SHORTFALL',
    });
    const badDebtWriteOff = buildSuspenseWriteOffJournal({
      ...META,
      journalId: 'j-susp-wo-1',
      amountMinor: 800n,
      approvalId: 'apr-002',
    });
    expect(badDebtWriteOff.sourceType).toBe('WRITE_OFF');
    expect(
      computeAccountBalance(
        'DEBIT',
        badDebtWriteOff.legs.filter((l) => l.accountType === 'BAD_DEBT'),
      ),
    ).toBe(800n);
    const reversal = buildReversalJournal(m2eInit, 'j-m2e-rev', {
      msdValueDate: 54_383,
      earthValueDate: '2026-12-25',
      reason: 'Ops compensating reversal',
    });

    const summary = verifyJournalBatch([
      m2eInit,
      m2eSettleMars,
      m2eSettleEarth,
      m2eCancel,
      mint.earthJournal,
      mint.marsJournal,
      suspenseBreak,
      suspenseResolve,
      shortfallBreak,
      badDebtWriteOff,
      reversal,
    ]);
    expect(summary.allBalanced).toBe(true);
    expect(summary.openSuspenseMinor).toBe(0n);

    // Double reversal must be refused.
    expect(() =>
      buildReversalJournal(reversal, 'j-double-rev', {
        msdValueDate: 54_383,
        earthValueDate: '2026-12-25',
        reason: 'Illegal double reversal',
      }),
    ).toThrow(/double reversal/i);
  });

  it('throws UnbalancedJournalError when ΣDR !== ΣCR or leg count < 2', () => {
    expect(() =>
      computeAndAssertJournalBalances('bad-1', [
        {
          accountNumber: 'A',
          accountType: 'CHECKING',
          accountClass: 'LIABILITY',
          normalSide: 'CREDIT',
          side: 'DEBIT',
          amountMinor: 100n,
          currency: 'MRS',
          description: 'd',
        },
        {
          accountNumber: 'B',
          accountType: 'CHECKING',
          accountClass: 'LIABILITY',
          normalSide: 'CREDIT',
          side: 'CREDIT',
          amountMinor: 99n,
          currency: 'MRS',
          description: 'c',
        },
      ]),
    ).toThrow(UnbalancedJournalError);

    expect(() =>
      computeAccountBalance('DEBIT', [
        { side: 'DEBIT', amountMinor: 500n },
        { side: 'CREDIT', amountMinor: 200n },
      ]),
    ).not.toThrow();
    expect(
      computeAccountBalance('DEBIT', [
        { side: 'DEBIT', amountMinor: 500n },
        { side: 'CREDIT', amountMinor: 200n },
      ]),
    ).toBe(300n);
  });
});
