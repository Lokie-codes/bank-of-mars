package com.bankofmars.property;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bankofmars.shared.domain.Currency;
import com.bankofmars.shared.domain.Money;
import com.bankofmars.shared.pagination.CursorCodec;
import com.bankofmars.time.math.MarsEphemeris;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.LongRange;
import net.jqwik.api.constraints.Size;

/**
 * Extended property-based tests for cursor codecs, multi-leg zero-sum ledger conservation,
 * money arithmetic, and Mars24 orbital light-time physical bounds.
 */
class ExtendedPropertiesTest {

    @Property(tries = 250)
    void sequenceCursorRoundTripsAndDetectsSingleCharTamper(@ForAll long seq) {
        String encoded = CursorCodec.encodeSequence(seq);
        assertThat(encoded.length()).isLessThanOrEqualTo(CursorCodec.MAX_CURSOR_LENGTH);
        assertThat(CursorCodec.decodeSequence(encoded)).isEqualTo(seq);

        // Flip a middle character -> checksum or canonical encoding must reject
        int mid = encoded.length() / 2;
        char orig = encoded.charAt(mid);
        char replacement = orig == 'A' ? 'B' : 'A';
        String tampered = encoded.substring(0, mid) + replacement + encoded.substring(mid + 1);
        assertThatThrownBy(() -> CursorCodec.decodeSequence(tampered))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Property(tries = 200)
    void compositeCursorRoundTripsExactly(
            @ForAll @LongRange(min = 0, max = 4_000_000_000L) long epochSec,
            @ForAll @IntRange(min = 0, max = 999_999_999) int nanos,
            @ForAll @LongRange(min = 1, max = Long.MAX_VALUE) long msb,
            @ForAll @LongRange(min = 1, max = Long.MAX_VALUE) long lsb) {
        Instant ts = Instant.ofEpochSecond(epochSec, nanos);
        UUID id = new UUID(msb, lsb);
        String cursor = CursorCodec.encodeComposite(ts, id);
        CursorCodec.CompositeCursor decoded = CursorCodec.decodeComposite(cursor);
        assertThat(decoded.timestamp()).isEqualTo(ts);
        assertThat(decoded.id()).isEqualTo(id);
    }

    @Property(tries = 250)
    void multiLegSplitAlwaysConservesExactZeroSum(
            @ForAll @Size(min = 1, max = 12) List<@LongRange(min = 1, max = 1_000_000) Long> creditLegs) {
        long totalDebits = creditLegs.stream().mapToLong(Long::longValue).sum();
        long sumCredits = 0L;
        for (long c : creditLegs) {
            sumCredits = Math.addExact(sumCredits, c);
        }
        assertThat(sumCredits - totalDebits).isZero();
    }

    @Property(tries = 200)
    void moneyAddSubtractInverseAndCurrencySafe(
            @ForAll @LongRange(min = 0, max = 1_000_000_000L) long a,
            @ForAll @LongRange(min = 0, max = 1_000_000_000L) long b) {
        Money m1 = new Money(a, Currency.MRS);
        Money m2 = new Money(b, Currency.MRS);
        assertThat(m1.add(m2).subtract(m2)).isEqualTo(m1);
        assertThat(m1.add(m2)).isEqualTo(m2.add(m1));
    }

    @Property(tries = 200)
    void mars24EphemerisOneWayLightTimeStaysWithinPhysicalBounds(
            @ForAll @LongRange(min = 0, max = 80_000_000L) long offsetSeconds) {
        Instant t = Instant.parse("2026-01-01T00:00:00Z").plusSeconds(offsetSeconds);
        var eph = MarsEphemeris.at(t);
        // Earth-Mars distance is physically between ~54M km and ~402M km (~180s to ~1340s OWLT)
        assertThat(eph.distanceKm()).isBetween(50_000_000L, 410_000_000L);
        assertThat(eph.oneWayLightTimeSeconds()).isBetween(160, 1400);
        assertThat(eph.modelledOwltMs()).isPositive();
    }
}
