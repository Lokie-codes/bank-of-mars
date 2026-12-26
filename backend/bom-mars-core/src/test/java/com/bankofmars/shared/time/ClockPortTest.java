package com.bankofmars.shared.time;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class ClockPortTest {

    @Test
    void fixedClockReturnsImmutableConfiguredInstantInUtc() {
        Instant fixedInstant = Instant.parse("2026-12-24T17:04:00.123456789Z");
        FixedClockAdapter clockPort = new FixedClockAdapter(fixedInstant);

        assertEquals(fixedInstant, clockPort.now());
        assertEquals(fixedInstant, clockPort.now());

        Clock javaClock = clockPort.asJavaClock();
        assertSame(javaClock, clockPort.asJavaClock());
        assertEquals(ZoneOffset.UTC, javaClock.getZone());
        assertEquals(fixedInstant, javaClock.instant());
        assertEquals(new FixedClockAdapter(fixedInstant), clockPort);
        assertEquals(new FixedClockAdapter(fixedInstant).hashCode(), clockPort.hashCode());
    }

    @Test
    void fixedClockRejectsNullInstant() {
        assertThrows(NullPointerException.class, () -> new FixedClockAdapter(null));
    }

    @Test
    void systemClockReturnsUtcClockCloseToNow() {
        SystemClockAdapter clockPort = new SystemClockAdapter();
        Instant before = Instant.now();
        Instant observed = clockPort.now();
        Instant after = Instant.now();

        assertEquals(ZoneOffset.UTC, clockPort.asJavaClock().getZone());
        assertFalse(observed.isBefore(before));
        assertFalse(observed.isAfter(after));
        assertTrue(clockPort.asJavaClock().instant().compareTo(before) >= 0);
    }
}
