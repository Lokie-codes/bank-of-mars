package com.bankofmars.shared.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class ValueDateTest {

    @Test
    void constructsValidValueDate() {
        LocalDate earthDate = LocalDate.of(2026, 12, 24);
        ValueDate valueDate = new ValueDate(earthDate, 54382L, ValueDate.DEFAULT_CUTOFF_RULE_VERSION);

        assertEquals(earthDate, valueDate.earthDate());
        assertEquals(54382L, valueDate.msdValueDate());
        assertEquals("MTC_1800_V1", valueDate.cutoffRuleVersion());
    }

    @Test
    void rejectsNullOrBlankFields() {
        LocalDate earthDate = LocalDate.of(2026, 12, 24);
        assertThrows(NullPointerException.class, () -> new ValueDate(null, 54382L, "MTC_1800_V1"));
        assertThrows(NullPointerException.class, () -> new ValueDate(earthDate, 54382L, null));
        assertThrows(IllegalArgumentException.class, () -> new ValueDate(earthDate, 54382L, ""));
        assertThrows(IllegalArgumentException.class, () -> new ValueDate(earthDate, 54382L, "   "));
    }
}
