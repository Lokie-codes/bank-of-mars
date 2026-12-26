package com.bankofmars.wire.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;

class KeyRingTest {

    private static final Duration ONE_MARS_SOL = Duration.ofSeconds(88_775);
    private static final byte[] PAYLOAD =
            "{\"envelopeVersion\":1,\"originPlanet\":\"MARS\",\"messageSeq\":42,\"amountMinor\":50000}"
                    .getBytes(StandardCharsets.UTF_8);

    @Test
    void verifiesValidSignAndVerifyRoundTrip() {
        KeyPair marsKeys = Ed25519KeyCodec.generateKeyPair();
        Instant validFrom = Instant.parse("2026-10-01T00:00:00Z");
        Instant verifyUntil = Instant.parse("2027-01-20T00:00:00Z");
        SigningKeyRecord record = new SigningKeyRecord(
                "mars-ed25519-2026-q4",
                "MARS",
                "Ed25519",
                Ed25519KeyCodec.encodePublicKey(marsKeys.getPublic()),
                KeyStatus.ACTIVE,
                validFrom,
                verifyUntil
        );
        KeyRing keyRing = KeyRing.of(record);

        String sig = Ed25519Signer.signBase64(marsKeys.getPrivate(), PAYLOAD);
        VerificationResult result = keyRing.verify(
                record.keyId(), PAYLOAD, sig, Instant.parse("2026-12-24T17:15:00Z"));

        assertThat(result).isEqualTo(new VerificationResult.Valid("mars-ed25519-2026-q4", "MARS"));
        assertThat(result.isValid()).isTrue();
    }

    @Test
    void rejectsSingleBytePayloadTamperWithInvalidSignature() {
        KeyPair marsKeys = Ed25519KeyCodec.generateKeyPair();
        Instant validFrom = Instant.parse("2026-10-01T00:00:00Z");
        Instant verifyUntil = Instant.parse("2027-01-20T00:00:00Z");
        SigningKeyRecord record = keyRecord("mars-k1", "MARS", marsKeys, KeyStatus.ACTIVE, validFrom, verifyUntil);
        KeyRing keyRing = KeyRing.of(record);

        String sig = Ed25519Signer.signBase64(marsKeys.getPrivate(), PAYLOAD);
        byte[] tampered = PAYLOAD.clone();
        tampered[10] ^= 0x01;

        VerificationResult result = keyRing.verify("mars-k1", tampered, sig, validFrom.plus(Duration.ofDays(1)));
        assertThat(result).isInstanceOf(VerificationResult.InvalidSignature.class);
        assertThat(result.isValid()).isFalse();
        assertThat(((VerificationResult.InvalidSignature) result).keyId()).isEqualTo("mars-k1");
    }

    @Test
    void rejectsSignatureProducedByWrongKey() {
        KeyPair registeredKeys = Ed25519KeyCodec.generateKeyPair();
        KeyPair attackerKeys = Ed25519KeyCodec.generateKeyPair();
        Instant validFrom = Instant.parse("2026-10-01T00:00:00Z");
        Instant verifyUntil = Instant.parse("2027-01-20T00:00:00Z");
        KeyRing keyRing = KeyRing.of(
                keyRecord("mars-k1", "MARS", registeredKeys, KeyStatus.ACTIVE, validFrom, verifyUntil));

        String forgedSig = Ed25519Signer.signBase64(attackerKeys.getPrivate(), PAYLOAD);
        VerificationResult result = keyRing.verify("mars-k1", PAYLOAD, forgedSig, validFrom.plus(Duration.ofHours(2)));

        assertThat(result).isInstanceOf(VerificationResult.InvalidSignature.class);
        assertThat(result.isValid()).isFalse();
    }

    @Test
    void returnsKeyNotFoundForUnknownOrBlankKeyId() {
        KeyPair marsKeys = Ed25519KeyCodec.generateKeyPair();
        Instant validFrom = Instant.parse("2026-10-01T00:00:00Z");
        Instant verifyUntil = Instant.parse("2027-01-20T00:00:00Z");
        KeyRing keyRing = KeyRing.of(
                keyRecord("mars-k1", "MARS", marsKeys, KeyStatus.ACTIVE, validFrom, verifyUntil));
        String sig = Ed25519Signer.signBase64(marsKeys.getPrivate(), PAYLOAD);

        assertThat(keyRing.verify("mars-unknown", PAYLOAD, sig, validFrom))
                .isEqualTo(new VerificationResult.KeyNotFound("mars-unknown"));
        assertThat(keyRing.verify("   ", PAYLOAD, sig, validFrom))
                .isEqualTo(new VerificationResult.KeyNotFound("   "));
        assertThat(keyRing.verify(null, PAYLOAD, sig, validFrom))
                .isEqualTo(new VerificationResult.KeyNotFound(null));
    }

    @Test
    void supportsDualKeyRotationAcross14SolConjunctionBlackout() {
        KeyPair keyPairV1 = Ed25519KeyCodec.generateKeyPair();
        KeyPair keyPairV2 = Ed25519KeyCodec.generateKeyPair();

        Instant v1ValidFrom = Instant.parse("2026-08-01T00:00:00Z");
        Instant rotationAt = Instant.parse("2026-11-01T00:00:00Z");
        Instant v1VerifyUntil = rotationAt.plus(Duration.ofDays(21));

        // Ensure rotation satisfies the ADR-008 >= 21 day dual-key overlap rule.
        assertThatCode(() -> KeyRing.validateOverlap(rotationAt, v1VerifyUntil))
                .doesNotThrowAnyException();

        Instant moratoriumStart = rotationAt.plus(Duration.ofDays(1));
        Instant moratoriumEnd = moratoriumStart.plus(ONE_MARS_SOL.multipliedBy(14));
        Instant arrivalAfterBlackout = moratoriumEnd.plus(Duration.ofHours(1));

        SigningKeyRecord keyV1 = keyRecord(
                "mars-ed25519-v1", "MARS", keyPairV1, KeyStatus.VERIFY_ONLY, v1ValidFrom, v1VerifyUntil);
        SigningKeyRecord keyV2 = keyRecord(
                "mars-ed25519-v2", "MARS", keyPairV2, KeyStatus.ACTIVE, rotationAt, rotationAt.plus(Duration.ofDays(111)));

        KeyRing postRotationRing = KeyRing.of(keyV1, keyV2);

        // Pre-blackout message signed with key_v1 before rotation.
        byte[] preBlackoutPayload = "{\"messageSeq\":9001,\"amountMinor\":25000}".getBytes(StandardCharsets.UTF_8);
        String preBlackoutSig = Ed25519Signer.signBase64(keyPairV1.getPrivate(), preBlackoutPayload);

        // Post-rotation message signed with key_v2.
        byte[] postRotationPayload = "{\"messageSeq\":9002,\"amountMinor\":30000}".getBytes(StandardCharsets.UTF_8);
        String postRotationSig = Ed25519Signer.signBase64(keyPairV2.getPrivate(), postRotationPayload);

        // key_v1 may no longer sign, but still verifies messages arriving at moratorium_end + 1h.
        assertThat(keyV1.canSignAt(arrivalAfterBlackout)).isFalse();
        assertThat(keyV1.canVerifyAt(arrivalAfterBlackout)).isTrue();
        assertThat(postRotationRing.verify(keyV1.keyId(), preBlackoutPayload, preBlackoutSig, arrivalAfterBlackout))
                .isEqualTo(new VerificationResult.Valid("mars-ed25519-v1", "MARS"));

        // key_v2 signs and verifies post-rotation traffic.
        assertThat(keyV2.canSignAt(arrivalAfterBlackout)).isTrue();
        assertThat(postRotationRing.verify(keyV2.keyId(), postRotationPayload, postRotationSig, arrivalAfterBlackout))
                .isEqualTo(new VerificationResult.Valid("mars-ed25519-v2", "MARS"));

        // Once key_v1's 21-day overlap expires, it is rejected with KeyNotValidForTime.
        Instant afterOverlapExpiry = v1VerifyUntil.plusSeconds(1);
        assertThat(postRotationRing.verify(keyV1.keyId(), preBlackoutPayload, preBlackoutSig, afterOverlapExpiry))
                .isEqualTo(new VerificationResult.KeyNotValidForTime(
                        keyV1.keyId(), KeyStatus.VERIFY_ONLY, afterOverlapExpiry, v1ValidFrom, v1VerifyUntil));
    }

    @Test
    void rejectsExpiredAndNotYetValidKeysWithKeyNotValidForTime() {
        KeyPair marsKeys = Ed25519KeyCodec.generateKeyPair();
        Instant validFrom = Instant.parse("2026-10-01T00:00:00Z");
        Instant verifyUntil = Instant.parse("2026-10-31T00:00:00Z");
        SigningKeyRecord record = keyRecord("mars-k1", "MARS", marsKeys, KeyStatus.ACTIVE, validFrom, verifyUntil);
        KeyRing keyRing = KeyRing.of(record);
        String sig = Ed25519Signer.signBase64(marsKeys.getPrivate(), PAYLOAD);

        // Inclusive boundaries are accepted.
        assertThat(keyRing.verify("mars-k1", PAYLOAD, sig, validFrom).isValid()).isTrue();
        assertThat(keyRing.verify("mars-k1", PAYLOAD, sig, verifyUntil).isValid()).isTrue();

        Instant beforeStart = validFrom.minusMillis(1);
        assertThat(keyRing.verify("mars-k1", PAYLOAD, sig, beforeStart))
                .isEqualTo(new VerificationResult.KeyNotValidForTime(
                        "mars-k1", KeyStatus.ACTIVE, beforeStart, validFrom, verifyUntil));

        Instant afterExpiry = verifyUntil.plusMillis(1);
        assertThat(keyRing.verify("mars-k1", PAYLOAD, sig, afterExpiry))
                .isEqualTo(new VerificationResult.KeyNotValidForTime(
                        "mars-k1", KeyStatus.ACTIVE, afterExpiry, validFrom, verifyUntil));
    }

    @Test
    void rejectsRetiredKey() {
        KeyPair marsKeys = Ed25519KeyCodec.generateKeyPair();
        Instant validFrom = Instant.parse("2026-01-01T00:00:00Z");
        Instant verifyUntil = Instant.parse("2027-01-01T00:00:00Z");
        SigningKeyRecord retired = keyRecord("mars-k0", "MARS", marsKeys, KeyStatus.RETIRED, validFrom, verifyUntil);
        KeyRing keyRing = KeyRing.of(retired);
        String sig = Ed25519Signer.signBase64(marsKeys.getPrivate(), PAYLOAD);
        Instant now = Instant.parse("2026-06-01T00:00:00Z");

        VerificationResult result = keyRing.verify("mars-k0", PAYLOAD, sig, now);
        assertThat(result).isEqualTo(new VerificationResult.KeyNotValidForTime(
                "mars-k0", KeyStatus.RETIRED, now, validFrom, verifyUntil));
        assertThat(result.isValid()).isFalse();
    }

    @Test
    void validateOverlapEnforcesMinimum21Days() {
        Instant rotationAt = Instant.parse("2026-11-01T00:00:00Z");

        assertThatCode(() -> KeyRing.validateOverlap(rotationAt, rotationAt.plus(Duration.ofDays(21))))
                .doesNotThrowAnyException();
        assertThatCode(() -> KeyRing.validateOverlap(rotationAt, rotationAt.plus(Duration.ofDays(30))))
                .doesNotThrowAnyException();

        assertThatThrownBy(() -> KeyRing.validateOverlap(rotationAt, rotationAt.plus(Duration.ofDays(21)).minusNanos(1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("21");
        assertThatThrownBy(() -> KeyRing.validateOverlap(rotationAt, rotationAt.plus(Duration.ofDays(14))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("21");
        assertThatThrownBy(() -> KeyRing.validateOverlap(rotationAt, rotationAt.minus(Duration.ofDays(1))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("21");
    }

    @Test
    void rejectsDuplicateKeysMismatchedMapKeysAndExposesImmutableView() {
        KeyPair k1 = Ed25519KeyCodec.generateKeyPair();
        Instant validFrom = Instant.parse("2026-10-01T00:00:00Z");
        Instant verifyUntil = Instant.parse("2027-01-20T00:00:00Z");
        SigningKeyRecord record = keyRecord("mars-k1", "MARS", k1, KeyStatus.ACTIVE, validFrom, verifyUntil);

        assertThatThrownBy(() -> KeyRing.of(record, record))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Duplicate keyId");

        assertThatThrownBy(() -> KeyRing.of(Map.of("wrong-id", record)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("does not match");

        KeyRing ring = KeyRing.of(record);
        assertThat(ring.size()).isEqualTo(1);
        assertThat(ring.find("mars-k1")).contains(record);
        assertThat(ring.find("missing")).isEmpty();
        assertThatThrownBy(() -> ring.keys().put("injected", record))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    private static SigningKeyRecord keyRecord(
            String keyId,
            String planet,
            KeyPair pair,
            KeyStatus status,
            Instant validFrom,
            Instant verifyUntil
    ) {
        return new SigningKeyRecord(
                keyId,
                planet,
                "Ed25519",
                Ed25519KeyCodec.encodePublicKey(pair.getPublic()),
                status,
                validFrom,
                verifyUntil
        );
    }
}
