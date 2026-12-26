package com.bankofmars.shared.time;

import java.time.Clock;
import java.time.Instant;

/**
 * Single approved production {@link ClockPort} adapter backed by {@link Clock#systemUTC()} (ADR-002).
 */
public final class SystemClockAdapter implements ClockPort {

    private static final Clock SYSTEM_UTC = Clock.systemUTC();

    @Override
    public Instant now() {
        return Instant.now();
    }

    @Override
    public Clock asJavaClock() {
        return SYSTEM_UTC;
    }
}
