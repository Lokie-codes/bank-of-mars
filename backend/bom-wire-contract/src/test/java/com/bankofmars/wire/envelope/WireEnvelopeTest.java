package com.bankofmars.wire.envelope;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WireEnvelopeTest {

    private static final Instant DEPARTED = Instant.parse("2026-12-24T17:15:00Z");
    private static final long DISTANCE_KM = 146_460_000L;
    private static final long OWLT_MS = 488_540L;
    private static final String MARS_KEY = "mars-ed25519-2026-q4";
    private static final String EARTH_KEY = "earth-ed25519-2026-q4";

    private static WireEnvelope sampleMarsToEarth() {
        return WireEnvelope.builder()
                .originPlanet(Planet.MARS)
                .messageSeq(10482L)
                .earthRef("bom-m2e-10482")
                .kind(WireMessageKind.MARS_TO_EARTH_PAYMENT)
                .priority(30)
                .departedAtUtc(DEPARTED)
                .distanceKm(DISTANCE_KM)
                .modelledOwltMs(OWLT_MS)
                .amountMinor(15_000L)
                .currency("MRS")
                .settlementCurrency("USD")
                .fxRate("1.00000000")
                .toEarthAccountRef("tok_ext_8f9a1c")
                .keyId(MARS_KEY)
                .signatureB64("c2lnbmF0dXJlLW1hcnMtMQ==")
                .build();
    }

    private static WireEnvelope sampleEarthToMars() {
        return WireEnvelope.builder()
                .originPlanet(Planet.EARTH)
                .messageSeq(501L)
                .earthRef("bom-e2m-501")
                .kind(WireMessageKind.EARTH_TO_MARS_PAYMENT)
                .priority(20)
                .departedAtUtc(DEPARTED)
                .distanceKm(DISTANCE_KM)
                .modelledOwltMs(OWLT_MS)
                .amountMinor(250_000L)
                .currency("GBP")
                .settlementCurrency("MRS")
                .fxRate("1.27000000")
                .keyId(EARTH_KEY)
                .signatureB64("c2lnbmF0dXJlLWVhcnRoLTE=")
                .build();
    }

    private static WireEnvelope sampleAck() {
        return WireEnvelope.builder()
                .originPlanet(Planet.EARTH)
                .messageSeq(502L)
                .earthRef("bom-ack-10482")
                .kind(WireMessageKind.SETTLEMENT_ACK)
                .priority(10)
                .departedAtUtc(DEPARTED)
                .distanceKm(DISTANCE_KM)
                .modelledOwltMs(OWLT_MS)
                .keyId(EARTH_KEY)
                .signatureB64("c2lnbmF0dXJlLWFjay0x")
                .ackForSeq(10482L)
                .ackStatus("CREDITED")
                .build();
    }

    private static WireEnvelope sampleReconSnapshot() {
        Map<String, String> meta = new LinkedHashMap<>();
        meta.put("snapshotRef", "cust-snap-2026-12-24");
        meta.put("batchId", "recon-0009");
        return WireEnvelope.builder()
                .originPlanet(Planet.EARTH)
                .messageSeq(503L)
                .earthRef("bom-recon-20261224")
                .kind(WireMessageKind.RECON_SNAPSHOT)
                .priority(50)
                .departedAtUtc(DEPARTED)
                .distanceKm(DISTANCE_KM)
                .modelledOwltMs(OWLT_MS)
                .keyId(EARTH_KEY)
                .signatureB64("c2lnbmF0dXJlLXJlY29uLTE=")
                .metadata(meta)
                .build();
    }

    @Test
    void roundTripsAllFourWireMessageKinds() {
        for (WireEnvelope original : new WireEnvelope[]{
                sampleMarsToEarth(),
                sampleEarthToMars(),
                sampleAck(),
                sampleReconSnapshot()
        }) {
            String json = WireEnvelopeCodec.toJson(original);
            WireEnvelope decoded = WireEnvelopeCodec.fromJson(json);

            assertThat(decoded).isEqualTo(original);
            assertThat(WireEnvelopeCodec.toJson(decoded)).isEqualTo(json);
            assertThat(WireEnvelopeCodec.verifyPayloadHash(decoded)).isTrue();
            assertThat(json).doesNotContain("\n").doesNotContain(": ").doesNotContain(", ");
        }
    }

    @Test
    void shuffledJsonProducesIdenticalEnvelopeAndSigningBytes() {
        WireEnvelope original = sampleReconSnapshot();
        String shuffled = """
                {
                  "metadata": { "snapshotRef": "cust-snap-2026-12-24", "batchId": "recon-0009" },
                  "signatureB64": "c2lnbmF0dXJlLXJlY29uLTE=",
                  "keyId": "earth-ed25519-2026-q4",
                  "payloadSha256": "%s",
                  "modelledOwltMs": 488540,
                  "distanceKm": 146460000,
                  "departedAtUtc": "2026-12-24T17:15:00Z",
                  "priority": 50,
                  "kind": "RECON_SNAPSHOT",
                  "earthRef": "bom-recon-20261224",
                  "messageSeq": 503,
                  "originPlanet": "EARTH",
                  "envelopeVersion": 1
                }
                """.formatted(original.payloadSha256());

        WireEnvelope parsed = WireEnvelopeCodec.fromJson(shuffled);

        assertThat(parsed).isEqualTo(original);
        assertThat(parsed.signingPayloadBytes()).isEqualTo(original.signingPayloadBytes());
        assertThat(WireEnvelopeCodec.toJson(parsed)).isEqualTo(WireEnvelopeCodec.toJson(original));
    }

    @Test
    void metadataOrderDoesNotAffectCanonicalJsonOrHash() {
        Map<String, String> orderA = new LinkedHashMap<>();
        orderA.put("zKey", "last");
        orderA.put("aKey", "first");

        Map<String, String> orderB = new LinkedHashMap<>();
        orderB.put("aKey", "first");
        orderB.put("zKey", "last");

        WireEnvelope envA = WireEnvelope.builder()
                .originPlanet(Planet.EARTH).messageSeq(1L).earthRef("bom-r-1")
                .kind(WireMessageKind.RECON_SNAPSHOT).priority(50)
                .departedAtUtc(DEPARTED).distanceKm(DISTANCE_KM).modelledOwltMs(OWLT_MS)
                .keyId(EARTH_KEY).metadata(orderA).build();
        WireEnvelope envB = WireEnvelope.builder()
                .originPlanet(Planet.EARTH).messageSeq(1L).earthRef("bom-r-1")
                .kind(WireMessageKind.RECON_SNAPSHOT).priority(50)
                .departedAtUtc(DEPARTED).distanceKm(DISTANCE_KM).modelledOwltMs(OWLT_MS)
                .keyId(EARTH_KEY).metadata(orderB).build();

        assertThat(envA).isEqualTo(envB);
        assertThat(envA.computePayloadSha256()).isEqualTo(envB.computePayloadSha256());
        assertThat(WireEnvelopeCodec.toJson(envA)).contains("\"metadata\":{\"aKey\":\"first\",\"zKey\":\"last\"}");
    }

    @Test
    void signingPayloadBytesIgnoresSignatureB64AndMatchesUnsignedCanonicalJson() {
        WireEnvelope unsigned = sampleMarsToEarth().withSignature(null);
        WireEnvelope signedA = unsigned.withSignature("AAAA");
        WireEnvelope signedB = unsigned.withSignature("ZZZZ");

        byte[] unsignedBytes = unsigned.signingPayloadBytes();
        String unsignedSigningText = new String(unsignedBytes, StandardCharsets.UTF_8);

        assertThat(signedA.signingPayloadBytes()).isEqualTo(unsignedBytes);
        assertThat(signedB.signingPayloadBytes()).isEqualTo(unsignedBytes);
        assertThat(unsignedBytes).isEqualTo(WireEnvelopeCodec.toJsonBytes(unsigned));
        assertThat(unsignedSigningText)
                .doesNotContain("signatureB64")
                .contains("\"keyId\":\"" + MARS_KEY + "\"")
                .contains("\"payloadSha256\":\"" + unsigned.payloadSha256() + "\"");
    }

    @Test
    void signingPayloadBytesCommitsToKeyIdAndPayloadSha256() {
        WireEnvelope base = sampleMarsToEarth();
        WireEnvelope rotatedKey = new WireEnvelope(
                base.envelopeVersion(), base.originPlanet(), base.messageSeq(), base.earthRef(),
                base.kind(), base.priority(), base.departedAtUtc(), base.distanceKm(),
                base.modelledOwltMs(), base.amountMinor(), base.currency(), base.settlementCurrency(),
                base.fxRate(), base.toEarthAccountRef(), base.payloadSha256(),
                "mars-ed25519-2027-q1", base.signatureB64(), base.ackForSeq(), base.ackStatus(),
                base.metadata()
        );
        assertThat(rotatedKey.computePayloadSha256()).isEqualTo(base.computePayloadSha256());
        assertThat(rotatedKey.signingPayloadBytes()).isNotEqualTo(base.signingPayloadBytes());

        WireEnvelope alteredHash = base.withPayloadSha256("0".repeat(64));
        assertThat(alteredHash.signingPayloadBytes()).isNotEqualTo(base.signingPayloadBytes());
        assertThat(WireEnvelopeCodec.verifyPayloadHash(alteredHash)).isFalse();
    }

    @Test
    void computePayloadSha256DetectsSingleCentFxRateAndDestinationTamper() {
        WireEnvelope base = sampleMarsToEarth();
        assertThat(WireEnvelopeCodec.verifyPayloadHash(base)).isTrue();
        assertThat(WireEnvelopeCodec.verifyPayloadHash(base.withPayloadSha256(null))).isFalse();

        WireEnvelope singleCentTamper = new WireEnvelope(
                base.envelopeVersion(), base.originPlanet(), base.messageSeq(), base.earthRef(),
                base.kind(), base.priority(), base.departedAtUtc(), base.distanceKm(),
                base.modelledOwltMs(), base.amountMinor() + 1L, base.currency(), base.settlementCurrency(),
                base.fxRate(), base.toEarthAccountRef(), base.payloadSha256(),
                base.keyId(), base.signatureB64(), base.ackForSeq(), base.ackStatus(), base.metadata()
        );
        assertThat(singleCentTamper.computePayloadSha256()).isNotEqualTo(base.computePayloadSha256());
        assertThat(WireEnvelopeCodec.verifyPayloadHash(singleCentTamper)).isFalse();

        WireEnvelope fxRateTamper = new WireEnvelope(
                base.envelopeVersion(), base.originPlanet(), base.messageSeq(), base.earthRef(),
                base.kind(), base.priority(), base.departedAtUtc(), base.distanceKm(),
                base.modelledOwltMs(), base.amountMinor(), base.currency(), base.settlementCurrency(),
                "1.00000001", base.toEarthAccountRef(), base.payloadSha256(),
                base.keyId(), base.signatureB64(), base.ackForSeq(), base.ackStatus(), base.metadata()
        );
        assertThat(fxRateTamper.computePayloadSha256()).isNotEqualTo(base.computePayloadSha256());
        assertThat(WireEnvelopeCodec.verifyPayloadHash(fxRateTamper)).isFalse();

        WireEnvelope destinationTamper = new WireEnvelope(
                base.envelopeVersion(), base.originPlanet(), base.messageSeq(), base.earthRef(),
                base.kind(), base.priority(), base.departedAtUtc(), base.distanceKm(),
                base.modelledOwltMs(), base.amountMinor(), base.currency(), base.settlementCurrency(),
                base.fxRate(), "tok_ext_8f9a1d", base.payloadSha256(),
                base.keyId(), base.signatureB64(), base.ackForSeq(), base.ackStatus(), base.metadata()
        );
        assertThat(destinationTamper.computePayloadSha256()).isNotEqualTo(base.computePayloadSha256());
        assertThat(WireEnvelopeCodec.verifyPayloadHash(destinationTamper)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(ints = {10, 20, 30, 50})
    void acceptsAllAllowedPriorityTiers(int priority) {
        WireEnvelope env = WireEnvelope.builder()
                .originPlanet(Planet.MARS).messageSeq(1L).earthRef("bom-p-" + priority)
                .kind(WireMessageKind.MARS_TO_EARTH_PAYMENT).priority(priority)
                .departedAtUtc(DEPARTED).distanceKm(DISTANCE_KM).modelledOwltMs(0L)
                .amountMinor(100L).currency("MRS").settlementCurrency("USD")
                .fxRate("1.00000000").toEarthAccountRef("tok_ext_1").keyId(MARS_KEY)
                .build();
        assertThat(env.priority()).isEqualTo(priority);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -10, 15, 40, 99})
    void rejectsInvalidPriority(int invalidPriority) {
        assertThatThrownBy(() -> WireEnvelope.builder()
                .originPlanet(Planet.MARS).messageSeq(1L).earthRef("bom-bad-p")
                .kind(WireMessageKind.MARS_TO_EARTH_PAYMENT).priority(invalidPriority)
                .departedAtUtc(DEPARTED).distanceKm(DISTANCE_KM).modelledOwltMs(OWLT_MS)
                .amountMinor(100L).currency("MRS").settlementCurrency("USD")
                .fxRate("1.00000000").toEarthAccountRef("tok_ext_1").keyId(MARS_KEY)
                .build())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("priority");
    }

    @ParameterizedTest
    @ValueSource(longs = {0L, -1L, -15_000L})
    void rejectsNonPositiveAmountForPayments(long invalidAmount) {
        assertThatThrownBy(() -> WireEnvelope.builder()
                .originPlanet(Planet.MARS).messageSeq(1L).earthRef("bom-bad-amt")
                .kind(WireMessageKind.MARS_TO_EARTH_PAYMENT).priority(30)
                .departedAtUtc(DEPARTED).distanceKm(DISTANCE_KM).modelledOwltMs(OWLT_MS)
                .amountMinor(invalidAmount).currency("MRS").settlementCurrency("USD")
                .fxRate("1.00000000").toEarthAccountRef("tok_ext_1").keyId(MARS_KEY)
                .build())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("amountMinor");

        assertThatThrownBy(() -> WireEnvelope.builder()
                .originPlanet(Planet.EARTH).messageSeq(2L).earthRef("bom-bad-e2m")
                .kind(WireMessageKind.EARTH_TO_MARS_PAYMENT).priority(30)
                .departedAtUtc(DEPARTED).distanceKm(DISTANCE_KM).modelledOwltMs(OWLT_MS)
                .amountMinor(invalidAmount).currency("USD").settlementCurrency("MRS")
                .fxRate("1.00000000").keyId(EARTH_KEY)
                .build())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("amountMinor");
    }

    @Test
    void rejectsMissingRequiredFieldsAndInvalidFormats() {
        assertThatThrownBy(() -> WireEnvelope.builder()
                .envelopeVersion(2).originPlanet(Planet.MARS).messageSeq(1L).earthRef("bom-v2")
                .kind(WireMessageKind.RECON_SNAPSHOT).priority(50)
                .departedAtUtc(DEPARTED).distanceKm(DISTANCE_KM).modelledOwltMs(OWLT_MS).keyId(MARS_KEY)
                .build()).isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> WireEnvelope.builder()
                .originPlanet(null).messageSeq(1L).earthRef("bom-1")
                .kind(WireMessageKind.RECON_SNAPSHOT).priority(50)
                .departedAtUtc(DEPARTED).distanceKm(DISTANCE_KM).modelledOwltMs(OWLT_MS).keyId(MARS_KEY)
                .build()).isInstanceOf(NullPointerException.class);

        assertThatThrownBy(() -> WireEnvelope.builder()
                .originPlanet(Planet.MARS).messageSeq(1L).earthRef("bom-1")
                .kind(WireMessageKind.MARS_TO_EARTH_PAYMENT).priority(30)
                .departedAtUtc(DEPARTED).distanceKm(DISTANCE_KM).modelledOwltMs(OWLT_MS)
                .amountMinor(100L).currency("MRS").settlementCurrency("USD")
                .fxRate("1.00000000").toEarthAccountRef(null).keyId(MARS_KEY)
                .build()).isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> WireEnvelope.builder()
                .originPlanet(Planet.MARS).messageSeq(1L).earthRef("bom-1")
                .kind(WireMessageKind.MARS_TO_EARTH_PAYMENT).priority(30)
                .departedAtUtc(DEPARTED).distanceKm(DISTANCE_KM).modelledOwltMs(OWLT_MS)
                .amountMinor(100L).currency("MRS").settlementCurrency("USD")
                .fxRate("1.27").toEarthAccountRef("tok_ext_1").keyId(MARS_KEY)
                .build()).isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> WireEnvelope.builder()
                .originPlanet(Planet.EARTH).messageSeq(1L).earthRef("bom-ack-bad")
                .kind(WireMessageKind.SETTLEMENT_ACK).priority(10)
                .departedAtUtc(DEPARTED).distanceKm(DISTANCE_KM).modelledOwltMs(OWLT_MS).keyId(EARTH_KEY)
                .ackForSeq(1L).ackStatus(null)
                .build()).isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> sampleMarsToEarth().withPayloadSha256("NOT-HEX"))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> WireEnvelope.builder()
                .originPlanet(Planet.EARTH).messageSeq(1L).earthRef("bom-pii")
                .kind(WireMessageKind.RECON_SNAPSHOT).priority(50)
                .departedAtUtc(DEPARTED).distanceKm(DISTANCE_KM).modelledOwltMs(OWLT_MS).keyId(EARTH_KEY)
                .metadata(Map.of("sender_name", "Alice"))
                .build()).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("PII");
    }

    @Test
    void codecRejectsUnknownPiiFieldsAndTrailingTokensAndRecordHasNoPiiFields() {
        String validJson = WireEnvelopeCodec.toJson(sampleMarsToEarth());
        String injectedPii = validJson.substring(0, validJson.length() - 1) + ",\"senderName\":\"Alice\"}";

        assertThatThrownBy(() -> WireEnvelopeCodec.fromJson(injectedPii))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> WireEnvelopeCodec.fromJson(validJson + " {}"))
                .isInstanceOf(IllegalArgumentException.class);

        Set<String> forbiddenFieldNames = Set.of(
                "name", "senderName", "recipientName", "email", "phone",
                "address", "iban", "rawIban", "note", "transferNote", "memo", "dob", "ssn", "password"
        );
        Set<String> actualComponents = Arrays.stream(WireEnvelope.class.getRecordComponents())
                .map(RecordComponent::getName)
                .collect(java.util.stream.Collectors.toSet());
        assertThat(actualComponents).doesNotContainAnyElementsOf(forbiddenFieldNames);
    }
}
