package com.bankofmars.shared.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Exact integer minor-unit monetary value (ADR-001). Zero floating-point representation.
 *
 * <p>All currencies currently use 2 minor-unit digits (e.g., {@code 15000} minor units = {@code "MRS 150.00"}).
 * Arithmetic operations use exact checked {@link Math} primitives and fail with {@link ArithmeticException}
 * on {@code long} overflow.
 */
public record Money(long minorUnits, Currency currency) {

    private static final int FX_RATE_SCALE = 8;
    private static final long MINOR_UNITS_PER_MAJOR = 100L;

    public Money {
        Objects.requireNonNull(currency, "currency must not be null");
    }

    public static Money ofMinor(long minorUnits, Currency currency) {
        return new Money(minorUnits, currency);
    }

    public static Money zero(Currency currency) {
        return new Money(0L, currency);
    }

    public Money add(Money other) {
        requireSameCurrency(other);
        return new Money(Math.addExact(minorUnits, other.minorUnits), currency);
    }

    public Money subtract(Money other) {
        requireSameCurrency(other);
        return new Money(Math.subtractExact(minorUnits, other.minorUnits), currency);
    }

    public Money negate() {
        return new Money(Math.negateExact(minorUnits), currency);
    }

    public Money abs() {
        return minorUnits < 0L ? negate() : this;
    }

    public boolean isZero() {
        return minorUnits == 0L;
    }

    public boolean isPositive() {
        return minorUnits > 0L;
    }

    public boolean isNegative() {
        return minorUnits < 0L;
    }

    public Money requirePositive() {
        if (minorUnits <= 0L) {
            throw new IllegalArgumentException("Amount must be positive, got: " + formatDisplay());
        }
        return this;
    }

    public void requireSameCurrency(Money other) {
        Objects.requireNonNull(other, "other must not be null");
        if (this.currency != other.currency) {
            throw new IllegalArgumentException(
                    "Currency mismatch: " + this.currency.code() + " vs " + other.currency.code());
        }
    }

    /**
     * Converts this amount using {@code fxRate} to {@code targetCurrency} with banker's rounding
     * ({@link RoundingMode#HALF_EVEN}).
     *
     * <p>Conserves exact value: {@code BigDecimal.valueOf(converted.minorUnits()).add(roundingDust)}
     * equals {@code BigDecimal.valueOf(minorUnits).multiply(fxRate)}.
     *
     * @param fxRate strictly positive multiplier from {@code this.currency} to {@code targetCurrency}
     * @param targetCurrency target currency (must not be null)
     * @return converted minor-unit {@link Money} and residual {@code roundingDust} in target minor units
     */
    public ConversionResult convertWithRate(BigDecimal fxRate, Currency targetCurrency) {
        requirePositiveRate(fxRate);
        Objects.requireNonNull(targetCurrency, "targetCurrency must not be null");

        BigDecimal exactMinor = BigDecimal.valueOf(minorUnits).multiply(fxRate);
        BigDecimal roundedMinor = exactMinor.setScale(0, RoundingMode.HALF_EVEN);
        long convertedMinor = roundedMinor.longValueExact();
        BigDecimal roundingDust = exactMinor.subtract(roundedMinor);

        return new ConversionResult(new Money(convertedMinor, targetCurrency), roundingDust);
    }

    /**
     * Canonical locale-independent ASCII display string (e.g., {@code "MRS 150.00"}, {@code "MRS -0.05"}).
     * Overflow-safe for all {@code long} values including {@link Long#MIN_VALUE}.
     */
    public String formatDisplay() {
        boolean negative = minorUnits < 0L;
        long absMajor = negative ? -(minorUnits / MINOR_UNITS_PER_MAJOR) : (minorUnits / MINOR_UNITS_PER_MAJOR);
        long absCents = negative ? -(minorUnits % MINOR_UNITS_PER_MAJOR) : (minorUnits % MINOR_UNITS_PER_MAJOR);

        StringBuilder sb = new StringBuilder(currency.code().length() + 24);
        sb.append(currency.code()).append(' ');
        if (negative) {
            sb.append('-');
        }
        sb.append(absMajor).append('.');
        if (absCents < 10L) {
            sb.append('0');
        }
        sb.append(absCents);
        return sb.toString();
    }

    /**
     * Formats a strictly positive FX rate as a fixed 8-decimal plain string matching
     * {@code ^[0-9]+\.[0-9]{8}$}. Rejects rates with more than 8 significant fractional digits.
     */
    public static String formatFxRate(BigDecimal fxRate) {
        requirePositiveRate(fxRate);
        BigDecimal normalized = fxRate.stripTrailingZeros();
        if (normalized.scale() > FX_RATE_SCALE) {
            throw new IllegalArgumentException(
                    "FX rate exceeds " + FX_RATE_SCALE + " decimal places: " + fxRate.toPlainString());
        }
        return normalized.setScale(FX_RATE_SCALE, RoundingMode.UNNECESSARY).toPlainString();
    }

    private static void requirePositiveRate(BigDecimal fxRate) {
        Objects.requireNonNull(fxRate, "fxRate must not be null");
        if (fxRate.signum() <= 0) {
            throw new IllegalArgumentException("FX rate must be positive, got: " + fxRate.toPlainString());
        }
    }

    /**
     * Result of converting a {@link Money} value at an FX rate using {@link RoundingMode#HALF_EVEN}.
     *
     * @param converted rounded target currency amount in integer minor units
     * @param roundingDust exact unrounded remainder ({@code exactMinor - convertedMinor}) in target minor units
     */
    public record ConversionResult(Money converted, BigDecimal roundingDust) {
        public ConversionResult {
            Objects.requireNonNull(converted, "converted must not be null");
            Objects.requireNonNull(roundingDust, "roundingDust must not be null");
        }
    }
}
