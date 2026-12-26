package com.bankofmars.wire.envelope;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Objects;

/**
 * Canonical JSON codec and payload integrity verifier for {@link WireEnvelope}.
 */
public final class WireEnvelopeCodec {

    private static final ObjectMapper READ_MAPPER = JsonMapper.builder()
            .addModule(new JavaTimeModule())
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
            .build();

    private WireEnvelopeCodec() {
    }

    /**
     * Serializes {@code envelope} into canonical JSON (sorted keys, UTC ISO-8601, no whitespace).
     */
    public static String toJson(WireEnvelope envelope) {
        Objects.requireNonNull(envelope, "envelope must not be null");
        return CanonicalJson.toCanonicalJson(envelope);
    }

    /**
     * Serializes {@code envelope} into canonical UTF-8 JSON bytes.
     */
    public static byte[] toJsonBytes(WireEnvelope envelope) {
        Objects.requireNonNull(envelope, "envelope must not be null");
        return CanonicalJson.toCanonicalBytes(envelope);
    }

    /**
     * Parses and validates a {@link WireEnvelope} from JSON.
     * Unknown properties (including injected plaintext PII fields), trailing tokens,
     * and invariant violations are rejected with {@link IllegalArgumentException}.
     */
    public static WireEnvelope fromJson(String json) {
        Objects.requireNonNull(json, "json must not be null");
        if (json.isBlank()) {
            throw new IllegalArgumentException("json must not be blank");
        }
        try {
            return READ_MAPPER.readValue(json, WireEnvelope.class);
        } catch (JsonProcessingException ex) {
            Throwable cause = ex.getCause();
            String detail = cause instanceof IllegalArgumentException
                    ? cause.getMessage()
                    : ex.getMessage();
            throw new IllegalArgumentException("Invalid WireEnvelope JSON: " + detail, ex);
        }
    }

    /**
     * Verifies in constant time that {@code envelope.payloadSha256()} is present and matches
     * {@link WireEnvelope#computePayloadSha256()}.
     */
    public static boolean verifyPayloadHash(WireEnvelope envelope) {
        Objects.requireNonNull(envelope, "envelope must not be null");
        String declared = envelope.payloadSha256();
        if (declared == null) {
            return false;
        }
        String computed = envelope.computePayloadSha256();
        return MessageDigest.isEqual(
                computed.getBytes(StandardCharsets.UTF_8),
                declared.getBytes(StandardCharsets.UTF_8)
        );
    }
}
