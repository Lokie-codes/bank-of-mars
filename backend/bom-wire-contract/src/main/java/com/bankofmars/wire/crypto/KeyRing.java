package com.bankofmars.wire.crypto;

import java.security.PublicKey;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Immutable registry of Mars and Earth Ed25519 signing keys with time-bounded dual-key verification.
 */
public final class KeyRing {

    /**
     * Minimum required overlap between a key rotation instant and the outgoing key's {@code verifyUntil}.
     * Per ADR-008, 21 days covers the 14-sol solar conjunction moratorium plus queue drain and retries.
     */
    public static final Duration MINIMUM_ROTATION_OVERLAP = Duration.ofDays(21);

    private final Map<String, SigningKeyRecord> keysById;
    private final ConcurrentHashMap<String, PublicKey> decodedKeyCache = new ConcurrentHashMap<>();

    public KeyRing(Collection<SigningKeyRecord> records) {
        Objects.requireNonNull(records, "records must not be null");
        Map<String, SigningKeyRecord> map = new LinkedHashMap<>();
        for (SigningKeyRecord record : records) {
            Objects.requireNonNull(record, "record must not be null");
            SigningKeyRecord existing = map.putIfAbsent(record.keyId(), record);
            if (existing != null) {
                throw new IllegalArgumentException("Duplicate keyId in KeyRing: '" + record.keyId() + "'");
            }
        }
        this.keysById = Map.copyOf(map);
    }

    /** Creates an immutable {@link KeyRing} from the given records. */
    public static KeyRing of(SigningKeyRecord... records) {
        Objects.requireNonNull(records, "records must not be null");
        return new KeyRing(Arrays.asList(records));
    }

    /** Creates an immutable {@link KeyRing} from a map, verifying each map key matches its record's {@code keyId}. */
    public static KeyRing of(Map<String, SigningKeyRecord> keysById) {
        Objects.requireNonNull(keysById, "keysById must not be null");
        for (Map.Entry<String, SigningKeyRecord> entry : keysById.entrySet()) {
            String key = Objects.requireNonNull(entry.getKey(), "map key must not be null");
            SigningKeyRecord record = Objects.requireNonNull(entry.getValue(), "map value must not be null");
            if (!key.equals(record.keyId())) {
                throw new IllegalArgumentException(
                        "Map key '" + key + "' does not match SigningKeyRecord.keyId '" + record.keyId() + "'");
            }
        }
        return new KeyRing(keysById.values());
    }

    /** Looks up a key record by identifier. */
    public Optional<SigningKeyRecord> find(String keyId) {
        if (keyId == null || keyId.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(keysById.get(keyId));
    }

    /** Returns an unmodifiable view of all registered keys indexed by {@code keyId}. */
    public Map<String, SigningKeyRecord> keys() {
        return keysById;
    }

    /** Returns the number of registered keys. */
    public int size() {
        return keysById.size();
    }

    /**
     * Verifies {@code signatureB64} over {@code canonicalPayload} using the key identified by {@code keyId}
     * evaluated at instant {@code at}.
     */
    public VerificationResult verify(
            String keyId,
            byte[] canonicalPayload,
            String signatureB64,
            Instant at
    ) {
        Objects.requireNonNull(canonicalPayload, "canonicalPayload must not be null");
        Objects.requireNonNull(at, "at must not be null");

        if (keyId == null || keyId.isBlank()) {
            return new VerificationResult.KeyNotFound(keyId);
        }
        SigningKeyRecord record = keysById.get(keyId);
        if (record == null) {
            return new VerificationResult.KeyNotFound(keyId);
        }
        if (!record.canVerifyAt(at)) {
            return new VerificationResult.KeyNotValidForTime(
                    record.keyId(),
                    record.status(),
                    at,
                    record.validFrom(),
                    record.verifyUntil()
            );
        }

        PublicKey publicKey = decodedKeyCache.computeIfAbsent(
                record.keyId(),
                id -> Ed25519KeyCodec.decodePublicKey(record.publicKeyB64())
        );
        boolean valid = Ed25519Signer.verifyBase64(publicKey, canonicalPayload, signatureB64);
        if (valid) {
            return new VerificationResult.Valid(record.keyId(), record.ownerPlanet());
        }
        return new VerificationResult.InvalidSignature(record.keyId(), "Ed25519 signature verification failed");
    }

    /**
     * Validates that an outgoing key's {@code verifyUntil} extends at least 21 days beyond {@code rotationAt}
     * (ADR-008 dual-key overlap requirement for 14-sol conjunction blackouts).
     *
     * @throws IllegalArgumentException if {@code oldVerifyUntil} is less than 21 days after {@code rotationAt}
     */
    public static void validateOverlap(Instant rotationAt, Instant oldVerifyUntil) {
        Objects.requireNonNull(rotationAt, "rotationAt must not be null");
        Objects.requireNonNull(oldVerifyUntil, "oldVerifyUntil must not be null");
        Duration overlap = Duration.between(rotationAt, oldVerifyUntil);
        if (overlap.compareTo(MINIMUM_ROTATION_OVERLAP) < 0) {
            throw new IllegalArgumentException(
                    "Key rotation overlap must be at least " + MINIMUM_ROTATION_OVERLAP.toDays()
                            + " days (ADR-008); got " + overlap);
        }
    }
}
