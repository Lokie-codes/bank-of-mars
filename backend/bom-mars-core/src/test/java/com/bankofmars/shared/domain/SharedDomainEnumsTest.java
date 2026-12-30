package com.bankofmars.shared.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumSet;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SharedDomainEnumsTest {

    @Test
    void currencyDefinesUniAsNonIso4217AndUsdGbpAsIso4217() {
        assertEquals(EnumSet.of(Currency.UNI, Currency.USD, Currency.GBP), EnumSet.allOf(Currency.class));
        assertFalse(Currency.UNI.isIso4217());
        assertTrue(Currency.USD.isIso4217());
        assertTrue(Currency.GBP.isIso4217());
        assertEquals("UNI", Currency.UNI.code());
        assertEquals("Universal Credit", Currency.UNI.displayName());
        for (Currency currency : Currency.values()) {
            assertEquals(2, currency.minorUnitDigits());
        }
    }

    @Test
    void colonyCodeMatchesSupportedColonies() {
        assertEquals(
                EnumSet.of(ColonyCode.GALE, ColonyCode.HELLAS, ColonyCode.OLYMPUS),
                EnumSet.allOf(ColonyCode.class));
    }

    @Test
    void transferDirectionMatchesCorridors() {
        assertEquals(
                EnumSet.of(
                        TransferDirection.MARS_TO_MARS,
                        TransferDirection.MARS_TO_EARTH,
                        TransferDirection.EARTH_TO_MARS),
                EnumSet.allOf(TransferDirection.class));
    }

    @Test
    void transferStatusHasExactTenCanonicalStates() {
        Set<TransferStatus> expected = EnumSet.of(
                TransferStatus.INITIATED,
                TransferStatus.QUEUED_FOR_EARTH,
                TransferStatus.IN_TRANSIT,
                TransferStatus.RETRYING,
                TransferStatus.EARTH_RECEIVED,
                TransferStatus.SETTLED,
                TransferStatus.CANCELLED,
                TransferStatus.FAILED,
                TransferStatus.REVERSED,
                TransferStatus.DEAD_LETTER);
        assertEquals(10, TransferStatus.values().length);
        assertEquals(expected, EnumSet.allOf(TransferStatus.class));
    }

    @Test
    void priorityTierCodesAndLookupMatchAdr009() {
        assertEquals(10, PriorityTier.MEDICAL_LIFE_SUPPORT.code());
        assertEquals(20, PriorityTier.PAYROLL.code());
        assertEquals(30, PriorityTier.FAMILY_PERSONAL.code());
        assertEquals(50, PriorityTier.COMMERCIAL.code());

        assertEquals(PriorityTier.MEDICAL_LIFE_SUPPORT, PriorityTier.fromCode(10));
        assertEquals(PriorityTier.PAYROLL, PriorityTier.fromCode(20));
        assertEquals(PriorityTier.FAMILY_PERSONAL, PriorityTier.fromCode(30));
        assertEquals(PriorityTier.COMMERCIAL, PriorityTier.fromCode(50));

        assertTrue(PriorityTier.MEDICAL_LIFE_SUPPORT.code() < PriorityTier.PAYROLL.code());
        assertTrue(PriorityTier.PAYROLL.code() < PriorityTier.FAMILY_PERSONAL.code());
        assertTrue(PriorityTier.FAMILY_PERSONAL.code() < PriorityTier.COMMERCIAL.code());
    }

    @ParameterizedTest
    @ValueSource(ints = {-10, 0, 1, 15, 25, 40, 60, 100})
    void priorityTierFromCodeRejectsUnknownCodes(int code) {
        assertThrows(IllegalArgumentException.class, () -> PriorityTier.fromCode(code));
    }

    @Test
    void accountClassNormalSideMatchesAdr004() {
        assertEquals(NormalSide.DEBIT, AccountClass.ASSET.normalSide());
        assertEquals(NormalSide.DEBIT, AccountClass.EXPENSE.normalSide());
        assertEquals(NormalSide.CREDIT, AccountClass.LIABILITY.normalSide());
        assertEquals(NormalSide.CREDIT, AccountClass.EQUITY.normalSide());
        assertEquals(NormalSide.CREDIT, AccountClass.REVENUE.normalSide());
        assertEquals(EnumSet.of(LedgerSide.DEBIT, LedgerSide.CREDIT), EnumSet.allOf(LedgerSide.class));
    }
}
