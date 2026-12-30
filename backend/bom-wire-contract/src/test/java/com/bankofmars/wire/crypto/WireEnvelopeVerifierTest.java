package com.bankofmars.wire.crypto;

import static org.assertj.core.api.Assertions.assertThat;

import com.bankofmars.wire.crypto.WireEnvelopeVerifier.RejectionReason;
import com.bankofmars.wire.envelope.Planet;
import com.bankofmars.wire.envelope.WireEnvelope;
import com.bankofmars.wire.envelope.WireMessageKind;
import java.security.KeyPair;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class WireEnvelopeVerifierTest {

    private static final Instant NOW = Instant.parse("2026-12-24T17:15:00Z");

    private static WireEnvelope signedEnvelope(KeyPair kp, String keyId) {
        WireEnvelope unsigned = WireEnvelope.builder()
                .originPlanet(Planet.MARS)
                .messageSeq(42L)
                .earthRef("bom-m2e-test-42")
                .kind(WireMessageKind.MARS_TO_EARTH_PAYMENT)
                .priority(30)
                .departedAtUtc(NOW)
                .distanceKm(146_460_000L)
                .modelledOwltMs(488_540L)
                .amountMinor(15_000L)
                .currency("UNI")
                .settlementCurrency("USD")
                .fxRate("1.00000000")
                .toEarthAccountRef("tok_test_dest")
                .keyId(keyId)
                .build();
        String sig = Ed25519Signer.signBase64(kp.getPrivate(), unsigned.signingPayloadBytes());
        return unsigned.withSignature(sig);
    }

    private static SigningKeyRecord keyRecord(KeyPair kp, String keyId, KeyStatus status, Instant validFrom, Instant verifyUntil) {
        return new SigningKeyRecord(
                keyId, "MARS", "Ed25519", Ed25519KeyCodec.encodePublicKey(kp.getPublic()),
                status, validFrom, verifyUntil);
    }

    @Test
    void validEnvelopeAndSignaturePass() {
        KeyPair kp = Ed25519KeyCodec.generateKeyPair();
        WireEnvelope env = signedEnvelope(kp, "mars-ed25519-k1");
        SigningKeyRecord rec = keyRecord(kp, "mars-ed25519-k1", KeyStatus.ACTIVE,
                NOW.minus(Duration.ofDays(1)), NOW.plus(Duration.ofDays(30)));

        assertThat(WireEnvelopeVerifier.validateIntegrity(env)).isEmpty();
        assertThat(WireEnvelopeVerifier.verifySignature(env, Optional.of(rec), NOW, true)).isEmpty();
    }

    @Test
    void verifyOnlyKeyRemainsValidInsideOverlapWindow() {
        KeyPair kp = Ed25519KeyCodec.generateKeyPair();
        WireEnvelope env = signedEnvelope(kp, "mars-ed25519-old");
        SigningKeyRecord rec = keyRecord(kp, "mars-ed25519-old", KeyStatus.VERIFY_ONLY,
                NOW.minus(Duration.ofDays(30)), NOW.plus(Duration.ofDays(21)));

        assertThat(WireEnvelopeVerifier.verifySignature(env, Optional.of(rec), NOW, true)).isEmpty();
    }

    @Test
    void unknownKeyFailsClosedWhenRequiredAndPassesOnlyWhenOptedOut() {
        KeyPair kp = Ed25519KeyCodec.generateKeyPair();
        WireEnvelope env = signedEnvelope(kp, "mars-unknown");

        assertThat(WireEnvelopeVerifier.verifySignature(env, Optional.empty(), NOW, true))
                .contains(RejectionReason.UNKNOWN_KEY_ID);
        assertThat(RejectionReason.UNKNOWN_KEY_ID.httpStatus()).isEqualTo(401);
        assertThat(WireEnvelopeVerifier.verifySignature(env, Optional.empty(), NOW, false)).isEmpty();
    }

    @Test
    void expiredOrRetiredKeyRejected() {
        KeyPair kp = Ed25519KeyCodec.generateKeyPair();
        WireEnvelope env = signedEnvelope(kp, "mars-exp");
        SigningKeyRecord expired = keyRecord(kp, "mars-exp", KeyStatus.VERIFY_ONLY,
                NOW.minus(Duration.ofDays(60)), NOW.minus(Duration.ofSeconds(1)));
        SigningKeyRecord retired = keyRecord(kp, "mars-exp", KeyStatus.RETIRED,
                NOW.minus(Duration.ofDays(10)), NOW.plus(Duration.ofDays(10)));

        assertThat(WireEnvelopeVerifier.verifySignature(env, Optional.of(expired), NOW, true))
                .contains(RejectionReason.KEY_NOT_VALID_FOR_TIME);
        assertThat(WireEnvelopeVerifier.verifySignature(env, Optional.of(retired), NOW, true))
                .contains(RejectionReason.KEY_NOT_VALID_FOR_TIME);
    }

    @Test
    void missingOrWrongSignatureRejected() {
        KeyPair kp1 = Ed25519KeyCodec.generateKeyPair();
        KeyPair kp2 = Ed25519KeyCodec.generateKeyPair();
        WireEnvelope env = signedEnvelope(kp1, "mars-k1");
        SigningKeyRecord wrongKey = keyRecord(kp2, "mars-k1", KeyStatus.ACTIVE,
                NOW.minus(Duration.ofDays(1)), NOW.plus(Duration.ofDays(30)));
        SigningKeyRecord rightKey = keyRecord(kp1, "mars-k1", KeyStatus.ACTIVE,
                NOW.minus(Duration.ofDays(1)), NOW.plus(Duration.ofDays(30)));

        assertThat(WireEnvelopeVerifier.verifySignature(env, Optional.of(wrongKey), NOW, true))
                .contains(RejectionReason.INVALID_SIGNATURE);

        WireEnvelope unsigned = WireEnvelope.builder()
                .originPlanet(Planet.MARS)
                .messageSeq(1L)
                .earthRef("bom-m2e-unsigned")
                .kind(WireMessageKind.MARS_TO_EARTH_PAYMENT)
                .priority(30)
                .departedAtUtc(NOW)
                .distanceKm(146_460_000L)
                .modelledOwltMs(488_540L)
                .amountMinor(100L)
                .currency("UNI")
                .settlementCurrency("USD")
                .fxRate("1.00000000")
                .toEarthAccountRef("tok_test_dest")
                .keyId("mars-k1")
                .build();
        assertThat(WireEnvelopeVerifier.verifySignature(unsigned, Optional.of(rightKey), NOW, true))
                .contains(RejectionReason.MISSING_SIGNATURE);
    }
}
