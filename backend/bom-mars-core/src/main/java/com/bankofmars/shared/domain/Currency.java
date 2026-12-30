package com.bankofmars.shared.domain;

/**
 * Supported ledger and settlement currencies (ADR-001).
 *
 * <p>{@link #UNI} (Universal Credit) is an explicit <strong>non-ISO 4217</strong> private ticker
 * (1 UNI = 100 cents). {@link #USD} and {@link #GBP} are official ISO 4217 codes.
 */
public enum Currency {
    UNI("Universal Credit", false, 2),
    USD("US Dollar", true, 2),
    GBP("British Pound", true, 2);

    private final String displayName;
    private final boolean iso4217;
    private final int minorUnitDigits;

    Currency(String displayName, boolean iso4217, int minorUnitDigits) {
        this.displayName = displayName;
        this.iso4217 = iso4217;
        this.minorUnitDigits = minorUnitDigits;
    }

    public String code() {
        return name();
    }

    public String displayName() {
        return displayName;
    }

    public boolean isIso4217() {
        return iso4217;
    }

    public int minorUnitDigits() {
        return minorUnitDigits;
    }
}
