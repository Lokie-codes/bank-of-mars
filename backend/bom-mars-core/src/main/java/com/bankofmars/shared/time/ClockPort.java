package com.bankofmars.shared.time;

import java.time.Clock;
import java.time.Instant;

/**
 * Injectable UTC clock port (ADR-002, ADR-007).
 *
 * <p>Domain modules must consume this port instead of calling {@code Instant.now()} or
 * {@code LocalDate.now()} directly.
 */
public interface ClockPort {

    Instant now();

    Clock asJavaClock();
}
