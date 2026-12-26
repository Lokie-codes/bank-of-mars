package com.bankofmars.shared.time;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Objects;

/**
 * Immutable fixed-instant UTC {@link ClockPort} adapter for deterministic testing and replay.
 */
public final class FixedClockAdapter implements ClockPort {

    private final Instant instant;
    private final Clock clock;

    public FixedClockAdapter(Instant instant) {
        this.instant = Objects.requireNonNull(instant, "instant must not be null");
        this.clock = Clock.fixed(instant, ZoneOffset.UTC);
    }

    @Override
    public Instant now() {
        return instant;
    }

    @Override
    public Clock asJavaClock() {
        return clock;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof FixedClockAdapter that)) {
            return false;
        }
        return instant.equals(that.instant);
    }

    @Override
    public int hashCode() {
        return instant.hashCode();
    }

    @Override
    public String toString() {
        return "FixedClockAdapter[" + instant + "]";
    }
}
