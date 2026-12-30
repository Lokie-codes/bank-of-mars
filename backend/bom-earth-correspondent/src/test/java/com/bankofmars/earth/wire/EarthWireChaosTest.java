package com.bankofmars.earth.wire;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bankofmars.earth.fault.EarthFaultController;
import com.bankofmars.wire.envelope.Planet;
import com.bankofmars.wire.envelope.WireEnvelope;
import com.bankofmars.wire.envelope.WireEnvelopeCodec;
import com.bankofmars.wire.envelope.WireMessageKind;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/**
 * Destructive & fault-injection tests for Earth correspondent wire & fault controllers.
 */
class EarthWireChaosTest {

    private static final Instant NOW = Instant.parse("2026-12-24T17:15:00Z");

    @Test
    void rejectsMalformedBlankAndInjectedJsonPayloads() {
        EarthWireController controller = new EarthWireController(null, null, Optional.empty());

        for (String bad : List.of("", "{malformed", "{\"originPlanet\":\"MARS\",\"email\":\"leak@mars.local\"}")) {
            var res = controller.receive(bad);
            assertThat(res.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(res.getBody()).isNotNull();
            assertThat(res.getBody().status()).isEqualTo("REJECTED");
        }
    }

    @Test
    void faultControllerHandlesConcurrentUpdatesAndPoisonPillIsolation() throws Exception {
        EarthFaultController faults = new EarthFaultController();
        EarthWireController controller = new EarthWireController(null, null, Optional.of(faults));

        faults.update(new EarthFaultController.FaultConfig(0, 0, 0, false, Set.of("bom-poison-1", "bom-poison-2")));

        WireEnvelope poison = validEnvelope(1L, "bom-poison-1");
        var poisonRes = controller.receive(WireEnvelopeCodec.toJson(poison));
        assertThat(poisonRes.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(poisonRes.getBody()).isNotNull();
        assertThat(poisonRes.getBody().ackStatus()).isEqualTo("INJECTED_FAULT");

        // Healthy envelope should NOT match poison-pill set
        assertThat(faults.shouldFail("bom-healthy-1")).isFalse();

        // Concurrent failNextN decrements atomically with zero over-failure
        faults.update(new EarthFaultController.FaultConfig(0, 0, 5, false, Set.of()));
        int failedCount = 0;
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<Boolean>> futures = new ArrayList<>();
            for (int i = 0; i < 20; i++) {
                final String ref = "bom-conc-" + i;
                futures.add(pool.submit(() -> faults.shouldFail(ref)));
            }
            for (Future<Boolean> f : futures) {
                if (f.get()) {
                    failedCount++;
                }
            }
        }
        assertThat(failedCount).isEqualTo(5);
    }

    @Test
    void moratoriumDefersWith503AndClampsNegativeAndOverflowFaultParams() {
        EarthFaultController faults = new EarthFaultController();
        var clamped = faults.update(new EarthFaultController.FaultConfig(-50, 999_999, -3, true, Set.of()));
        assertThat(clamped.dropAckPct()).isEqualTo(0);
        assertThat(clamped.forceMoratorium()).isTrue();

        EarthWireController controller = new EarthWireController(null, null, Optional.of(faults));
        var res = controller.receive(WireEnvelopeCodec.toJson(validEnvelope(5L, "bom-morat-5")));
        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(res.getBody()).isNotNull();
        assertThat(res.getBody().status()).isEqualTo("MORATORIUM");
        assertThat(res.getBody().ackStatus()).isEqualTo("DEFERRED");
    }

    private static WireEnvelope validEnvelope(long seq, String ref) {
        return WireEnvelope.builder()
                .originPlanet(Planet.MARS)
                .messageSeq(seq)
                .earthRef(ref)
                .kind(WireMessageKind.MARS_TO_EARTH_PAYMENT)
                .priority(30)
                .departedAtUtc(NOW)
                .distanceKm(146_460_000L)
                .modelledOwltMs(488_540)
                .amountMinor(10_000L)
                .currency("UNI")
                .settlementCurrency("USD")
                .fxRate("1.00000000")
                .toEarthAccountRef("tok_ext_1234")
                .keyId("mars-ed25519-2026-q4")
                .build();
    }
}
