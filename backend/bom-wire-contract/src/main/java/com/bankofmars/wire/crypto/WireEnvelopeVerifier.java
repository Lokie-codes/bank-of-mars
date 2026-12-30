package com.bankofmars.wire.crypto;

import com.bankofmars.wire.envelope.WireEnvelope;
import com.bankofmars.wire.envelope.WireEnvelopeCodec;
import java.security.PublicKey;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Shared pure-Java integrity and Ed25519 signature verification checks for inbound
 * {@link WireEnvelope} messages on both Mars and Earth wire receivers (ADR-008).
 *
 * <p>Contains zero Spring, JDBC, or logging dependencies so {@code bom-wire-contract} remains pure.
 */
public final class WireEnvelopeVerifier {

    /** Canonical rejection codes returned identically across Mars and Earth wire endpoints. */
    public enum RejectionReason {
        MISSING_EARTH_REF(400),
        HASH_MISMATCH(400),
        UNKNOWN_KEY_ID(401),
        KEY_NOT_VALID_FOR_TIME(401),
        MISSING_SIGNATURE(401),
        INVALID_SIGNATURE(401);

        private final int httpStatus;

        RejectionReason(int httpStatus) {
            this.httpStatus = httpStatus;
        }

        public int httpStatus() {
            return httpStatus;
        }
    }

    private WireEnvelopeVerifier() {
    }

    /**
     * Checks envelope presence of {@code earthRef} and {@code payloadSha256} integrity.
     *
     * @return empty if valid, or the canonical {@link RejectionReason} (HTTP 400)
     */
    public static Optional<RejectionReason> validateIntegrity(WireEnvelope env) {
        Objects.requireNonNull(env, "env must not be null");
        if (env.earthRef() == null || env.earthRef().isBlank()) {
            return Optional.of(RejectionReason.MISSING_EARTH_REF);
        }
        if (!WireEnvelopeCodec.verifyPayloadHash(env)) {
            return Optional.of(RejectionReason.HASH_MISMATCH);
        }
        return Optional.empty();
    }

    /**
     * Verifies an envelope's Ed25519 signature against the resolved {@link SigningKeyRecord} at {@code now}.
     *
     * <p>When {@code keyRecord} is empty and {@code requireKnownKey} is {@code false}, verification is
     * skipped (explicit opt-out for local dev only). When {@code requireKnownKey} is {@code true}
     * (the default on both planets), unknown keys fail closed with {@link RejectionReason#UNKNOWN_KEY_ID}.
     *
     * @return empty if accepted, or the canonical {@link RejectionReason} (HTTP 401)
     */
    public static Optional<RejectionReason> verifySignature(
            WireEnvelope env,
            Optional<SigningKeyRecord> keyRecord,
            Instant now,
            boolean requireKnownKey) {
        Objects.requireNonNull(env, "env must not be null");
        Objects.requireNonNull(keyRecord, "keyRecord must not be null");
        Objects.requireNonNull(now, "now must not be null");

        if (keyRecord.isEmpty()) {
            return requireKnownKey ? Optional.of(RejectionReason.UNKNOWN_KEY_ID) : Optional.empty();
        }
        SigningKeyRecord key = keyRecord.get();
        if (!key.canVerifyAt(now)) {
            return Optional.of(RejectionReason.KEY_NOT_VALID_FOR_TIME);
        }
        if (env.signatureB64() == null || env.signatureB64().isBlank()) {
            return Optional.of(RejectionReason.MISSING_SIGNATURE);
        }
        PublicKey publicKey = Ed25519KeyCodec.decodePublicKey(key.publicKeyB64());
        boolean ok = Ed25519Signer.verifyBase64(publicKey, env.signingPayloadBytes(), env.signatureB64());
        return ok ? Optional.empty() : Optional.of(RejectionReason.INVALID_SIGNATURE);
    }
}
