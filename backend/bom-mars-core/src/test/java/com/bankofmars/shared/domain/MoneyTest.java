package com.bankofmars.shared.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class MoneyTest {

    private static final Pattern FX_RATE_PATTERN = Pattern.compile("^[0-9]+\\.[0-9]{8}$");

    @Test
    void rejectsNullCurrency() {
        assertThrows(NullPointerException.class, () -> new Money(100L, null));
    }

    @Test
    void zeroAndSignPredicatesWork() {
        Money zero = Money.zero(Currency.MRS);
        Money positive = Money.ofMinor(1L, Currency.MRS);
        Money negative = Money.ofMinor(-1L, Currency.MRS);

        assertTrue(zero.isZero());
        assertFalse(zero.isPositive());
        assertFalse(zero.isNegative());

        assertFalse(positive.isZero());
        assertTrue(positive.isPositive());
        assertFalse(positive.isNegative());

        assertFalse(negative.isZero());
        assertFalse(negative.isPositive());
        assertTrue(negative.isNegative());
    }

    @Test
    void addSubtractNegateAndAbsWork() {
        Money a = Money.ofMinor(15050L, Currency.MRS);
        Money b = Money.ofMinor(50L, Currency.MRS);

        assertEquals(Money.ofMinor(15100L, Currency.MRS), a.add(b));
        assertEquals(Money.ofMinor(15000L, Currency.MRS), a.subtract(b));
        assertEquals(Money.ofMinor(-15050L, Currency.MRS), a.negate());
        assertEquals(Money.ofMinor(15050L, Currency.MRS), a.negate().abs());
        assertEquals(a, a.abs());
    }

    @Test
    void arithmeticDetectsLongOverflow() {
        Money max = Money.ofMinor(Long.MAX_VALUE, Currency.MRS);
        Money min = Money.ofMinor(Long.MIN_VALUE, Currency.MRS);
        Money one = Money.ofMinor(1L, Currency.MRS);

        assertThrows(ArithmeticException.class, () -> max.add(one));
        assertThrows(ArithmeticException.class, () -> min.subtract(one));
        assertThrows(ArithmeticException.class, min::negate);
        assertThrows(ArithmeticException.class, min::abs);
    }

    @Test
    void requirePositiveRejectsZeroAndNegative() {
        Money positive = Money.ofMinor(1L, Currency.USD);
        assertSame(positive, positive.requirePositive());

        assertThrows(IllegalArgumentException.class, () -> Money.zero(Currency.USD).requirePositive());
        assertThrows(IllegalArgumentException.class, () -> Money.ofMinor(-100L, Currency.USD).requirePositive());
    }

    @Test
    void requireSameCurrencyRejectsMismatchAndNull() {
        Money mrs = Money.ofMinor(100L, Currency.MRS);
        Money usd = Money.ofMinor(100L, Currency.USD);

        mrs.requireSameCurrency(Money.ofMinor(200L, Currency.MRS));
        assertThrows(IllegalArgumentException.class, () -> mrs.requireSameCurrency(usd));
        assertThrows(IllegalArgumentException.class, () -> mrs.add(usd));
        assertThrows(IllegalArgumentException.class, () -> mrs.subtract(usd));
        assertThrows(NullPointerException.class, () -> mrs.requireSameCurrency(null));
    }

    @ParameterizedTest
    @CsvSource({
        "0, MRS, MRS 0.00",
        "1, MRS, MRS 0.01",
        "9, MRS, MRS 0.09",
        "10, MRS, MRS 0.10",
        "100, MRS, MRS 1.00",
        "15000, MRS, MRS 150.00",
        "-1, MRS, MRS -0.01",
        "-5, MRS, MRS -0.05",
        "-15000, USD, USD -150.00",
        "9223372036854775807, GBP, GBP 92233720368547758.07",
        "-9223372036854775808, MRS, MRS -92233720368547758.08"
    })
    void formatDisplayMatchesCanonicalFormatAndHandlesBounds(long minor, Currency currency, String expected) {
        assertEquals(expected, Money.ofMinor(minor, currency).formatDisplay());
    }

    @Test
    void formatDisplayAndFormatFxRateAreLocaleIndependent() {
        Locale previous = Locale.getDefault();
        try {
            Locale.setDefault(Locale.GERMANY);
            assertEquals("MRS 150.00", Money.ofMinor(15000L, Currency.MRS).formatDisplay());
            assertEquals("1.27000000", Money.formatFxRate(new BigDecimal("1.27")));
        } finally {
            Locale.setDefault(previous);
        }
    }

    @Test
    void convertsGbpToUsdAt127ExactAndWithRoundingDust() {
        BigDecimal gbpToUsd = new BigDecimal("1.27000000");

        // Exact conversion: GBP 100.00 * 1.27000000 = USD 127.00
        Money.ConversionResult exact = Money.ofMinor(10000L, Currency.GBP).convertWithRate(gbpToUsd, Currency.USD);
        assertEquals(Money.ofMinor(12700L, Currency.USD), exact.converted());
        assertEquals("USD 127.00", exact.converted().formatDisplay());
        assertEquals(0, BigDecimal.ZERO.compareTo(exact.roundingDust()));

        // Fractional residual: GBP 0.01 * 1.27000000 = 1.27 cents -> rounds to 1 cent, dust = +0.27
        Money.ConversionResult fractional = Money.ofMinor(1L, Currency.GBP).convertWithRate(gbpToUsd, Currency.USD);
        assertEquals(Money.ofMinor(1L, Currency.USD), fractional.converted());
        assertEquals(0, new BigDecimal("0.27000000").compareTo(fractional.roundingDust()));

        // Exact half tie-break to even (odd -> round up): GBP 0.50 * 1.27 = 63.5 -> 64, dust = -0.50
        Money.ConversionResult tieUp = Money.ofMinor(50L, Currency.GBP).convertWithRate(gbpToUsd, Currency.USD);
        assertEquals(Money.ofMinor(64L, Currency.USD), tieUp.converted());
        assertEquals(0, new BigDecimal("-0.50000000").compareTo(tieUp.roundingDust()));

        // Exact half tie-break to even (even -> keep even): GBP 1.50 * 1.27 = 190.5 -> 190, dust = +0.50
        Money.ConversionResult tieDown = Money.ofMinor(150L, Currency.GBP).convertWithRate(gbpToUsd, Currency.USD);
        assertEquals(Money.ofMinor(190L, Currency.USD), tieDown.converted());
        assertEquals(0, new BigDecimal("0.50000000").compareTo(tieDown.roundingDust()));
    }

    @ParameterizedTest
    @CsvSource({
        "100, 0.00500000, 0, 0.50000000",
        "300, 0.00500000, 2, -0.50000000",
        "500, 0.00500000, 2, 0.50000000",
        "700, 0.00500000, 4, -0.50000000",
        "-100, 0.00500000, 0, -0.50000000",
        "-300, 0.00500000, -2, 0.50000000",
        "-500, 0.00500000, -2, -0.50000000",
        "-700, 0.00500000, -4, 0.50000000"
    })
    void convertWithRateAppliesHalfEvenBankersRoundingAndConservesExactValue(
            long sourceMinor, String rateStr, long expectedMinor, String expectedDustStr) {
        BigDecimal rate = new BigDecimal(rateStr);
        Money source = Money.ofMinor(sourceMinor, Currency.GBP);

        Money.ConversionResult result = source.convertWithRate(rate, Currency.USD);

        assertEquals(Money.ofMinor(expectedMinor, Currency.USD), result.converted());
        assertEquals(0, new BigDecimal(expectedDustStr).compareTo(result.roundingDust()));

        BigDecimal exact = BigDecimal.valueOf(sourceMinor).multiply(rate);
        BigDecimal reconstructed = BigDecimal.valueOf(result.converted().minorUnits()).add(result.roundingDust());
        assertEquals(0, exact.compareTo(reconstructed));
    }

    @Test
    void convertWithRateDetectsOverflowAndRejectsInvalidInputs() {
        BigDecimal rate = new BigDecimal("1.27000000");

        assertThrows(
                ArithmeticException.class,
                () -> Money.ofMinor(Long.MAX_VALUE, Currency.GBP).convertWithRate(rate, Currency.USD));
        assertThrows(
                ArithmeticException.class,
                () -> Money.ofMinor(Long.MIN_VALUE, Currency.GBP).convertWithRate(rate, Currency.USD));
        assertThrows(
                NullPointerException.class,
                () -> Money.ofMinor(100L, Currency.GBP).convertWithRate(null, Currency.USD));
        assertThrows(
                NullPointerException.class,
                () -> Money.ofMinor(100L, Currency.GBP).convertWithRate(rate, null));
        assertThrows(
                IllegalArgumentException.class,
                () -> Money.ofMinor(100L, Currency.GBP).convertWithRate(BigDecimal.ZERO, Currency.USD));
        assertThrows(
                IllegalArgumentException.class,
                () -> Money.ofMinor(100L, Currency.GBP).convertWithRate(new BigDecimal("-1.27"), Currency.USD));
    }

    @ParameterizedTest
    @CsvSource({
        "1, 1.00000000",
        "1.27, 1.27000000",
        "1.27000000, 1.27000000",
        "1.2700000000, 1.27000000",
        "0.00000001, 0.00000001",
        "1E-8, 0.00000001",
        "12345.6789, 12345.67890000"
    })
    void formatFxRateProducesEightDecimalPlainString(String input, String expected) {
        String formatted = Money.formatFxRate(new BigDecimal(input));
        assertEquals(expected, formatted);
        assertTrue(FX_RATE_PATTERN.matcher(formatted).matches());
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "0.00000000", "-1", "-0.00000001", "1.123456789"})
    void formatFxRateRejectsNonPositiveOrExcessPrecision(String raw) {
        assertThrows(IllegalArgumentException.class, () -> Money.formatFxRate(new BigDecimal(raw)));
    }

    @Test
    void formatFxRateRejectsNull() {
        assertThrows(NullPointerException.class, () -> Money.formatFxRate(null));
    }
}
