package com.bankofmars.settlement.wire;

import static org.assertj.core.api.Assertions.assertThat;

import com.bankofmars.wire.envelope.Planet;
import com.bankofmars.wire.envelope.WireEnvelope;
import com.bankofmars.wire.envelope.WireEnvelopeCodec;
import com.bankofmars.wire.envelope.WireMessageKind;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class MarsWireAckControllerTest {

    @Test
    void rejectsMalformedEnvelopeAndMissingEarthRef() {
        MarsWireAckController controller = new MarsWireAckController(null);

        var badJson = controller.receiveAck("{not-valid-json");
        assertThat(badJson.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(badJson.getBody()).isNotNull();
        assertThat(badJson.getBody().status()).isEqualTo("MALFORMED_ENVELOPE");

        WireEnvelope valid = WireEnvelope.builder()
                .originPlanet(Planet.EARTH)
                .messageSeq(1L)
                .earthRef("bom-m2e-valid-ref")
                .kind(WireMessageKind.SETTLEMENT_ACK)
                .priority(30)
                .departedAtUtc(Instant.parse("2026-12-24T17:15:00Z"))
                .distanceKm(146_460_000L)
                .modelledOwltMs(488_540)
                .ackForSeq(1L)
                .ackStatus("EARTH_RECEIVED")
                .keyId("earth-ed25519-2026-q4")
                .build();
        String blankRefJson = WireEnvelopeCodec.toJson(valid).replace("\"bom-m2e-valid-ref\"", "\" \"");

        var missingRef = controller.receiveAck(blankRefJson);
        assertThat(missingRef.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(missingRef.getBody()).isNotNull();
        assertThat(missingRef.getBody().status()).isIn("MALFORMED_ENVELOPE", "MISSING_EARTH_REF");
    }

    @Test
    void rejectsPayloadHashMismatchBeforeCallingAckService() {
        MarsWireAckController controller = new MarsWireAckController(null);
        WireEnvelope valid = WireEnvelope.builder()
                .originPlanet(Planet.EARTH)
                .messageSeq(2L)
                .earthRef("bom-m2e-ack-tamper")
                .kind(WireMessageKind.SETTLEMENT_ACK)
                .priority(30)
                .departedAtUtc(Instant.parse("2026-12-24T17:20:00Z"))
                .distanceKm(146_460_000L)
                .modelledOwltMs(488_540)
                .ackForSeq(2L)
                .ackStatus("EARTH_RECEIVED")
                .keyId("earth-ed25519-2026-q4")
                .build();
        WireEnvelope tampered = new WireEnvelope(
                valid.envelopeVersion(), valid.originPlanet(), valid.messageSeq(), valid.earthRef(),
                valid.kind(), valid.priority(), valid.departedAtUtc(), valid.distanceKm(),
                valid.modelledOwltMs(), valid.amountMinor(), valid.currency(), valid.settlementCurrency(),
                valid.fxRate(), valid.toEarthAccountRef(), "f".repeat(64), valid.keyId(),
                valid.signatureB64(), valid.ackForSeq(), valid.ackStatus(), valid.metadata());

        var res = controller.receiveAck(WireEnvelopeCodec.toJson(tampered));
        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(res.getBody()).isNotNull();
        assertThat(res.getBody().status()).isEqualTo("HASH_MISMATCH");
    }
}
