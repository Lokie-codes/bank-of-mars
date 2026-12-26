package com.bankofmars.time.math;

public record EphemerisSnapshot(
        long distanceKm,
        long modelledOwltMs,
        int oneWayLightTimeSeconds,
        int roundTripSeconds,
        double sepAngleDeg
) {}
