package com.bankofmars.wire.crypto;

import java.time.Instant;
import java.util.Objects;

/**
 * Exhaustive result returned by {@link KeyRing#verify(String, byte[], String, Instant)}.
 */
public sealed interface VerificationResult
        permits VerificationResult.Valid,
                VerificationResult.KeyNotFound,
                VerificationResult.KeyNotValidForTime,
                VerificationResult.InvalidSignature {

    /** Returns {@code true} iff signature verification succeeded. */
    default boolean isValid() {
        return this instanceof Valid;
    }

    /** Signature verified cleanly against an active or verify-only key inside its validity window. */
    record Valid(String keyId, String ownerPlanet) implements VerificationResult {
        public Valid {
            if (keyId == null || keyId.isBlank()) {
                throw new IllegalArgumentException("keyId must not be null or blank");
            }
            if (ownerPlanet == null || ownerPlanet.isBlank()) {
                throw new IllegalArgumentException("ownerPlanet must not be null or blank");
            }
        }
    }

    /** No key with the supplied {@code keyId} exists in the ring. */
    record KeyNotFound(String keyId) implements VerificationResult {
    }

    /** The key exists, but its lifecycle status or validity window does not permit verification at {@code at}. */
    record KeyNotValidForTime(
            String keyId,
            KeyStatus status,
            Instant at,
            Instant validFrom,
            Instant verifyUntil
    ) implements VerificationResult {
        public KeyNotValidForTime {
            Objects.requireNonNull(keyId, "keyId must not be null");
            Objects.requireNonNull(status, "status must not be null");
            Objects.requireNonNull(at, "at must not be null");
            Objects.requireNonNull(validFrom, "validFrom must not be null");
            Objects.requireNonNull(verifyUntil, "verifyUntil must not be null");
        }
    }

    /** The key was eligible for verification, but the signature was malformed or did not match the payload. */
    record InvalidSignature(String keyId, String reason) implements VerificationResult {
        public InvalidSignature {
            Objects.requireNonNull(keyId, "keyId must not be null");
            Objects.requireNonNull(reason, "reason must not be null");
        }
    }
}
