package com.bankofmars.time.math;

/**
 * Seeded Mars colonies matching {@code docs/db/schema.sql} and {@code ADR-007}.
 * Airy-0 prime meridian (0.0°E) lies in Sinus Meridiani — not Gale Crater.
 */
public enum MarsColony {
    GALE("Gale Crater", 137.4417, -4.50),
    HELLAS("Hellas Planitia", 70.5000, -7.15),
    OLYMPUS("Olympus Mons", 226.2000, 21.90);

    private final String displayName;
    private final double eastLongitudeDeg;
    private final double elevationKm;

    MarsColony(String displayName, double eastLongitudeDeg, double elevationKm) {
        this.displayName = displayName;
        this.eastLongitudeDeg = eastLongitudeDeg;
        this.elevationKm = elevationKm;
    }

    public String displayName() {
        return displayName;
    }

    public double eastLongitudeDeg() {
        return eastLongitudeDeg;
    }

    public double elevationKm() {
        return elevationKm;
    }

    /** Offset east of Airy-0 in Mars hours ({@code eastLongitudeDeg / 15}). */
    public double offsetMarsHours() {
        return eastLongitudeDeg / 15.0;
    }
}
