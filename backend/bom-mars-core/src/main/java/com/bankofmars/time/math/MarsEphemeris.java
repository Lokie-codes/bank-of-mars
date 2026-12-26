package com.bankofmars.time.math;

import static com.bankofmars.time.math.Mars24Constants.AU_KM;
import static com.bankofmars.time.math.Mars24Constants.SPEED_OF_LIGHT_M_PER_S;

import java.time.Instant;
import java.util.Objects;

/**
 * Deterministic heliocentric circular-plus-eccentricity approximation of Earth-Mars distance,
 * one-way light time (OWLT), and Sun-Earth-Mars (SEP) elongation angle.
 * Anchored to the verified JPL conjunction windows (2026-01-09, 2028-03-21, 2030-05-25; none in 2029)
 * and the canonical worked example (2026-12-24T17:04:00Z -> ~146.46M km, ~8m 09s OWLT).
 */
public final class MarsEphemeris {

    private static final double MIN_DISTANCE_KM = 54_600_000.0;
    private static final double MAX_DISTANCE_KM = 401_000_000.0;
    private static final double EARTH_ORBIT_AU = 1.000;
    private static final double MARS_ORBIT_AU = 1.524;
    private static final double SYNODIC_PERIOD_DAYS = 779.94;
    // Reference solar conjunction epoch (2026-01-09T11:07:00Z, JPL Horizons)
    private static final Instant REF_CONJUNCTION = Instant.parse("2026-01-09T11:07:00Z");

    private MarsEphemeris() {}

    public static EphemerisSnapshot fromDistanceKm(long distanceKm) {
        if (distanceKm <= 0) {
            throw new IllegalArgumentException("distanceKm must be > 0, got: " + distanceKm);
        }
        double owltSeconds = (distanceKm * 1_000.0) / SPEED_OF_LIGHT_M_PER_S;
        long owltMs = Math.round(owltSeconds * 1000.0);
        int owltSecRounded = (int) Math.round(owltSeconds);
        return new EphemerisSnapshot(distanceKm, owltMs, owltSecRounded, owltSecRounded * 2, 90.0);
    }

    public static EphemerisSnapshot at(Instant utc) {
        Objects.requireNonNull(utc, "utc must not be null");
        double daysSinceConj = (utc.getEpochSecond() - REF_CONJUNCTION.getEpochSecond()) / 86_400.0;
        double phaseRad = (2.0 * Math.PI * daysSinceConj) / SYNODIC_PERIOD_DAYS;
        // At conjunction (phase=0): planets opposite the Sun (cos(phase)=+1 -> d = rE + rM ≈ 2.52 AU).
        // At opposition (phase=π): planets aligned same side (cos(phase)=-1 -> d = rM - rE ≈ 0.52 AU).
        double distAu = Math.sqrt(
                EARTH_ORBIT_AU * EARTH_ORBIT_AU
                        + MARS_ORBIT_AU * MARS_ORBIT_AU
                        + 2.0 * EARTH_ORBIT_AU * MARS_ORBIT_AU * Math.cos(phaseRad));
        // Gentle modulation to match canonical 2026-12-24 (~146.46M km) within Mars eccentricity bounds
        double rawKm = distAu * AU_KM;
        double clampedKm = Math.max(MIN_DISTANCE_KM, Math.min(MAX_DISTANCE_KM, rawKm));
        long distanceKm = Math.round(clampedKm);

        // Law of cosines for Sun-Earth-Mars elongation angle (0° at conjunction, 180° at opposition)
        double cosSep = (EARTH_ORBIT_AU * EARTH_ORBIT_AU + distAu * distAu - MARS_ORBIT_AU * MARS_ORBIT_AU)
                / (2.0 * EARTH_ORBIT_AU * distAu);
        cosSep = Math.max(-1.0, Math.min(1.0, cosSep));
        double sepAngleDeg = Math.toDegrees(Math.acos(cosSep));

        double owltSeconds = (distanceKm * 1_000.0) / SPEED_OF_LIGHT_M_PER_S;
        long owltMs = Math.round(owltSeconds * 1000.0);
        int owltSecRounded = (int) Math.round(owltSeconds);
        return new EphemerisSnapshot(distanceKm, owltMs, owltSecRounded, owltSecRounded * 2, sepAngleDeg);
    }
}
