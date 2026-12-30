package com.bankofmars.earth.wire;

import static org.assertj.core.api.Assertions.assertThat;

import com.bankofmars.earth.fault.EarthFaultController;
import com.bankofmars.wire.envelope.Planet;
import com.bankofmars.wire.envelope.WireEnvelope;
import com.bankofmars.wire.envelope.WireEnvelopeCodec;
import com.bankofmars.wire.envelope.WireMessageKind;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class EarthWireControllerTest {

    @Test
    void rejectsPayloadHashMismatchBeforeTouchingDb() {
        EarthWireController controller = new EarthWireController(null, null, Optional.empty());
        WireEnvelope valid = WireEnvelope.builder()
                .originPlanet(Planet.MARS)
                .messageSeq(1L)
                .earthRef("bom-m2e-tamper-test")
                .kind(WireMessageKind.MARS_TO_EARTH_PAYMENT)
                .priority(30)
                .departedAtUtc(Instant.parse("2026-12-24T17:15:00Z"))
                .distanceKm(146_460_000L)
                .modelledOwltMs(488_540)
                .amountMinor(15_000L)
                .currency("UNI")
                .settlementCurrency("USD")
                .fxRate("1.00000000")
                .toEarthAccountRef("tok_ext_1234")
                .keyId("mars-ed25519-2026-q4")
                .build();
        // Flip the hash to simulate tampered payload
        WireEnvelope tampered = new WireEnvelope(
                valid.envelopeVersion(), valid.originPlanet(), valid.messageSeq(), valid.earthRef(),
                valid.kind(), valid.priority(), valid.departedAtUtc(), valid.distanceKm(),
                valid.modelledOwltMs(), valid.amountMinor(), valid.currency(), valid.settlementCurrency(),
                valid.fxRate(), valid.toEarthAccountRef(), "0".repeat(64), valid.keyId(),
                valid.signatureB64(), valid.ackForSeq(), valid.ackStatus(), valid.metadata());

        var res = controller.receive(WireEnvelopeCodec.toJson(tampered));
        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(res.getBody()).isNotNull();
        assertThat(res.getBody().ackStatus()).isEqualTo("HASH_MISMATCH");
    }

    @Test
    void defersDuringForcedMoratoriumAndFailsPoisonPill() {
        EarthFaultController faults = new EarthFaultController();
        faults.update(new EarthFaultController.FaultConfig(0, 0, 0, true, Set.of()));
        EarthWireController controller = new EarthWireController(null, null, Optional.of(faults));

        WireEnvelope valid = WireEnvelope.builder()
                .originPlanet(Planet.MARS)
                .messageSeq(2L)
                .earthRef("bom-m2e-moratorium")
                .kind(WireMessageKind.MARS_TO_EARTH_PAYMENT)
                .priority(30)
                .departedAtUtc(Instant.parse("2026-12-24T17:15:00Z"))
                .distanceKm(146_460_000L)
                .modelledOwltMs(488_540)
                .amountMinor(15_000L)
                .currency("UNI")
                .settlementCurrency("USD")
                .fxRate("1.00000000")
                .toEarthAccountRef("tok_ext_1234")
                .keyId("mars-ed25519-2026-q4")
                .build();

        var res = controller.receive(WireEnvelopeCodec.toJson(valid));
        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(res.getBody()).isNotNull();
        assertThat(res.getBody().status()).isEqualTo("MORATORIUM");

        faults.update(new EarthFaultController.FaultConfig(0, 0, 0, false, Set.of("bom-m2e-moratorium")));
        var poisonRes = controller.receive(WireEnvelopeCodec.toJson(valid));
        assertThat(poisonRes.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(poisonRes.getBody()).isNotNull();
        assertThat(poisonRes.getBody().ackStatus()).isEqualTo("INJECTED_FAULT");
    }
}
