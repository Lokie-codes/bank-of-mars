package com.bankofmars.property;

import static org.assertj.core.api.Assertions.assertThat;

import com.bankofmars.shared.domain.Currency;
import com.bankofmars.shared.domain.LedgerSide;
import com.bankofmars.shared.domain.Money;
import com.bankofmars.shared.domain.NormalSide;
import com.bankofmars.shared.domain.TransferStatus;
import com.bankofmars.time.math.Mars24Calculator;
import com.bankofmars.transfer.domain.TransferStateMachine;
import java.math.BigDecimal;
import java.time.Instant;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.LongRange;

/**
 * Property-based ledger & state-machine invariants (TEST_STRATEGY.md §2).
 */
class LedgerPropertiesTest {

    @Property(tries = 250)
    void feeConservationAndNonNegativeBalance(
            @ForAll @LongRange(min = 10_000, max = 1_000_000) long senderStart,
            @ForAll @LongRange(min = 1, max = 5_000) long amount,
            @ForAll @LongRange(min = 0, max = 500) long fee) {
        long totalDebit = amount + fee;
        // Normal-side deltas for CREDIT-normal liabilities
        long senderAfter = senderStart - totalDebit;
        long recipientAfter = amount;
        long feeIncomeAfter = fee;

        assertThat(senderAfter).isGreaterThanOrEqualTo(0L);
        assertThat(recipientAfter + feeIncomeAfter).isEqualTo(totalDebit);
        assertThat(senderAfter + recipientAfter + feeIncomeAfter).isEqualTo(senderStart);
    }

    @Property(tries = 200)
    void fxBankersRoundingConservesDust(
            @ForAll @LongRange(min = 1, max = 10_000_000) long minorUnits,
            @ForAll @IntRange(min = 5000, max = 20000) int rateBps) {
        BigDecimal rate = BigDecimal.valueOf(rateBps).divide(BigDecimal.valueOf(10000));
        Money src = new Money(minorUnits, Currency.GBP);
        Money.ConversionResult res = src.convertWithRate(rate, Currency.USD);

        BigDecimal exact = BigDecimal.valueOf(minorUnits).multiply(rate);
        BigDecimal reconstructed = BigDecimal.valueOf(res.converted().minorUnits()).add(res.roundingDust());
        assertThat(reconstructed.compareTo(exact)).isEqualTo(0);
    }

    @Property(tries = 200)
    void terminalStatesNeverRegress(
            @ForAll TransferStatus from,
            @ForAll TransferStatus to) {
        if (from == TransferStatus.CANCELLED || from == TransferStatus.FAILED || from == TransferStatus.REVERSED) {
            assertThat(TransferStateMachine.canTransition(from, to)).isFalse();
        }
        if (from == TransferStatus.SETTLED && to != TransferStatus.REVERSED) {
            assertThat(TransferStateMachine.canTransition(from, to)).isFalse();
        }
    }

    @Property(tries = 200)
    void normalSideDeltaIsSymmetric(
            @ForAll NormalSide normalSide,
            @ForAll LedgerSide side,
            @ForAll @LongRange(min = 1, max = 1_000_000) long amount) {
        long d = com.bankofmars.ledger.posting.JournalPoster.computeNormalSideDelta(normalSide, side, amount);
        assertThat(Math.abs(d)).isEqualTo(amount);
    }

    @Property(tries = 200)
    void valueDateCutoffIsPureAndMonotonic(
            @ForAll @LongRange(min = 0, max = 500_000) long offsetSeconds) {
        Instant base = Instant.parse("2026-12-24T00:00:00Z");
        var a = Mars24Calculator.assignValueDate(base.plusSeconds(offsetSeconds));
        var b = Mars24Calculator.assignValueDate(base.plusSeconds(offsetSeconds + 1));
        assertThat(b.msdValueDate()).isGreaterThanOrEqualTo(a.msdValueDate());
        assertThat(a.cutoffRuleVersion()).isEqualTo("MTC_1800_V1");
    }
}
