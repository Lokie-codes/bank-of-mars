package com.bankofmars.wire.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SigningKeyRecordTest {

    private static final Instant VALID_FROM = Instant.parse("2026-10-01T00:00:00Z");
    private static final Instant VERIFY_UNTIL = Instant.parse("2027-01-20T00:00:00Z");
    private static final String SAMPLE_PUBKEY_B64 = Ed25519KeyCodec.encodePublicKey(
            Ed25519KeyCodec.generateKeyPair().getPublic());

    @Test
    void activeKeyCanSignAndVerifyWithinInclusiveWindow() {
        SigningKeyRecord record = new SigningKeyRecord(
                "mars-ed25519-2026.q4:v1_a",
                "MARS",
                "Ed25519",
                SAMPLE_PUBKEY_B64,
                KeyStatus.ACTIVE,
                VALID_FROM,
                VERIFY_UNTIL
        );

        assertThat(record.canSignAt(VALID_FROM.minusNanos(1))).isFalse();
        assertThat(record.canVerifyAt(VALID_FROM.minusNanos(1))).isFalse();

        assertThat(record.canSignAt(VALID_FROM)).isTrue();
        assertThat(record.canVerifyAt(VALID_FROM)).isTrue();

        Instant midpoint = Instant.parse("2026-12-01T12:00:00Z");
        assertThat(record.canSignAt(midpoint)).isTrue();
        assertThat(record.canVerifyAt(midpoint)).isTrue();

        assertThat(record.canSignAt(VERIFY_UNTIL)).isTrue();
        assertThat(record.canVerifyAt(VERIFY_UNTIL)).isTrue();

        assertThat(record.canSignAt(VERIFY_UNTIL.plusNanos(1))).isFalse();
        assertThat(record.canVerifyAt(VERIFY_UNTIL.plusNanos(1))).isFalse();
    }

    @Test
    void verifyOnlyKeyCannotSignButCanVerifyWithinWindow() {
        SigningKeyRecord record = new SigningKeyRecord(
                "earth-ed25519-v1",
                "EARTH",
                "Ed25519",
                SAMPLE_PUBKEY_B64,
                KeyStatus.VERIFY_ONLY,
                VALID_FROM,
                VERIFY_UNTIL
        );

        assertThat(record.canSignAt(VALID_FROM)).isFalse();
        assertThat(record.canVerifyAt(VALID_FROM)).isTrue();
        assertThat(record.canVerifyAt(VERIFY_UNTIL)).isTrue();
        assertThat(record.canVerifyAt(VERIFY_UNTIL.plusSeconds(1))).isFalse();
    }

    @Test
    void retiredKeyCanNeitherSignNorVerify() {
        SigningKeyRecord record = new SigningKeyRecord(
                "mars-ed25519-v0",
                "MARS",
                "Ed25519",
                SAMPLE_PUBKEY_B64,
                KeyStatus.RETIRED,
                VALID_FROM,
                VERIFY_UNTIL
        );

        Instant midpoint = Instant.parse("2026-11-01T00:00:00Z");
        assertThat(record.canSignAt(midpoint)).isFalse();
        assertThat(record.canVerifyAt(midpoint)).isFalse();
    }

    @Test
    void rejectsNonEd25519Algorithm() {
        assertThatThrownBy(() -> new SigningKeyRecord(
                "mars-key-1", "MARS", "HMAC-SHA256", SAMPLE_PUBKEY_B64,
                KeyStatus.ACTIVE, VALID_FROM, VERIFY_UNTIL))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Ed25519");

        assertThatThrownBy(() -> new SigningKeyRecord(
                "mars-key-1", "MARS", "EdDSA", SAMPLE_PUBKEY_B64,
                KeyStatus.ACTIVE, VALID_FROM, VERIFY_UNTIL))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Ed25519");
    }

    @ParameterizedTest
    @ValueSource(strings = {"mars", "earth", "LUNA", "JUPITER", ""})
    void rejectsInvalidOwnerPlanet(String invalidPlanet) {
        assertThatThrownBy(() -> new SigningKeyRecord(
                "mars-key-1", invalidPlanet, "Ed25519", SAMPLE_PUBKEY_B64,
                KeyStatus.ACTIVE, VALID_FROM, VERIFY_UNTIL))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ownerPlanet");
    }

    @Test
    void rejectsNonIncreasingValidityWindow() {
        assertThatThrownBy(() -> new SigningKeyRecord(
                "mars-key-1", "MARS", "Ed25519", SAMPLE_PUBKEY_B64,
                KeyStatus.ACTIVE, VALID_FROM, VALID_FROM))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("verifyUntil");

        assertThatThrownBy(() -> new SigningKeyRecord(
                "mars-key-1", "MARS", "Ed25519", SAMPLE_PUBKEY_B64,
                KeyStatus.ACTIVE, VERIFY_UNTIL, VALID_FROM))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("verifyUntil");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "   ",
            "-leading-dash",
            ".leading-dot",
            "_leading-underscore",
            ":leading-colon",
            "has space",
            "has/slash",
            "trailing-newline\n"
    })
    void rejectsInvalidKeyId(String invalidKeyId) {
        assertThatThrownBy(() -> new SigningKeyRecord(
                invalidKeyId, "MARS", "Ed25519", SAMPLE_PUBKEY_B64,
                KeyStatus.ACTIVE, VALID_FROM, VERIFY_UNTIL))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("keyId");
    }

    @Test
    void enforcesMaxKeyIdLengthOf128() {
        String exactly128 = "k".repeat(128);
        SigningKeyRecord valid = new SigningKeyRecord(
                exactly128, "MARS", "Ed25519", SAMPLE_PUBKEY_B64,
                KeyStatus.ACTIVE, VALID_FROM, VERIFY_UNTIL);
        assertThat(valid.keyId()).hasSize(128);

        String tooLong = "k".repeat(129);
        assertThatThrownBy(() -> new SigningKeyRecord(
                tooLong, "MARS", "Ed25519", SAMPLE_PUBKEY_B64,
                KeyStatus.ACTIVE, VALID_FROM, VERIFY_UNTIL))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("128");
    }

    @Test
    void rejectsNullRequiredFieldsAndBlankPublicKey() {
        assertThatThrownBy(() -> new SigningKeyRecord(
                null, "MARS", "Ed25519", SAMPLE_PUBKEY_B64,
                KeyStatus.ACTIVE, VALID_FROM, VERIFY_UNTIL))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SigningKeyRecord(
                "mars-key-1", "MARS", "Ed25519", "   ",
                KeyStatus.ACTIVE, VALID_FROM, VERIFY_UNTIL))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SigningKeyRecord(
                "mars-key-1", "MARS", "Ed25519", SAMPLE_PUBKEY_B64,
                null, VALID_FROM, VERIFY_UNTIL))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new SigningKeyRecord(
                "mars-key-1", "MARS", "Ed25519", SAMPLE_PUBKEY_B64,
                KeyStatus.ACTIVE, null, VERIFY_UNTIL))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new SigningKeyRecord(
                "mars-key-1", "MARS", "Ed25519", SAMPLE_PUBKEY_B64,
                KeyStatus.ACTIVE, VALID_FROM, null))
                .isInstanceOf(NullPointerException.class);
    }
}
