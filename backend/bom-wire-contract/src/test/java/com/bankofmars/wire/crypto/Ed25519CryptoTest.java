package com.bankofmars.wire.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.util.Base64;
import org.junit.jupiter.api.Test;

class Ed25519CryptoTest {

    private static final byte[] CANONICAL_PAYLOAD =
            "{\"envelopeVersion\":1,\"originPlanet\":\"MARS\",\"messageSeq\":10482,\"amountMinor\":15000}"
                    .getBytes(StandardCharsets.UTF_8);

    @Test
    void keyCodecRoundTripsPublicAndPrivateKeys() {
        KeyPair generated = Ed25519KeyCodec.generateKeyPair();

        String pubB64 = Ed25519KeyCodec.encodePublicKey(generated.getPublic());
        String privB64 = Ed25519KeyCodec.encodePrivateKey(generated.getPrivate());

        PublicKey decodedPub = Ed25519KeyCodec.decodePublicKey(pubB64);
        PrivateKey decodedPriv = Ed25519KeyCodec.decodePrivateKey(privB64);

        assertThat(decodedPub.getEncoded()).isEqualTo(generated.getPublic().getEncoded());
        assertThat(decodedPriv.getEncoded()).isEqualTo(generated.getPrivate().getEncoded());

        String sig = Ed25519Signer.signBase64(decodedPriv, CANONICAL_PAYLOAD);
        assertThat(Base64.getDecoder().decode(sig)).hasSize(64);
        assertThat(Ed25519Signer.verifyBase64(decodedPub, CANONICAL_PAYLOAD, sig)).isTrue();
    }

    @Test
    void rejectsSingleBytePayloadTamper() {
        KeyPair keyPair = Ed25519KeyCodec.generateKeyPair();
        String sig = Ed25519Signer.signBase64(keyPair.getPrivate(), CANONICAL_PAYLOAD);

        byte[] tampered = CANONICAL_PAYLOAD.clone();
        tampered[tampered.length - 3] ^= 0x01;

        assertThat(Ed25519Signer.verifyBase64(keyPair.getPublic(), tampered, sig)).isFalse();
    }

    @Test
    void rejectsWrongKeyAndMalformedSignatures() {
        KeyPair signer = Ed25519KeyCodec.generateKeyPair();
        KeyPair other = Ed25519KeyCodec.generateKeyPair();

        String sig = Ed25519Signer.signBase64(signer.getPrivate(), CANONICAL_PAYLOAD);
        assertThat(Ed25519Signer.verifyBase64(other.getPublic(), CANONICAL_PAYLOAD, sig)).isFalse();

        byte[] sigBytes = Base64.getDecoder().decode(sig);
        sigBytes[0] ^= 0x40;
        String tamperedSig = Base64.getEncoder().encodeToString(sigBytes);
        assertThat(Ed25519Signer.verifyBase64(signer.getPublic(), CANONICAL_PAYLOAD, tamperedSig)).isFalse();

        assertThat(Ed25519Signer.verifyBase64(signer.getPublic(), CANONICAL_PAYLOAD, null)).isFalse();
        assertThat(Ed25519Signer.verifyBase64(signer.getPublic(), CANONICAL_PAYLOAD, "   ")).isFalse();
        assertThat(Ed25519Signer.verifyBase64(signer.getPublic(), CANONICAL_PAYLOAD, "!!!not-base64!!!")).isFalse();
        assertThat(Ed25519Signer.verifyBase64(
                signer.getPublic(),
                CANONICAL_PAYLOAD,
                Base64.getEncoder().encodeToString(new byte[63]))).isFalse();
    }

    @Test
    void signsAndVerifiesEmptyPayload() {
        KeyPair keyPair = Ed25519KeyCodec.generateKeyPair();
        byte[] empty = new byte[0];

        String sig = Ed25519Signer.signBase64(keyPair.getPrivate(), empty);
        assertThat(Ed25519Signer.verifyBase64(keyPair.getPublic(), empty, sig)).isTrue();
        assertThat(Ed25519Signer.verifyBase64(keyPair.getPublic(), new byte[]{0}, sig)).isFalse();
    }

    @Test
    void keyCodecRejectsWrongFormatAndNonEd25519Keys() throws Exception {
        KeyPair ed25519 = Ed25519KeyCodec.generateKeyPair();
        String pubB64 = Ed25519KeyCodec.encodePublicKey(ed25519.getPublic());
        String privB64 = Ed25519KeyCodec.encodePrivateKey(ed25519.getPrivate());

        // Swapped X.509 / PKCS#8 encodings must fail cleanly.
        assertThatThrownBy(() -> Ed25519KeyCodec.decodePublicKey(privB64))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Ed25519KeyCodec.decodePrivateKey(pubB64))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Ed25519KeyCodec.decodePublicKey("not-base64***"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Ed25519KeyCodec.decodePrivateKey("  "))
                .isInstanceOf(IllegalArgumentException.class);

        // Ed448 is a distinct Edwards curve and must be rejected.
        KeyPair ed448 = KeyPairGenerator.getInstance("Ed448").generateKeyPair();
        assertThatThrownBy(() -> Ed25519KeyCodec.encodePublicKey(ed448.getPublic()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Ed25519");
        assertThatThrownBy(() -> Ed25519KeyCodec.encodePrivateKey(ed448.getPrivate()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Ed25519");

        // Encoded Ed448 X.509 / PKCS#8 bytes must also be rejected on decode.
        String ed448PubB64 = Base64.getEncoder().encodeToString(ed448.getPublic().getEncoded());
        String ed448PrivB64 = Base64.getEncoder().encodeToString(ed448.getPrivate().getEncoded());
        assertThatThrownBy(() -> Ed25519KeyCodec.decodePublicKey(ed448PubB64))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Ed25519KeyCodec.decodePrivateKey(ed448PrivB64))
                .isInstanceOf(IllegalArgumentException.class);

        // Non-EdEC keys must be rejected by both codec and signer.
        KeyPairGenerator rsaGen = KeyPairGenerator.getInstance("RSA");
        rsaGen.initialize(2048);
        KeyPair rsa = rsaGen.generateKeyPair();
        assertThatThrownBy(() -> Ed25519Signer.signBase64(rsa.getPrivate(), CANONICAL_PAYLOAD))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Ed25519");
        assertThatThrownBy(() -> Ed25519Signer.verifyBase64(rsa.getPublic(), CANONICAL_PAYLOAD,
                Base64.getEncoder().encodeToString(new byte[64])))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Ed25519");
    }
}
