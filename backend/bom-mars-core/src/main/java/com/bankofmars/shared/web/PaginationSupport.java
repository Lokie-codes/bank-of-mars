package com.bankofmars.shared.web;

import com.bankofmars.shared.error.DomainException;
import com.bankofmars.shared.error.ErrorCode;
import com.bankofmars.shared.pagination.CursorCodec;
import com.bankofmars.shared.pagination.CursorCodec.CompositeCursor;
import com.bankofmars.shared.pagination.CursorCodec.QueueCursor;
import com.bankofmars.shared.pagination.PageResponse;
import java.util.List;
import java.util.function.Function;

/**
 * Shared cursor-decoding and keyset page-slicing utilities across REST controllers.
 * Maps malformed/tampered Base64URL cursors consistently to {@link ErrorCode#VALIDATION_FAILED}.
 */
public final class PaginationSupport {

    private PaginationSupport() {
    }

    public static int clampLimit(int limit, int max) {
        return Math.max(1, Math.min(max, limit));
    }

    public static CompositeCursor decodeCompositeOrBadRequest(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return null;
        }
        try {
            return CursorCodec.decodeComposite(cursor);
        } catch (IllegalArgumentException ex) {
            throw new DomainException(ErrorCode.VALIDATION_FAILED, "Invalid pagination cursor");
        }
    }

    public static Long decodeSequenceOrBadRequest(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return null;
        }
        try {
            return CursorCodec.decodeSequence(cursor);
        } catch (IllegalArgumentException ex) {
            throw new DomainException(ErrorCode.VALIDATION_FAILED, "Invalid pagination cursor");
        }
    }

    public static QueueCursor decodeQueueOrBadRequest(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return null;
        }
        try {
            return CursorCodec.decodeQueueCursor(cursor);
        } catch (IllegalArgumentException ex) {
            throw new DomainException(ErrorCode.VALIDATION_FAILED, "Invalid pagination cursor");
        }
    }

    /**
     * Slices a {@code limit + 1} query result into a {@link PageResponse}, encoding {@code nextCursor}
     * from the last retained row when more items exist.
     */
    public static <T> PageResponse<T> slicePage(List<T> fetched, int limit, Function<T, String> cursorEncoder) {
        boolean hasMore = fetched.size() > limit;
        List<T> page = hasMore ? fetched.subList(0, limit) : fetched;
        String nextCursor = hasMore ? cursorEncoder.apply(page.get(page.size() - 1)) : null;
        return new PageResponse<>(page, nextCursor, hasMore);
    }
}
