package com.bankofmars.wire.crypto;

import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.interfaces.EdECPrivateKey;
import java.security.interfaces.EdECPublicKey;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.NamedParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.Objects;

/**
 * Pure JDK 21 codec for generating and Base64-encoding/decoding Ed25519 keys.
 *
 * <p>Public keys use standard X.509 SubjectPublicKeyInfo encoding; private keys use
 * standard PKCS#8 PrivateKeyInfo encoding (intended for dev/test keystores only).
 */
public final class Ed25519KeyCodec {

    private static final String ALGORITHM = "Ed25519";
    private static final String X509_FORMAT = "X.509";
    private static final String PKCS8_FORMAT = "PKCS#8";

    private Ed25519KeyCodec() {
    }

    /** Generates a new Ed25519 key pair using the JDK JCA provider. */
    public static KeyPair generateKeyPair() {
        try {
            return KeyPairGenerator.getInstance(ALGORITHM).generateKeyPair();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("JDK does not provide Ed25519 KeyPairGenerator", ex);
        }
    }

    /** Encodes an Ed25519 {@link PublicKey} in X.509 DER format as standard Base64. */
    public static String encodePublicKey(PublicKey publicKey) {
        Objects.requireNonNull(publicKey, "publicKey must not be null");
        requireEd25519PublicKey(publicKey);
        if (!X509_FORMAT.equalsIgnoreCase(publicKey.getFormat())) {
            throw new IllegalArgumentException(
                    "Expected X.509 public key encoding, got '" + publicKey.getFormat() + "'");
        }
        byte[] encoded = publicKey.getEncoded();
        if (encoded == null || encoded.length == 0) {
            throw new IllegalArgumentException("Public key does not expose encoded X.509 bytes");
        }
        return Base64.getEncoder().encodeToString(encoded);
    }

    /** Decodes a Base64-encoded X.509 Ed25519 public key into a {@link PublicKey}. */
    public static PublicKey decodePublicKey(String publicKeyB64) {
        if (publicKeyB64 == null || publicKeyB64.isBlank()) {
            throw new IllegalArgumentException("publicKeyB64 must not be null or blank");
        }
        byte[] decoded = Base64.getDecoder().decode(publicKeyB64);
        try {
            PublicKey key = keyFactory().generatePublic(new X509EncodedKeySpec(decoded));
            requireEd25519PublicKey(key);
            return key;
        } catch (InvalidKeySpecException ex) {
            throw new IllegalArgumentException("Invalid X.509 Ed25519 public key", ex);
        }
    }

    /**
     * Encodes an Ed25519 {@link PrivateKey} in PKCS#8 DER format as standard Base64.
     * Intended strictly for dev/test keystores; never store private keys in databases or source control.
     */
    public static String encodePrivateKey(PrivateKey privateKey) {
        Objects.requireNonNull(privateKey, "privateKey must not be null");
        requireEd25519PrivateKey(privateKey);
        if (!PKCS8_FORMAT.equalsIgnoreCase(privateKey.getFormat())) {
            throw new IllegalArgumentException(
                    "Expected PKCS#8 private key encoding, got '" + privateKey.getFormat() + "'");
        }
        byte[] encoded = privateKey.getEncoded();
        if (encoded == null || encoded.length == 0) {
            throw new IllegalArgumentException("Private key does not expose encoded PKCS#8 bytes");
        }
        return Base64.getEncoder().encodeToString(encoded);
    }

    /**
     * Decodes a Base64-encoded PKCS#8 Ed25519 private key into a {@link PrivateKey}.
     * Intended strictly for dev/test keystores.
     */
    public static PrivateKey decodePrivateKey(String privateKeyB64) {
        if (privateKeyB64 == null || privateKeyB64.isBlank()) {
            throw new IllegalArgumentException("privateKeyB64 must not be null or blank");
        }
        byte[] decoded = Base64.getDecoder().decode(privateKeyB64);
        try {
            PrivateKey key = keyFactory().generatePrivate(new PKCS8EncodedKeySpec(decoded));
            requireEd25519PrivateKey(key);
            return key;
        } catch (InvalidKeySpecException ex) {
            throw new IllegalArgumentException("Invalid PKCS#8 Ed25519 private key", ex);
        }
    }

    static void requireEd25519PublicKey(PublicKey key) {
        if (!(key instanceof EdECPublicKey edKey)) {
            throw new IllegalArgumentException(
                    "Expected Ed25519 public key, got " + key.getAlgorithm());
        }
        requireEd25519Params(edKey.getParams(), "public key");
    }

    static void requireEd25519PrivateKey(PrivateKey key) {
        if (!(key instanceof EdECPrivateKey edKey)) {
            throw new IllegalArgumentException(
                    "Expected Ed25519 private key, got " + key.getAlgorithm());
        }
        requireEd25519Params(edKey.getParams(), "private key");
    }

    private static void requireEd25519Params(NamedParameterSpec params, String keyKind) {
        if (params == null || !ALGORITHM.equalsIgnoreCase(params.getName())) {
            String actual = params == null ? "null" : params.getName();
            throw new IllegalArgumentException(
                    "Expected Ed25519 curve for " + keyKind + ", got '" + actual + "'");
        }
    }

    private static KeyFactory keyFactory() {
        try {
            return KeyFactory.getInstance(ALGORITHM);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("JDK does not provide Ed25519 KeyFactory", ex);
        }
    }
}
