package com.bankofmars.time.math;

import static com.bankofmars.time.math.Mars24Constants.*;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure, stateless, timezone-independent Mars24 time engine (Allison & McEwen 2000).
 * Zero calls to system clocks; every method operates strictly on caller-supplied UTC instants.
 */
public final class Mars24Calculator {

    private static final Pattern LEAP_SECOND_ISO = Pattern.compile(
            "^([0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}):60(\\.[0-9]+)?(Z|[+-][0-9]{2}:[0-9]{2})$");

    private Mars24Calculator() {}

    public static double utcToMsd(Instant utc) {
        Objects.requireNonNull(utc, "utc must not be null");
        double utcMs = utc.getEpochSecond() * 1000.0 + (utc.getNano() / 1_000_000.0);
        double jdUtc = JD_UNIX_EPOCH + utcMs / MS_PER_DAY;
        double jdTt = jdUtc + TT_MINUS_UTC_SECONDS / 86_400.0;
        return (jdTt - MSD_EPOCH_JD_TT) / EARTH_TO_MARS_SECOND_RATIO + MSD_OFFSET - MSD_CORRECTION;
    }

    public static Instant instantFromMsd(double msd) {
        double jdTt = (msd - MSD_OFFSET + MSD_CORRECTION) * EARTH_TO_MARS_SECOND_RATIO + MSD_EPOCH_JD_TT;
        double jdUtc = jdTt - TT_MINUS_UTC_SECONDS / 86_400.0;
        double utcMs = (jdUtc - JD_UNIX_EPOCH) * MS_PER_DAY;
        return Instant.ofEpochMilli(Math.round(utcMs));
    }

    public static MarsInstant toMarsInstant(Instant utc) {
        Objects.requireNonNull(utc, "utc must not be null");
        double msd = utcToMsd(utc);
        long msdFloor = (long) Math.floor(msd);
        double fraction = msd - msdFloor;
        if (fraction >= 1.0) {
            msdFloor += 1;
            fraction -= 1.0;
        } else if (fraction < 0.0) {
            msdFloor -= 1;
            fraction += 1.0;
        }
        double mtcHours = fraction * 24.0;
        long mtcMs = (long) Math.floor(fraction * MS_PER_DAY) % MS_PER_DAY;
        String mtcFormatted = formatMarsClockNearest(mtcHours);
        String mtcExact = formatClockExactMs(mtcMs);

        Map<String, String> lmsts = new LinkedHashMap<>();
        for (MarsColony colony : MarsColony.values()) {
            double lmstHours = normalizeHours(mtcHours + colony.offsetMarsHours());
            lmsts.put(colony.name(), formatMarsClockNearest(lmstHours));
        }
        return new MarsInstant(utc, msd, msdFloor, mtcMs, mtcFormatted, mtcExact, lmsts);
    }

    /**
     * Pure half-open value-date cut-off ({@code MTC_1800_V1}):
     * {@code mtc < 18:00:00.000 -> floor(MSD)}, {@code mtc >= 18:00:00.000 -> floor(MSD) + 1}.
     */
    public static CutoffAssignment assignValueDate(Instant utc) {
        MarsInstant mi = toMarsInstant(utc);
        boolean afterCutoff = mi.mtcMs() >= CUTOFF_MTC_MS;
        long msdValueDate = afterCutoff ? mi.msdFloor() + 1 : mi.msdFloor();
        long nextCutoffMsd = afterCutoff ? mi.msdFloor() + 1 : mi.msdFloor();
        Instant nextCutoffUtc = computeCutoffUtc(nextCutoffMsd);
        LocalDate earthDate = utc.atOffset(ZoneOffset.UTC).toLocalDate();
        return new CutoffAssignment(earthDate, msdValueDate, afterCutoff, CUTOFF_RULE_VERSION, nextCutoffUtc, mi);
    }

    /**
     * Exact smallest UTC epoch millisecond whose {@code utcToMsd(t) >= msdFloor + 0.75}.
     */
    public static Instant computeCutoffUtc(long msdFloor) {
        double targetMsd = msdFloor + CUTOFF_SOL_FRACTION;
        long candidateMs = instantFromMsd(targetMsd).toEpochMilli();
        while (utcToMsd(Instant.ofEpochMilli(candidateMs)) < targetMsd) {
            candidateMs += 1;
        }
        while (utcToMsd(Instant.ofEpochMilli(candidateMs - 1)) >= targetMsd) {
            candidateMs -= 1;
        }
        return Instant.ofEpochMilli(candidateMs);
    }

    /**
     * Parses RFC 3339 UTC strings and clamps leap-second {@code :60} timestamps to the
     * following POSIX second boundary ({@code :59 + 1s}) per ADR-007.
     */
    public static Instant parseUtcClampingLeapSecond(String iso) {
        Objects.requireNonNull(iso, "iso must not be null");
        String trimmed = iso.trim();
        Matcher matcher = LEAP_SECOND_ISO.matcher(trimmed);
        if (matcher.matches()) {
            String clamped = matcher.group(1) + ":59" + matcher.group(3);
            return Instant.parse(clamped).plusSeconds(1);
        }
        return Instant.parse(trimmed);
    }

    public static String formatClockMs(long msOfDay) {
        long normalized = Math.floorMod(msOfDay, MS_PER_DAY);
        long totalSeconds = Math.round(normalized / 1000.0) % 86_400L;
        long h = totalSeconds / 3_600L;
        long m = (totalSeconds % 3_600L) / 60L;
        long s = totalSeconds % 60L;
        return String.format("%02d:%02d:%02d", h, m, s);
    }

    /** Exact floored millisecond clock (never rounds upward across 18:00:00.000). */
    public static String formatClockExactMs(long msOfDay) {
        long normalized = Math.floorMod(msOfDay, MS_PER_DAY);
        long h = normalized / 3_600_000L;
        long m = (normalized % 3_600_000L) / 60_000L;
        long s = (normalized % 60_000L) / 1_000L;
        long ms = normalized % 1_000L;
        return String.format("%02d:%02d:%02d.%03d", h, m, s, ms);
    }

    private static String formatMarsClockNearest(double hours) {
        double normalized = normalizeHours(hours);
        long totalSeconds = Math.round(normalized * 3_600.0) % 86_400L;
        long h = totalSeconds / 3_600L;
        long m = (totalSeconds % 3_600L) / 60L;
        long s = totalSeconds % 60L;
        return String.format("%02d:%02d:%02d", h, m, s);
    }

    private static double normalizeHours(double hours) {
        return ((hours % 24.0) + 24.0) % 24.0;
    }
}
