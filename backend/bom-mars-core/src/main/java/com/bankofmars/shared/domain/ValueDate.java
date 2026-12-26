package com.bankofmars.shared.domain;

import java.time.LocalDate;
import java.util.Objects;

/**
 * Immutable dual-calendar value date assigned once at transaction creation (ADR-007).
 *
 * @param earthDate Earth UTC business date
 * @param msdValueDate integer Mars Sol Date assigned by the cut-off function
 * @param cutoffRuleVersion version identifier of the cut-off rule applied (e.g., {@value #DEFAULT_CUTOFF_RULE_VERSION})
 */
public record ValueDate(LocalDate earthDate, long msdValueDate, String cutoffRuleVersion) {

    public static final String DEFAULT_CUTOFF_RULE_VERSION = "MTC_1800_V1";

    public ValueDate {
        Objects.requireNonNull(earthDate, "earthDate must not be null");
        Objects.requireNonNull(cutoffRuleVersion, "cutoffRuleVersion must not be null");
        if (cutoffRuleVersion.isBlank()) {
            throw new IllegalArgumentException("cutoffRuleVersion must not be blank");
        }
    }
}
