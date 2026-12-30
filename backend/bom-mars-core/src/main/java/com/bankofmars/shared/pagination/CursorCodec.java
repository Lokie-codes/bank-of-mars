package com.bankofmars.shared.pagination;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;
import java.util.UUID;

/**
 * Opaque Base64URL (no padding) codec for sequence ({@code Long}) and composite
 * ({@link Instant}, {@link UUID}) pagination cursors.
 *
 * <p>Format: canonical UTF-8 payload ({@code s:<seq>} or {@code c:<epochSec>:<nano>:<uuid>})
 * suffixed with an 8-byte truncated SHA-256 integrity tag to detect corruption and casual
 * tampering (this is an unkeyed checksum, not a cryptographic MAC; authorization checks remain
 * mandatory on every query). Enforces strict Base64URL alphabet, no padding, canonical re-encoding,
 * and {@link #MAX_CURSOR_LENGTH}.
 */
public final class CursorCodec {

    public static final int MAX_CURSOR_LENGTH = 256;

    private static final int CHECKSUM_BYTES = 8;
    private static final String SEQUENCE_PREFIX = "s";
    private static final String COMPOSITE_PREFIX = "c";
    private static final String QUEUE_PREFIX = "q";
    private static final char DELIMITER = ':';

    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();

    private CursorCodec() {
    }

    public static String encodeSequence(long sequence) {
        String payload = SEQUENCE_PREFIX + DELIMITER + sequence;
        return encodeWithChecksum(payload);
    }

    public static long decodeSequence(String cursor) {
        String payload = decodeAndVerify(cursor);
        String[] parts = payload.split(String.valueOf(DELIMITER), -1);
        if (parts.length != 2 || !SEQUENCE_PREFIX.equals(parts[0])) {
            throw new IllegalArgumentException("Malformed sequence cursor");
        }
        return parseCanonicalLong(parts[1], "sequence");
    }

    public static String encodeComposite(Instant timestamp, UUID id) {
        Objects.requireNonNull(timestamp, "timestamp must not be null");
        Objects.requireNonNull(id, "id must not be null");
        String payload = COMPOSITE_PREFIX
                + DELIMITER + timestamp.getEpochSecond()
                + DELIMITER + timestamp.getNano()
                + DELIMITER + id;
        return encodeWithChecksum(payload);
    }

    public static CompositeCursor decodeComposite(String cursor) {
        String payload = decodeAndVerify(cursor);
        String[] parts = payload.split(String.valueOf(DELIMITER), -1);
        if (parts.length != 4 || !COMPOSITE_PREFIX.equals(parts[0])) {
            throw new IllegalArgumentException("Malformed composite cursor");
        }

        long epochSecond = parseCanonicalLong(parts[1], "epochSecond");
        int nano = parseCanonicalInt(parts[2], "nano");
        if (nano < 0 || nano > 999_999_999) {
            throw new IllegalArgumentException("Malformed composite cursor: nano out of range");
        }

        final Instant timestamp;
        try {
            timestamp = Instant.ofEpochSecond(epochSecond, nano);
        } catch (DateTimeException | ArithmeticException ex) {
            throw new IllegalArgumentException("Malformed composite cursor: invalid timestamp", ex);
        }

        final UUID id;
        try {
            id = UUID.fromString(parts[3]);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Malformed composite cursor: invalid UUID", ex);
        }
        if (!id.toString().equals(parts[3])) {
            throw new IllegalArgumentException("Malformed composite cursor: non-canonical UUID");
        }

        return new CompositeCursor(timestamp, id);
    }

    public static String encodeQueueCursor(int priority, Instant nextRetryAt, long messageSeq) {
        Objects.requireNonNull(nextRetryAt, "nextRetryAt must not be null");
        String payload = QUEUE_PREFIX
                + DELIMITER + priority
                + DELIMITER + nextRetryAt.getEpochSecond()
                + DELIMITER + nextRetryAt.getNano()
                + DELIMITER + messageSeq;
        return encodeWithChecksum(payload);
    }

    public static QueueCursor decodeQueueCursor(String cursor) {
        String payload = decodeAndVerify(cursor);
        String[] parts = payload.split(String.valueOf(DELIMITER), -1);
        if (parts.length != 5 || !QUEUE_PREFIX.equals(parts[0])) {
            throw new IllegalArgumentException("Malformed queue cursor");
        }
        int priority = parseCanonicalInt(parts[1], "priority");
        long epochSecond = parseCanonicalLong(parts[2], "epochSecond");
        int nano = parseCanonicalInt(parts[3], "nano");
        if (nano < 0 || nano > 999_999_999) {
            throw new IllegalArgumentException("Malformed queue cursor: nano out of range");
        }
        final Instant nextRetryAt;
        try {
            nextRetryAt = Instant.ofEpochSecond(epochSecond, nano);
        } catch (DateTimeException | ArithmeticException ex) {
            throw new IllegalArgumentException("Malformed queue cursor: invalid timestamp", ex);
        }
        long messageSeq = parseCanonicalLong(parts[4], "messageSeq");
        return new QueueCursor(priority, nextRetryAt, messageSeq);
    }

    private static String encodeWithChecksum(String payload) {
        byte[] payloadBytes = payload.getBytes(StandardCharsets.UTF_8);
        byte[] checksum = sha256Prefix(payloadBytes);
        byte[] combined = new byte[payloadBytes.length + CHECKSUM_BYTES];
        System.arraycopy(payloadBytes, 0, combined, 0, payloadBytes.length);
        System.arraycopy(checksum, 0, combined, payloadBytes.length, CHECKSUM_BYTES);

        String encoded = ENCODER.encodeToString(combined);
        if (encoded.length() > MAX_CURSOR_LENGTH) {
            throw new IllegalArgumentException(
                    "Encoded cursor exceeds max length of " + MAX_CURSOR_LENGTH + ": " + encoded.length());
        }
        return encoded;
    }

    private static String decodeAndVerify(String cursor) {
        if (cursor == null || cursor.isEmpty()) {
            throw new IllegalArgumentException("Cursor must not be null or empty");
        }
        if (cursor.length() > MAX_CURSOR_LENGTH) {
            throw new IllegalArgumentException(
                    "Cursor exceeds max length of " + MAX_CURSOR_LENGTH);
        }
        for (int i = 0; i < cursor.length(); i++) {
            char c = cursor.charAt(i);
            if (!isUnpaddedBase64UrlChar(c)) {
                throw new IllegalArgumentException("Cursor contains invalid Base64URL character");
            }
        }

        final byte[] raw;
        try {
            raw = DECODER.decode(cursor);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Cursor is not valid Base64URL", ex);
        }

        // Rejects non-zero trailing padding bits and any non-canonical representation.
        if (!ENCODER.encodeToString(raw).equals(cursor)) {
            throw new IllegalArgumentException("Cursor is not canonically Base64URL-encoded");
        }
        if (raw.length <= CHECKSUM_BYTES) {
            throw new IllegalArgumentException("Cursor payload is too short");
        }

        int payloadLength = raw.length - CHECKSUM_BYTES;
        byte[] payloadBytes = Arrays.copyOfRange(raw, 0, payloadLength);
        byte[] providedChecksum = Arrays.copyOfRange(raw, payloadLength, raw.length);
        byte[] expectedChecksum = sha256Prefix(payloadBytes);
        if (!MessageDigest.isEqual(expectedChecksum, providedChecksum)) {
            throw new IllegalArgumentException("Cursor checksum verification failed");
        }

        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(payloadBytes))
                    .toString();
        } catch (CharacterCodingException ex) {
            throw new IllegalArgumentException("Cursor payload is not valid UTF-8", ex);
        }
    }

    private static byte[] sha256Prefix(byte[] payloadBytes) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] fullHash = digest.digest(payloadBytes);
            return Arrays.copyOf(fullHash, CHECKSUM_BYTES);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 MessageDigest unavailable", ex);
        }
    }

    private static boolean isUnpaddedBase64UrlChar(char c) {
        return (c >= 'A' && c <= 'Z')
                || (c >= 'a' && c <= 'z')
                || (c >= '0' && c <= '9')
                || c == '-'
                || c == '_';
    }

    private static long parseCanonicalLong(String raw, String field) {
        final long value;
        try {
            value = Long.parseLong(raw);
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Malformed cursor: invalid " + field, ex);
        }
        if (!Long.toString(value).equals(raw)) {
            throw new IllegalArgumentException("Malformed cursor: non-canonical " + field);
        }
        return value;
    }

    private static int parseCanonicalInt(String raw, String field) {
        final int value;
        try {
            value = Integer.parseInt(raw);
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Malformed cursor: invalid " + field, ex);
        }
        if (!Integer.toString(value).equals(raw)) {
            throw new IllegalArgumentException("Malformed cursor: non-canonical " + field);
        }
        return value;
    }

    /**
     * Decoded composite keyset cursor pairing a UTC {@link Instant} with a tie-breaking {@link UUID}.
     */
    public record CompositeCursor(Instant timestamp, UUID id) {
        public CompositeCursor {
            Objects.requireNonNull(timestamp, "timestamp must not be null");
            Objects.requireNonNull(id, "id must not be null");
        }
    }

    /**
     * Decoded keyset cursor for {@code earth_settlements} queue ordering
     * ({@code priority ASC, next_retry_at ASC, message_seq ASC}).
     */
    public record QueueCursor(int priority, Instant nextRetryAt, long messageSeq) {
        public QueueCursor {
            Objects.requireNonNull(nextRetryAt, "nextRetryAt must not be null");
        }
    }
}
