package com.bankofmars.wire.crypto;

import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.SignatureException;
import java.util.Base64;
import java.util.Objects;

/**
 * Pure JDK 21 Ed25519 signer and verifier over canonical payload bytes.
 */
public final class Ed25519Signer {

    private static final String ALGORITHM = "Ed25519";
    private static final int ED25519_SIGNATURE_BYTES = 64;

    private Ed25519Signer() {
    }

    /** Signs {@code canonicalPayload} with an Ed25519 private key and returns standard Base64. */
    public static String signBase64(PrivateKey privateKey, byte[] canonicalPayload) {
        Objects.requireNonNull(privateKey, "privateKey must not be null");
        Objects.requireNonNull(canonicalPayload, "canonicalPayload must not be null");
        Ed25519KeyCodec.requireEd25519PrivateKey(privateKey);

        try {
            Signature signature = Signature.getInstance(ALGORITHM);
            signature.initSign(privateKey);
            signature.update(canonicalPayload);
            return Base64.getEncoder().encodeToString(signature.sign());
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("JDK does not provide Ed25519 Signature", ex);
        } catch (InvalidKeyException ex) {
            throw new IllegalArgumentException("Invalid Ed25519 private key for signing", ex);
        } catch (SignatureException ex) {
            throw new IllegalStateException("Failed to sign payload with Ed25519", ex);
        }
    }

    /**
     * Verifies a Base64-encoded Ed25519 signature over {@code canonicalPayload}.
     *
     * <p>Returns {@code false} for blank, malformed Base64, wrong-length, or non-matching signatures.
     */
    public static boolean verifyBase64(PublicKey publicKey, byte[] canonicalPayload, String signatureB64) {
        Objects.requireNonNull(publicKey, "publicKey must not be null");
        Objects.requireNonNull(canonicalPayload, "canonicalPayload must not be null");
        Ed25519KeyCodec.requireEd25519PublicKey(publicKey);

        if (signatureB64 == null || signatureB64.isBlank()) {
            return false;
        }
        final byte[] signatureBytes;
        try {
            signatureBytes = Base64.getDecoder().decode(signatureB64);
        } catch (IllegalArgumentException ex) {
            return false;
        }
        if (signatureBytes.length != ED25519_SIGNATURE_BYTES) {
            return false;
        }

        try {
            Signature signature = Signature.getInstance(ALGORITHM);
            signature.initVerify(publicKey);
            signature.update(canonicalPayload);
            return signature.verify(signatureBytes);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("JDK does not provide Ed25519 Signature", ex);
        } catch (InvalidKeyException ex) {
            throw new IllegalArgumentException("Invalid Ed25519 public key for verification", ex);
        } catch (SignatureException ex) {
            return false;
        }
    }
}
