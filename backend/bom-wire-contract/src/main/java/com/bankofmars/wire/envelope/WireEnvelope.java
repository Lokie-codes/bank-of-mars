package com.bankofmars.wire.envelope;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Canonical v1 interplanetary clearing wire envelope shared between Mars core
 * and the Earth correspondent (ADR-008).
 *
 * <p><strong>Zero plaintext PII:</strong> this envelope carries only opaque/tokenized
 * account references (e.g. {@code tok_ext_...}), ledger amounts in integer minor units,
 * fixed-scale FX rate strings, light-time metadata, and Ed25519 signature metadata.
 * Raw names, emails, addresses, phone numbers, raw IBANs, and free-text transfer notes
 * are strictly forbidden.
 *
 * <p><strong>Digest &amp; signing contract:</strong>
 * <ul>
 *   <li>{@link #computePayloadSha256()} hashes the canonical JSON of the semantic payload
 *       fields (excluding {@code payloadSha256}, {@code keyId}, and {@code signatureB64}).</li>
 *   <li>{@link #signingPayloadBytes()} produces the canonical JSON UTF-8 bytes of the full
 *       envelope excluding {@code signatureB64} (committing the signature to
 *       {@code payloadSha256}, {@code keyId}, and every semantic field).</li>
 * </ul>
 */
public record WireEnvelope(
        int envelopeVersion,
        Planet originPlanet,
        long messageSeq,
        String earthRef,
        WireMessageKind kind,
        int priority,
        Instant departedAtUtc,
        long distanceKm,
        long modelledOwltMs,
        Long amountMinor,
        String currency,
        String settlementCurrency,
        String fxRate,
        String toEarthAccountRef,
        String payloadSha256,
        String keyId,
        String signatureB64,
        Long ackForSeq,
        String ackStatus,
        Map<String, String> metadata
) {

    public static final int CURRENT_VERSION = 1;

    /**
     * Anti-Sybil priority tiers from ADR-003 / ADR-009:
     * {@code 10=MEDICAL_LIFE_SUPPORT}, {@code 20=PAYROLL},
     * {@code 30=FAMILY_PERSONAL}, {@code 50=COMMERCIAL}.
     */
    public static final Set<Integer> ALLOWED_PRIORITIES = Set.of(10, 20, 30, 50);

    private static final Pattern CURRENCY_PATTERN = Pattern.compile("^[A-Z]{3}$");
    private static final Pattern FX_RATE_PATTERN = Pattern.compile("^[0-9]+\\.[0-9]{8}$");
    private static final Pattern SHA256_HEX_PATTERN = Pattern.compile("^[0-9a-f]{64}$");

    private static final Set<String> FORBIDDEN_PII_KEYS = Set.of(
            "email",
            "phone",
            "phonenumber",
            "mobile",
            "address",
            "streetaddress",
            "postalcode",
            "fullname",
            "firstname",
            "lastname",
            "sendername",
            "recipientname",
            "dateofbirth",
            "dob",
            "ssn",
            "nationalid",
            "passport",
            "rawiban",
            "iban",
            "accountnumber",
            "routingnumber",
            "transfernote",
            "freetextnote",
            "password",
            "secret",
            "privatekey",
            "pan",
            "cardnumber",
            "cvv"
    );

    public WireEnvelope {
        if (envelopeVersion != CURRENT_VERSION) {
            throw new IllegalArgumentException(
                    "envelopeVersion must be " + CURRENT_VERSION + ", got: " + envelopeVersion);
        }
        Objects.requireNonNull(originPlanet, "originPlanet must not be null");
        if (messageSeq <= 0) {
            throw new IllegalArgumentException("messageSeq must be positive, got: " + messageSeq);
        }
        requireNonBlank(earthRef, "earthRef");
        Objects.requireNonNull(kind, "kind must not be null");
        if (!ALLOWED_PRIORITIES.contains(priority)) {
            throw new IllegalArgumentException(
                    "priority must be one of " + ALLOWED_PRIORITIES + ", got: " + priority);
        }
        Objects.requireNonNull(departedAtUtc, "departedAtUtc must not be null");
        if (distanceKm <= 0) {
            throw new IllegalArgumentException("distanceKm must be positive, got: " + distanceKm);
        }
        if (modelledOwltMs < 0) {
            throw new IllegalArgumentException("modelledOwltMs must be non-negative, got: " + modelledOwltMs);
        }

        if (kind.isPayment()) {
            if (amountMinor == null || amountMinor <= 0) {
                throw new IllegalArgumentException(
                        "amountMinor must be positive for payment kind " + kind + ", got: " + amountMinor);
            }
            requireCurrency(currency, "currency");
            requireCurrency(settlementCurrency, "settlementCurrency");
            requirePositiveFxRate(fxRate);
            if (kind == WireMessageKind.MARS_TO_EARTH_PAYMENT) {
                requireNonBlank(toEarthAccountRef, "toEarthAccountRef");
            } else if (toEarthAccountRef != null && toEarthAccountRef.isBlank()) {
                throw new IllegalArgumentException("toEarthAccountRef must not be blank when present");
            }
        } else {
            if (amountMinor != null && amountMinor <= 0) {
                throw new IllegalArgumentException("amountMinor must be positive when present, got: " + amountMinor);
            }
            if (currency != null) {
                requireCurrency(currency, "currency");
            }
            if (settlementCurrency != null) {
                requireCurrency(settlementCurrency, "settlementCurrency");
            }
            if (fxRate != null) {
                requirePositiveFxRate(fxRate);
            }
            if (toEarthAccountRef != null && toEarthAccountRef.isBlank()) {
                throw new IllegalArgumentException("toEarthAccountRef must not be blank when present");
            }
        }

        if (payloadSha256 != null && !SHA256_HEX_PATTERN.matcher(payloadSha256).matches()) {
            throw new IllegalArgumentException(
                    "payloadSha256 must be lowercase 64-char hex when present");
        }
        requireNonBlank(keyId, "keyId");
        if (signatureB64 != null && signatureB64.isBlank()) {
            throw new IllegalArgumentException("signatureB64 must not be blank when present");
        }

        if (kind == WireMessageKind.SETTLEMENT_ACK) {
            if (ackForSeq == null || ackForSeq <= 0) {
                throw new IllegalArgumentException(
                        "ackForSeq must be positive for SETTLEMENT_ACK, got: " + ackForSeq);
            }
            requireNonBlank(ackStatus, "ackStatus");
        } else {
            if (ackForSeq != null && ackForSeq <= 0) {
                throw new IllegalArgumentException("ackForSeq must be positive when present, got: " + ackForSeq);
            }
            if (ackStatus != null && ackStatus.isBlank()) {
                throw new IllegalArgumentException("ackStatus must not be blank when present");
            }
        }

        if (metadata != null) {
            TreeMap<String, String> copy = new TreeMap<>();
            for (Map.Entry<String, String> entry : metadata.entrySet()) {
                String k = entry.getKey();
                String v = entry.getValue();
                if (k == null || k.isBlank()) {
                    throw new IllegalArgumentException("metadata keys must not be null or blank");
                }
                if (v == null) {
                    throw new IllegalArgumentException("metadata value must not be null for key: " + k);
                }
                String normalizedKey = normalizeKey(k);
                if (FORBIDDEN_PII_KEYS.contains(normalizedKey)) {
                    throw new IllegalArgumentException("metadata must not contain plaintext PII key: " + k);
                }
                copy.put(k, v);
            }
            metadata = Collections.unmodifiableMap(copy);
        }
    }

    /**
     * Returns canonical JSON UTF-8 bytes covering the full envelope except {@code signatureB64}.
     * Used as the exact byte input for Ed25519 signing and verification.
     */
    public byte[] signingPayloadBytes() {
        Map<String, Object> fields = semanticPayloadMap();
        putIfNonNull(fields, "keyId", keyId);
        putIfNonNull(fields, "payloadSha256", payloadSha256);
        return CanonicalJson.toCanonicalBytes(fields);
    }

    /**
     * Computes the lowercase 64-character hex SHA-256 hash over the canonical JSON
     * of this envelope's semantic payload fields (excluding {@code payloadSha256},
     * {@code keyId}, and {@code signatureB64}).
     */
    public String computePayloadSha256() {
        return CanonicalJson.sha256Hex(CanonicalJson.toCanonicalBytes(semanticPayloadMap()));
    }

    /**
     * Returns a copy of this envelope with {@code payloadSha256} replaced.
     */
    public WireEnvelope withPayloadSha256(String newPayloadSha256) {
        return new WireEnvelope(
                envelopeVersion,
                originPlanet,
                messageSeq,
                earthRef,
                kind,
                priority,
                departedAtUtc,
                distanceKm,
                modelledOwltMs,
                amountMinor,
                currency,
                settlementCurrency,
                fxRate,
                toEarthAccountRef,
                newPayloadSha256,
                keyId,
                signatureB64,
                ackForSeq,
                ackStatus,
                metadata
        );
    }

    /**
     * Returns a copy of this envelope with {@code payloadSha256} populated from
     * {@link #computePayloadSha256()}.
     */
    public WireEnvelope withComputedPayloadSha256() {
        return withPayloadSha256(computePayloadSha256());
    }

    /**
     * Returns a copy of this envelope with {@code signatureB64} replaced.
     */
    public WireEnvelope withSignature(String newSignatureB64) {
        return new WireEnvelope(
                envelopeVersion,
                originPlanet,
                messageSeq,
                earthRef,
                kind,
                priority,
                departedAtUtc,
                distanceKm,
                modelledOwltMs,
                amountMinor,
                currency,
                settlementCurrency,
                fxRate,
                toEarthAccountRef,
                payloadSha256,
                keyId,
                newSignatureB64,
                ackForSeq,
                ackStatus,
                metadata
        );
    }

    /**
     * Creates a fluent builder initialized with {@code envelopeVersion = 1} and {@code priority = 50}.
     */
    public static Builder builder() {
        return new Builder();
    }

    private Map<String, Object> semanticPayloadMap() {
        Map<String, Object> fields = new TreeMap<>();
        fields.put("departedAtUtc", departedAtUtc);
        fields.put("distanceKm", distanceKm);
        fields.put("earthRef", earthRef);
        fields.put("envelopeVersion", envelopeVersion);
        fields.put("kind", kind);
        fields.put("messageSeq", messageSeq);
        fields.put("modelledOwltMs", modelledOwltMs);
        fields.put("originPlanet", originPlanet);
        fields.put("priority", priority);
        putIfNonNull(fields, "ackForSeq", ackForSeq);
        putIfNonNull(fields, "ackStatus", ackStatus);
        putIfNonNull(fields, "amountMinor", amountMinor);
        putIfNonNull(fields, "currency", currency);
        putIfNonNull(fields, "fxRate", fxRate);
        putIfNonNull(fields, "metadata", metadata);
        putIfNonNull(fields, "settlementCurrency", settlementCurrency);
        putIfNonNull(fields, "toEarthAccountRef", toEarthAccountRef);
        return fields;
    }

    private static void putIfNonNull(Map<String, Object> map, String key, Object value) {
        if (value != null) {
            map.put(key, value);
        }
    }

    private static void requireNonBlank(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be null or blank");
        }
    }

    private static void requireCurrency(String value, String fieldName) {
        if (value == null || !CURRENCY_PATTERN.matcher(value).matches()) {
            throw new IllegalArgumentException(
                    fieldName + " must be a 3-letter uppercase currency code, got: " + value);
        }
    }

    private static void requirePositiveFxRate(String value) {
        if (value == null || !FX_RATE_PATTERN.matcher(value).matches()) {
            throw new IllegalArgumentException(
                    "fxRate must be a fixed-scale decimal string with 8 fractional digits, got: " + value);
        }
        if (new BigDecimal(value).signum() <= 0) {
            throw new IllegalArgumentException("fxRate must be positive, got: " + value);
        }
    }

    private static String normalizeKey(String key) {
        return key.toLowerCase(Locale.ROOT).replace("_", "").replace("-", "");
    }

    /**
     * Fluent builder for {@link WireEnvelope}. Automatically computes {@code payloadSha256}
     * on {@link #build()} if not explicitly provided.
     */
    public static final class Builder {
        private int envelopeVersion = CURRENT_VERSION;
        private Planet originPlanet;
        private long messageSeq;
        private String earthRef;
        private WireMessageKind kind;
        private int priority = 50;
        private Instant departedAtUtc;
        private long distanceKm;
        private long modelledOwltMs;
        private Long amountMinor;
        private String currency;
        private String settlementCurrency;
        private String fxRate;
        private String toEarthAccountRef;
        private String payloadSha256;
        private String keyId;
        private String signatureB64;
        private Long ackForSeq;
        private String ackStatus;
        private Map<String, String> metadata;

        private Builder() {
        }

        public Builder envelopeVersion(int envelopeVersion) {
            this.envelopeVersion = envelopeVersion;
            return this;
        }

        public Builder originPlanet(Planet originPlanet) {
            this.originPlanet = originPlanet;
            return this;
        }

        public Builder messageSeq(long messageSeq) {
            this.messageSeq = messageSeq;
            return this;
        }

        public Builder earthRef(String earthRef) {
            this.earthRef = earthRef;
            return this;
        }

        public Builder kind(WireMessageKind kind) {
            this.kind = kind;
            return this;
        }

        public Builder priority(int priority) {
            this.priority = priority;
            return this;
        }

        public Builder departedAtUtc(Instant departedAtUtc) {
            this.departedAtUtc = departedAtUtc;
            return this;
        }

        public Builder distanceKm(long distanceKm) {
            this.distanceKm = distanceKm;
            return this;
        }

        public Builder modelledOwltMs(long modelledOwltMs) {
            this.modelledOwltMs = modelledOwltMs;
            return this;
        }

        public Builder amountMinor(Long amountMinor) {
            this.amountMinor = amountMinor;
            return this;
        }

        public Builder currency(String currency) {
            this.currency = currency;
            return this;
        }

        public Builder settlementCurrency(String settlementCurrency) {
            this.settlementCurrency = settlementCurrency;
            return this;
        }

        public Builder fxRate(String fxRate) {
            this.fxRate = fxRate;
            return this;
        }

        public Builder toEarthAccountRef(String toEarthAccountRef) {
            this.toEarthAccountRef = toEarthAccountRef;
            return this;
        }

        public Builder payloadSha256(String payloadSha256) {
            this.payloadSha256 = payloadSha256;
            return this;
        }

        public Builder keyId(String keyId) {
            this.keyId = keyId;
            return this;
        }

        public Builder signatureB64(String signatureB64) {
            this.signatureB64 = signatureB64;
            return this;
        }

        public Builder ackForSeq(Long ackForSeq) {
            this.ackForSeq = ackForSeq;
            return this;
        }

        public Builder ackStatus(String ackStatus) {
            this.ackStatus = ackStatus;
            return this;
        }

        public Builder metadata(Map<String, String> metadata) {
            this.metadata = metadata;
            return this;
        }

        public WireEnvelope build() {
            WireEnvelope envelope = new WireEnvelope(
                    envelopeVersion,
                    originPlanet,
                    messageSeq,
                    earthRef,
                    kind,
                    priority,
                    departedAtUtc,
                    distanceKm,
                    modelledOwltMs,
                    amountMinor,
                    currency,
                    settlementCurrency,
                    fxRate,
                    toEarthAccountRef,
                    payloadSha256,
                    keyId,
                    signatureB64,
                    ackForSeq,
                    ackStatus,
                    metadata
            );
            return payloadSha256 == null ? envelope.withComputedPayloadSha256() : envelope;
        }
    }
}
