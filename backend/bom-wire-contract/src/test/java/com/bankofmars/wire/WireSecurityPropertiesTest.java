package com.bankofmars.wire;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bankofmars.wire.crypto.Ed25519KeyCodec;
import com.bankofmars.wire.crypto.Ed25519Signer;
import com.bankofmars.wire.crypto.KeyRing;
import com.bankofmars.wire.crypto.KeyStatus;
import com.bankofmars.wire.crypto.SigningKeyRecord;
import com.bankofmars.wire.crypto.VerificationResult;
import com.bankofmars.wire.envelope.CanonicalJson;
import com.bankofmars.wire.envelope.Planet;
import com.bankofmars.wire.envelope.WireEnvelope;
import com.bankofmars.wire.envelope.WireEnvelopeCodec;
import com.bankofmars.wire.envelope.WireMessageKind;
import java.security.KeyPair;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.LongRange;
import net.jqwik.api.constraints.Positive;
import org.junit.jupiter.api.Test;

/**
 * Property-based & adversarial security tests for Ed25519 wire envelopes, KeyRing, and CanonicalJson.
 */
class WireSecurityPropertiesTest {

    private static final Instant BASE_TIME = Instant.parse("2026-12-24T17:00:00Z");

    @Property(tries = 100)
    void signedEnvelopeRoundTripsAndVerifies(
            @ForAll @LongRange(min = 1, max = 1_000_000) long seq,
            @ForAll @LongRange(min = 1, max = 100_000_000) long amountMinor,
            @ForAll("validPriorities") int priority) {
        KeyPair kp = Ed25519KeyCodec.generateKeyPair();
        String keyId = "mars-ed25519-prop-" + seq;
        WireEnvelope unsigned = WireEnvelope.builder()
                .originPlanet(Planet.MARS)
                .messageSeq(seq)
                .earthRef("bom-prop-" + seq)
                .kind(WireMessageKind.MARS_TO_EARTH_PAYMENT)
                .priority(priority)
                .departedAtUtc(BASE_TIME.plusSeconds(seq % 3600))
                .distanceKm(146_460_000L + (seq % 100_000L))
                .modelledOwltMs(488_540)
                .amountMinor(amountMinor)
                .currency("MRS")
                .settlementCurrency("USD")
                .fxRate("1.00000000")
                .toEarthAccountRef("tok_prop_" + seq)
                .keyId(keyId)
                .build();

        String sig = Ed25519Signer.signBase64(kp.getPrivate(), unsigned.signingPayloadBytes());
        WireEnvelope signed = unsigned.withSignature(sig);

        String json = WireEnvelopeCodec.toJson(signed);
        WireEnvelope decoded = WireEnvelopeCodec.fromJson(json);

        assertThat(WireEnvelopeCodec.verifyPayloadHash(decoded)).isTrue();
        assertThat(Ed25519Signer.verifyBase64(kp.getPublic(), decoded.signingPayloadBytes(), decoded.signatureB64()))
                .isTrue();
    }

    @Property(tries = 100)
    void tamperingAmountInvalidatesBothHashAndSignature(
            @ForAll @Positive long amountMinor,
            @ForAll @IntRange(min = 1, max = 500) int delta) {
        long safeAmt = Math.min(amountMinor, 1_000_000_000L);
        KeyPair kp = Ed25519KeyCodec.generateKeyPair();
        WireEnvelope unsigned = WireEnvelope.builder()
                .originPlanet(Planet.MARS)
                .messageSeq(42L)
                .earthRef("bom-tamper-prop")
                .kind(WireMessageKind.MARS_TO_EARTH_PAYMENT)
                .priority(20)
                .departedAtUtc(BASE_TIME)
                .distanceKm(150_000_000L)
                .modelledOwltMs(500_000)
                .amountMinor(safeAmt)
                .currency("MRS")
                .settlementCurrency("USD")
                .fxRate("1.00000000")
                .toEarthAccountRef("tok_valid_1234")
                .keyId("mars-ed25519-2026-q4")
                .build();
        String sig = Ed25519Signer.signBase64(kp.getPrivate(), unsigned.signingPayloadBytes());
        WireEnvelope signed = unsigned.withSignature(sig);

        WireEnvelope tampered = new WireEnvelope(
                signed.envelopeVersion(), signed.originPlanet(), signed.messageSeq(), signed.earthRef(),
                signed.kind(), signed.priority(), signed.departedAtUtc(), signed.distanceKm(),
                signed.modelledOwltMs(), safeAmt + delta, signed.currency(), signed.settlementCurrency(),
                signed.fxRate(), signed.toEarthAccountRef(), signed.payloadSha256(), signed.keyId(),
                signed.signatureB64(), signed.ackForSeq(), signed.ackStatus(), signed.metadata());

        assertThat(WireEnvelopeCodec.verifyPayloadHash(tampered)).isFalse();
        assertThat(Ed25519Signer.verifyBase64(kp.getPublic(), tampered.signingPayloadBytes(), tampered.signatureB64()))
                .isFalse();
    }

    @Property(tries = 100)
    void canonicalJsonIsKeyOrderInvariantAndIdempotent(
            @ForAll("plainStrings") String aVal,
            @ForAll("plainStrings") String bVal,
            @ForAll("plainStrings") String cVal) {
        Map<String, Object> m1 = new LinkedHashMap<>();
        m1.put("z", cVal);
        m1.put("a", aVal);
        m1.put("m", bVal);

        Map<String, Object> m2 = new LinkedHashMap<>();
        m2.put("a", aVal);
        m2.put("m", bVal);
        m2.put("z", cVal);

        String c1 = CanonicalJson.toCanonicalJson(m1);
        String c2 = CanonicalJson.toCanonicalJson(m2);
        assertThat(c1).isEqualTo(c2);
        assertThat(CanonicalJson.canonicalizeJson(c1)).isEqualTo(c1);
        assertThat(CanonicalJson.sha256Hex(c1)).isEqualTo(CanonicalJson.sha256Hex(c2));
    }

    @Provide
    Arbitrary<String> plainStrings() {
        return Arbitraries.strings().alpha().numeric().ofMinLength(0).ofMaxLength(20);
    }

    @Provide
    Arbitrary<Integer> validPriorities() {
        return Arbitraries.of(10, 20, 30, 50);
    }

    @Test
    void rejectsUnknownInjectedPiiPropertyAndTrailingTokens() {
        WireEnvelope env = WireEnvelope.builder()
                .originPlanet(Planet.MARS)
                .messageSeq(7L)
                .earthRef("bom-pii-inject")
                .kind(WireMessageKind.MARS_TO_EARTH_PAYMENT)
                .priority(30)
                .departedAtUtc(BASE_TIME)
                .distanceKm(146_000_000L)
                .modelledOwltMs(487_000)
                .amountMinor(1000L)
                .currency("MRS")
                .settlementCurrency("USD")
                .fxRate("1.00000000")
                .toEarthAccountRef("tok_safe_1234")
                .keyId("mars-ed25519-2026-q4")
                .build();

        String json = WireEnvelopeCodec.toJson(env);
        String withEmail = json.substring(0, json.length() - 1) + ",\"email\":\"victim@mars.local\"}";
        assertThatThrownBy(() -> WireEnvelopeCodec.fromJson(withEmail))
                .isInstanceOf(IllegalArgumentException.class);

        String withTrailing = json + " {\"extra\":true}";
        assertThatThrownBy(() -> WireEnvelopeCodec.fromJson(withTrailing))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsUnknownKeyRevokedKeyAndExpiredKeyInKeyRing() {
        KeyPair kpActive = Ed25519KeyCodec.generateKeyPair();
        KeyPair kpRevoked = Ed25519KeyCodec.generateKeyPair();
        KeyPair kpExpired = Ed25519KeyCodec.generateKeyPair();

        SigningKeyRecord active = new SigningKeyRecord(
                "mars-active", "MARS", SigningKeyRecord.ALGORITHM_ED25519,
                Ed25519KeyCodec.encodePublicKey(kpActive.getPublic()), KeyStatus.ACTIVE,
                BASE_TIME.minusSeconds(60), BASE_TIME.plus(Duration.ofDays(30)));
        SigningKeyRecord revoked = new SigningKeyRecord(
                "mars-revoked", "MARS", SigningKeyRecord.ALGORITHM_ED25519,
                Ed25519KeyCodec.encodePublicKey(kpRevoked.getPublic()), KeyStatus.RETIRED,
                BASE_TIME.minusSeconds(60), BASE_TIME.plus(Duration.ofDays(30)));
        SigningKeyRecord expired = new SigningKeyRecord(
                "mars-expired", "MARS", SigningKeyRecord.ALGORITHM_ED25519,
                Ed25519KeyCodec.encodePublicKey(kpExpired.getPublic()), KeyStatus.ACTIVE,
                BASE_TIME.minus(Duration.ofDays(60)), BASE_TIME.minusSeconds(1));

        KeyRing ring = KeyRing.of(active, revoked, expired);

        byte[] payload = "canonical-wire-bytes".getBytes();
        String sigActive = Ed25519Signer.signBase64(kpActive.getPrivate(), payload);
        String sigRevoked = Ed25519Signer.signBase64(kpRevoked.getPrivate(), payload);
        String sigExpired = Ed25519Signer.signBase64(kpExpired.getPrivate(), payload);

        assertThat(ring.verify("mars-active", payload, sigActive, BASE_TIME))
                .isInstanceOf(VerificationResult.Valid.class);
        assertThat(ring.verify("mars-unknown", payload, sigActive, BASE_TIME))
                .isInstanceOf(VerificationResult.KeyNotFound.class);
        assertThat(ring.verify("mars-revoked", payload, sigRevoked, BASE_TIME))
                .isInstanceOf(VerificationResult.KeyNotValidForTime.class);
        assertThat(ring.verify("mars-expired", payload, sigExpired, BASE_TIME))
                .isInstanceOf(VerificationResult.KeyNotValidForTime.class);

        // Corrupt signature bytes (flip one byte)
        byte[] rawSig = Base64.getDecoder().decode(sigActive);
        rawSig[0] ^= 0x01;
        String flipped = Base64.getEncoder().encodeToString(rawSig);
        assertThat(ring.verify("mars-active", payload, flipped, BASE_TIME))
                .isInstanceOf(VerificationResult.InvalidSignature.class);
    }

    @Test
    void handlesMalformedJsonSqliXssAndOversizedMetadataSafely() {
        assertThatThrownBy(() -> WireEnvelopeCodec.fromJson("")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> WireEnvelopeCodec.fromJson("{not-json")).isInstanceOf(IllegalArgumentException.class);
        assertThat(WireEnvelopeCodec.fromJson("null")).isNull();
        assertThatThrownBy(() -> WireEnvelopeCodec.fromJson("[]")).isInstanceOf(IllegalArgumentException.class);

        String sqli = "ref' OR 1=1; DROP TABLE transfers;--";
        String xss = "<script>alert('xss')</script>";
        WireEnvelope env = WireEnvelope.builder()
                .originPlanet(Planet.MARS)
                .messageSeq(99L)
                .earthRef(sqli)
                .kind(WireMessageKind.MARS_TO_EARTH_PAYMENT)
                .priority(10)
                .departedAtUtc(BASE_TIME)
                .distanceKm(146_000_000L)
                .modelledOwltMs(487_000)
                .amountMinor(500L)
                .currency("MRS")
                .settlementCurrency("USD")
                .fxRate("1.00000000")
                .toEarthAccountRef("tok_safe_5678")
                .keyId("mars-ed25519-2026-q4")
                .metadata(Map.of("memo", xss, "big", "A".repeat(4096)))
                .build();

        String json = WireEnvelopeCodec.toJson(env);
        WireEnvelope parsed = WireEnvelopeCodec.fromJson(json);
        assertThat(parsed.earthRef()).isEqualTo(sqli);
        assertThat(parsed.metadata().get("memo")).isEqualTo(xss);
        assertThat(WireEnvelopeCodec.verifyPayloadHash(parsed)).isTrue();
    }
}
