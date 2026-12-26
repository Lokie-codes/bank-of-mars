package com.bankofmars.wire.crypto;

import java.time.Instant;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Immutable metadata record representing a Mars or Earth Ed25519 public signing key.
 *
 * <p>Private keys never appear in this record; per ADR-008 they reside exclusively in KMS/HSM
 * (or ephemeral dev/test keystores).
 */
public record SigningKeyRecord(
        String keyId,
        String ownerPlanet,
        String algorithm,
        String publicKeyB64,
        KeyStatus status,
        Instant validFrom,
        Instant verifyUntil
) {
    /** The sole supported interplanetary wire signing algorithm. */
    public static final String ALGORITHM_ED25519 = "Ed25519";

    /** Maximum permitted length of {@code keyId}. */
    public static final int MAX_KEY_ID_LENGTH = 128;

    private static final Pattern KEY_ID_PATTERN = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._:-]*$");
    private static final Set<String> ALLOWED_OWNER_PLANETS = Set.of("MARS", "EARTH");

    public SigningKeyRecord {
        if (keyId == null || keyId.isBlank()) {
            throw new IllegalArgumentException("keyId must not be null or blank");
        }
        if (keyId.length() > MAX_KEY_ID_LENGTH) {
            throw new IllegalArgumentException(
                    "keyId length must be <= " + MAX_KEY_ID_LENGTH + ", got " + keyId.length());
        }
        if (!KEY_ID_PATTERN.matcher(keyId).matches()) {
            throw new IllegalArgumentException(
                    "keyId must match " + KEY_ID_PATTERN.pattern() + ", got '" + keyId + "'");
        }
        if (ownerPlanet == null || !ALLOWED_OWNER_PLANETS.contains(ownerPlanet)) {
            throw new IllegalArgumentException(
                    "ownerPlanet must be one of " + ALLOWED_OWNER_PLANETS + ", got '" + ownerPlanet + "'");
        }
        if (!ALGORITHM_ED25519.equals(algorithm)) {
            throw new IllegalArgumentException(
                    "algorithm must be '" + ALGORITHM_ED25519 + "', got '" + algorithm + "'");
        }
        if (publicKeyB64 == null || publicKeyB64.isBlank()) {
            throw new IllegalArgumentException("publicKeyB64 must not be null or blank");
        }
        Objects.requireNonNull(status, "status must not be null");
        Objects.requireNonNull(validFrom, "validFrom must not be null");
        Objects.requireNonNull(verifyUntil, "verifyUntil must not be null");
        if (!verifyUntil.isAfter(validFrom)) {
            throw new IllegalArgumentException(
                    "verifyUntil (" + verifyUntil + ") must be strictly after validFrom (" + validFrom + ")");
        }
    }

    /**
     * Returns {@code true} iff this key is permitted to verify signatures at {@code now}.
     * Both endpoints {@code validFrom} and {@code verifyUntil} are inclusive.
     */
    public boolean canVerifyAt(Instant now) {
        Objects.requireNonNull(now, "now must not be null");
        boolean statusAllowsVerify = status == KeyStatus.ACTIVE || status == KeyStatus.VERIFY_ONLY;
        return statusAllowsVerify && isWithinWindow(now);
    }

    /**
     * Returns {@code true} iff this key is permitted to produce new signatures at {@code now}.
     * Both endpoints {@code validFrom} and {@code verifyUntil} are inclusive.
     */
    public boolean canSignAt(Instant now) {
        Objects.requireNonNull(now, "now must not be null");
        return status == KeyStatus.ACTIVE && isWithinWindow(now);
    }

    private boolean isWithinWindow(Instant now) {
        return !now.isBefore(validFrom) && !now.isAfter(verifyUntil);
    }
}
