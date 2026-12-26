package com.bankofmars.wire.envelope;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.TimeZone;

/**
 * Deterministic RFC 8785-style canonical JSON serializer and SHA-256 hex digest helper.
 *
 * <p>Guarantees:
 * <ul>
 *   <li>Object properties and map keys sorted lexicographically (UTF-16 code unit order).</li>
 *   <li>Compact output with zero insignificant whitespace.</li>
 *   <li>UTF-8 encoding.</li>
 *   <li>ISO-8601 UTC timestamps via {@link JavaTimeModule} (never numeric epoch timestamps).</li>
 *   <li>Null POJO/record properties and null map values omitted on serialization.</li>
 * </ul>
 */
public final class CanonicalJson {

    private static final HexFormat LOWER_HEX = HexFormat.of();

    private static final ObjectMapper CANONICAL_MAPPER = JsonMapper.builder()
            .addModule(new JavaTimeModule())
            .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
            .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(SerializationFeature.INDENT_OUTPUT)
            .enable(SerializationFeature.WRITE_BIGDECIMAL_AS_PLAIN)
            .serializationInclusion(JsonInclude.Include.NON_NULL)
            .defaultTimeZone(TimeZone.getTimeZone(ZoneOffset.UTC))
            .build();

    private static final ObjectMapper TREE_READ_MAPPER = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .nodeFactory(JsonNodeFactory.withExactBigDecimals(true))
            .build();

    private CanonicalJson() {
    }

    /**
     * Serializes {@code value} into canonical UTF-8 JSON bytes with zero whitespace.
     */
    public static byte[] toCanonicalBytes(Object value) {
        Objects.requireNonNull(value, "value must not be null");
        try {
            if (value instanceof JsonNode node) {
                return CANONICAL_MAPPER.writeValueAsBytes(canonicalizeNode(node));
            }
            return CANONICAL_MAPPER.writeValueAsBytes(value);
        } catch (JsonProcessingException ex) {
            throw new IllegalArgumentException("Failed to serialize canonical JSON: " + ex.getMessage(), ex);
        }
    }

    /**
     * Serializes {@code value} into a canonical JSON string with zero whitespace.
     */
    public static String toCanonicalJson(Object value) {
        return new String(toCanonicalBytes(value), StandardCharsets.UTF_8);
    }

    /**
     * Parses an arbitrary JSON string (rejecting trailing tokens) and re-emits it
     * with recursively sorted object keys and zero insignificant whitespace.
     * Explicit JSON {@code null} values present in the input object are preserved.
     */
    public static String canonicalizeJson(String json) {
        Objects.requireNonNull(json, "json must not be null");
        if (json.isBlank()) {
            throw new IllegalArgumentException("json must not be blank");
        }
        try {
            JsonNode root = TREE_READ_MAPPER.readTree(json);
            return CANONICAL_MAPPER.writeValueAsString(canonicalizeNode(root));
        } catch (JsonProcessingException ex) {
            throw new IllegalArgumentException("Invalid JSON input: " + ex.getMessage(), ex);
        }
    }

    /**
     * Computes the lowercase 64-character hexadecimal SHA-256 digest of {@code bytes}.
     */
    public static String sha256Hex(byte[] bytes) {
        Objects.requireNonNull(bytes, "bytes must not be null");
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return LOWER_HEX.formatHex(digest.digest(bytes));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 MessageDigest unavailable", ex);
        }
    }

    /**
     * Computes the lowercase 64-character hexadecimal SHA-256 digest of the UTF-8 encoding of {@code value}.
     */
    public static String sha256Hex(String value) {
        Objects.requireNonNull(value, "value must not be null");
        return sha256Hex(value.getBytes(StandardCharsets.UTF_8));
    }

    private static Object canonicalizeNode(JsonNode node) {
        if (node.isObject()) {
            ObjectNode obj = (ObjectNode) node;
            Map<String, Object> sorted = new TreeMap<>();
            Iterator<Map.Entry<String, JsonNode>> fields = obj.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> entry = fields.next();
                sorted.put(entry.getKey(), canonicalizeNode(entry.getValue()));
            }
            return sorted;
        }
        if (node.isArray()) {
            ArrayNode array = (ArrayNode) node;
            List<Object> items = new ArrayList<>(array.size());
            for (JsonNode element : array) {
                items.add(canonicalizeNode(element));
            }
            return items;
        }
        return node;
    }
}
