package com.bankofmars.shared.pagination;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CursorCodecTest {

    private static final Pattern UNPADDED_BASE64_URL = Pattern.compile("^[A-Za-z0-9_-]+$");

    @ParameterizedTest
    @ValueSource(longs = {0L, 1L, 42L, -1L, Long.MAX_VALUE, Long.MIN_VALUE})
    void sequenceCursorRoundTripsAndIsUnpaddedBase64UrlWithinLimit(long sequence) {
        String encoded = CursorCodec.encodeSequence(sequence);

        assertTrue(UNPADDED_BASE64_URL.matcher(encoded).matches());
        assertFalse(encoded.contains("="));
        assertTrue(encoded.length() <= CursorCodec.MAX_CURSOR_LENGTH);
        assertEquals(sequence, CursorCodec.decodeSequence(encoded));
    }

    @Test
    void compositeCursorRoundTripsWithNanosecondPrecisionAndBounds() {
        UUID id = UUID.fromString("0194b1e0-7c22-7a80-9f12-334455667788");
        Instant[] instants = {
            Instant.EPOCH,
            Instant.parse("2026-12-24T17:04:00.123456789Z"),
            Instant.MAX,
            Instant.MIN
        };

        for (Instant instant : instants) {
            String encoded = CursorCodec.encodeComposite(instant, id);
            assertTrue(UNPADDED_BASE64_URL.matcher(encoded).matches());
            assertFalse(encoded.contains("="));
            assertTrue(encoded.length() <= CursorCodec.MAX_CURSOR_LENGTH);

            CursorCodec.CompositeCursor decoded = CursorCodec.decodeComposite(encoded);
            assertEquals(instant, decoded.timestamp());
            assertEquals(id, decoded.id());
        }
    }

    @Test
    void encodeCompositeRejectsNullArguments() {
        assertThrows(NullPointerException.class, () -> CursorCodec.encodeComposite(null, UUID.randomUUID()));
        assertThrows(NullPointerException.class, () -> CursorCodec.encodeComposite(Instant.EPOCH, null));
    }

    @Test
    void decodeRejectsSingleCharacterTamperingAnywhereInSequenceCursor() {
        String valid = CursorCodec.encodeSequence(123456789L);
        String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";

        for (int i = 0; i < valid.length(); i++) {
            char original = valid.charAt(i);
            char replacement = alphabet.charAt((alphabet.indexOf(original) + 1) % alphabet.length());
            String tampered = valid.substring(0, i) + replacement + valid.substring(i + 1);
            assertThrows(
                    IllegalArgumentException.class,
                    () -> CursorCodec.decodeSequence(tampered),
                    "Tampering at index " + i + " should be rejected");
        }
    }

    @Test
    void decodeRejectsSingleCharacterTamperingAnywhereInCompositeCursor() {
        String valid = CursorCodec.encodeComposite(
                Instant.parse("2026-12-24T17:04:00.987654321Z"),
                UUID.fromString("550e8400-e29b-41d4-a716-446655440000"));
        String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";

        for (int i = 0; i < valid.length(); i++) {
            char original = valid.charAt(i);
            char replacement = alphabet.charAt((alphabet.indexOf(original) + 1) % alphabet.length());
            String tampered = valid.substring(0, i) + replacement + valid.substring(i + 1);
            assertThrows(
                    IllegalArgumentException.class,
                    () -> CursorCodec.decodeComposite(tampered),
                    "Tampering at index " + i + " should be rejected");
        }
    }

    @Test
    void decodeRejectsCrossTypeCursorConfusion() {
        String seqCursor = CursorCodec.encodeSequence(42L);
        String compCursor = CursorCodec.encodeComposite(Instant.EPOCH, UUID.randomUUID());

        assertThrows(IllegalArgumentException.class, () -> CursorCodec.decodeComposite(seqCursor));
        assertThrows(IllegalArgumentException.class, () -> CursorCodec.decodeSequence(compCursor));
    }

    @Test
    void decodeRejectsNullEmptyOverlongPaddedAndInvalidInputs() {
        String overlong = "a".repeat(CursorCodec.MAX_CURSOR_LENGTH + 1);
        String padded = CursorCodec.encodeSequence(1L) + "=";
        String withWhitespace = " " + CursorCodec.encodeSequence(1L);
        String withStandardBase64Chars = "ab+cd/ef";
        String plainForged = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("s:42".getBytes(StandardCharsets.UTF_8));

        for (String bad : new String[] {null, "", "   ", overlong, padded, withWhitespace, withStandardBase64Chars, plainForged}) {
            assertThrows(IllegalArgumentException.class, () -> CursorCodec.decodeSequence(bad));
            assertThrows(IllegalArgumentException.class, () -> CursorCodec.decodeComposite(bad));
        }
    }

    @Test
    void decodeRejectsNonCanonicalPayloadsEvenWithValidChecksum() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> CursorCodec.decodeSequence(tagged("s:042")));
        assertThrows(IllegalArgumentException.class, () -> CursorCodec.decodeSequence(tagged("s:+42")));
        assertThrows(IllegalArgumentException.class, () -> CursorCodec.decodeSequence(tagged("s:-0")));
        assertThrows(IllegalArgumentException.class, () -> CursorCodec.decodeSequence(tagged("s:42:")));
        assertThrows(IllegalArgumentException.class, () -> CursorCodec.decodeSequence(tagged("x:42")));

        String upperUuid = "550E8400-E29B-41D4-A716-446655440000";
        String shortUuid = "1-2-3-4-5";
        assertThrows(IllegalArgumentException.class, () -> CursorCodec.decodeComposite(tagged("c:0:1000000000:" + upperUuid.toLowerCase())));
        assertThrows(IllegalArgumentException.class, () -> CursorCodec.decodeComposite(tagged("c:0:-1:" + upperUuid.toLowerCase())));
        assertThrows(IllegalArgumentException.class, () -> CursorCodec.decodeComposite(tagged("c:0:0:" + upperUuid)));
        assertThrows(IllegalArgumentException.class, () -> CursorCodec.decodeComposite(tagged("c:0:0:" + shortUuid)));
        assertThrows(IllegalArgumentException.class, () -> CursorCodec.decodeComposite(tagged("c:0:0:" + upperUuid.toLowerCase() + ":extra")));
    }

    @Test
    void queueCursorRoundTripsAndRejectsTamperingAndCrossType() {
        Instant ts = Instant.parse("2026-12-24T17:15:00.123456789Z");
        String encoded = CursorCodec.encodeQueueCursor(20, ts, 987654L);

        assertTrue(UNPADDED_BASE64_URL.matcher(encoded).matches());
        assertFalse(encoded.contains("="));
        CursorCodec.QueueCursor decoded = CursorCodec.decodeQueueCursor(encoded);
        assertEquals(20, decoded.priority());
        assertEquals(ts, decoded.nextRetryAt());
        assertEquals(987654L, decoded.messageSeq());

        String seqCursor = CursorCodec.encodeSequence(42L);
        assertThrows(IllegalArgumentException.class, () -> CursorCodec.decodeQueueCursor(seqCursor));
        String tampered = encoded.substring(0, encoded.length() - 1)
                + (encoded.endsWith("A") ? "B" : "A");
        assertThrows(IllegalArgumentException.class, () -> CursorCodec.decodeQueueCursor(tampered));
    }

    private static String tagged(String payload) throws Exception {
        byte[] payloadBytes = payload.getBytes(StandardCharsets.UTF_8);
        byte[] hash = Arrays.copyOf(MessageDigest.getInstance("SHA-256").digest(payloadBytes), 8);
        byte[] combined = new byte[payloadBytes.length + hash.length];
        System.arraycopy(payloadBytes, 0, combined, 0, payloadBytes.length);
        System.arraycopy(hash, 0, combined, payloadBytes.length, hash.length);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(combined);
    }
}
