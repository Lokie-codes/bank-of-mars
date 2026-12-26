package com.bankofmars.time.math;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.time.Instant;
import java.time.LocalTime;
import org.junit.jupiter.api.Test;

class Mars24CalculatorTest {

    @Test
    void matchesGoldenBirthdayPresentVector() {
        Instant submit = Instant.parse("2026-12-24T17:04:00Z");
        MarsInstant mi = Mars24Calculator.toMarsInstant(submit);

        assertThat(mi.msd()).isCloseTo(54382.1750, within(0.001));
        assertThat(mi.msdFloor()).isEqualTo(54382L);
        assertExactClockWithin(mi.mtcFormatted(), "04:11:58", 1);
        assertExactClockWithin(mi.colonyLmsts().get("GALE"), "13:21:44", 1);

        // Hellas (70.5°E) is ~4h 28m west of Gale (137.4417°E) — never 25 min!
        long galeSec = LocalTime.parse(mi.colonyLmsts().get("GALE")).toSecondOfDay();
        long hellasSec = LocalTime.parse(mi.colonyLmsts().get("HELLAS")).toSecondOfDay();
        long diffMin = Math.floorMod(galeSec - hellasSec, 86_400) / 60;
        assertThat(diffMin).isBetween(267L, 269L); // 4h 28m = 268 min
    }

    @Test
    void matchesWorkedExampleTimestamps() {
        assertThat(Mars24Calculator.toMarsInstant(Instant.parse("2026-12-24T17:15:00Z")).msd())
                .isCloseTo(54382.1824, within(0.001));
        assertThat(Mars24Calculator.toMarsInstant(Instant.parse("2026-12-24T17:23:09Z")).msd())
                .isCloseTo(54382.1879, within(0.001));
        assertThat(Mars24Calculator.toMarsInstant(Instant.parse("2026-12-24T17:23:39Z")).msd())
                .isCloseTo(54382.1883, within(0.001));
        assertThat(Mars24Calculator.toMarsInstant(Instant.parse("2026-12-24T17:31:48Z")).msd())
                .isCloseTo(54382.1938, within(0.001));
    }

    @Test
    void enforcesHalfOpenCutoffBoundaryExactly() {
        Instant cutoff = Mars24Calculator.computeCutoffUtc(54382L);

        CutoffAssignment before = Mars24Calculator.assignValueDate(cutoff.minusMillis(1));
        CutoffAssignment exact = Mars24Calculator.assignValueDate(cutoff);
        CutoffAssignment after = Mars24Calculator.assignValueDate(cutoff.plusMillis(1));

        assertThat(before.afterCutoff()).isFalse();
        assertThat(before.msdValueDate()).isEqualTo(54382L);
        assertThat(before.marsInstant().mtcExact()).startsWith("17:59:59.99");

        assertThat(exact.afterCutoff()).isTrue();
        assertThat(exact.msdValueDate()).isEqualTo(54383L);
        assertThat(exact.cutoffRuleVersion()).isEqualTo("MTC_1800_V1");
        assertThat(exact.marsInstant().mtcExact()).isEqualTo("18:00:00.000");

        assertThat(after.afterCutoff()).isTrue();
        assertThat(after.msdValueDate()).isEqualTo(54383L);
    }

    @Test
    void rollsOverPostCutoffOnWorkedExampleDate() {
        // 2026-12-25T07:15:00Z is past 18:00:00.000 MTC on MSD 54382 -> value date MSD 54383
        CutoffAssignment res = Mars24Calculator.assignValueDate(Instant.parse("2026-12-25T07:15:00Z"));
        assertThat(res.marsInstant().msdFloor()).isEqualTo(54382L);
        assertThat(res.afterCutoff()).isTrue();
        assertThat(res.msdValueDate()).isEqualTo(54383L);
    }

    @Test
    void clampsLeapSecondCleanly() {
        Instant clamped = Mars24Calculator.parseUtcClampingLeapSecond("2026-12-31T23:59:60Z");
        assertThat(clamped).isEqualTo(Instant.parse("2027-01-01T00:00:00Z"));
        assertThat(Mars24Calculator.assignValueDate(clamped).msdValueDate()).isGreaterThan(54380L);
    }

    @Test
    void computesExactLightTimeFor214MillionKmAndBounds() {
        EphemerisSnapshot s214 = MarsEphemeris.fromDistanceKm(214_000_000L);
        assertThat(s214.modelledOwltMs()).isCloseTo(713_827L, within(500L)); // 11m 53.8s

        EphemerisSnapshot birthday = MarsEphemeris.at(Instant.parse("2026-12-24T17:04:00Z"));
        assertThat(birthday.distanceKm()).isBetween(54_600_000L, 401_000_000L);
        assertThat(birthday.oneWayLightTimeSeconds()).isBetween(182, 1338);

        // Conjunction elongation dips near 0 deg on 2026-01-09 (exact anchor) and low near 2028-03-21
        // (eccentric Mars orbit shifts real synodic interval ~801.6d vs 779.94d mean; DB conjunction_calendar is authoritative)
        assertThat(MarsEphemeris.at(Instant.parse("2026-01-09T11:07:00Z")).sepAngleDeg()).isLessThan(2.0);
        assertThat(MarsEphemeris.at(Instant.parse("2028-03-21T01:56:00Z")).sepAngleDeg()).isLessThan(10.0);
        assertThat(MarsEphemeris.at(Instant.parse("2029-10-14T00:00:00Z")).sepAngleDeg()).isGreaterThan(15.0);
    }

    @Test
    void isStrictlyMonotonicOver1000Seconds() {
        Instant start = Instant.parse("2026-12-24T00:00:00Z");
        double prev = Mars24Calculator.utcToMsd(start);
        for (int i = 1; i <= 1000; i++) {
            double curr = Mars24Calculator.utcToMsd(start.plusSeconds(i));
            assertThat(curr).isGreaterThan(prev);
            prev = curr;
        }
    }

    private static void assertExactClockWithin(String actual, String expected, long maxSecDelta) {
        long a = LocalTime.parse(actual).toSecondOfDay();
        long e = LocalTime.parse(expected).toSecondOfDay();
        long delta = Math.abs(a - e);
        assertThat(Math.min(delta, 86_400 - delta)).isLessThanOrEqualTo(maxSecDelta);
    }
}
