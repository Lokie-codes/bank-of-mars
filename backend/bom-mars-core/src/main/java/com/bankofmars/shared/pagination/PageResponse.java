package com.bankofmars.shared.pagination;

import java.util.List;
import java.util.Objects;

/**
 * Standard opaque cursor pagination response envelope matching OpenAPI {@code *Page} schemas.
 *
 * @param items immutable list of page items
 * @param nextCursor opaque cursor for the next page, or {@code null} when {@code hasMore} is {@code false}
 * @param hasMore whether additional items exist beyond this page
 */
public record PageResponse<T>(List<T> items, String nextCursor, boolean hasMore) {

    public PageResponse {
        Objects.requireNonNull(items, "items must not be null");
        items = List.copyOf(items);
        if (hasMore && (nextCursor == null || nextCursor.isBlank())) {
            throw new IllegalArgumentException("nextCursor must be non-blank when hasMore is true");
        }
        if (!hasMore && nextCursor != null) {
            throw new IllegalArgumentException("nextCursor must be null when hasMore is false");
        }
        if (nextCursor != null && nextCursor.length() > CursorCodec.MAX_CURSOR_LENGTH) {
            throw new IllegalArgumentException(
                    "nextCursor exceeds max length of " + CursorCodec.MAX_CURSOR_LENGTH);
        }
    }

    public static <T> PageResponse<T> empty() {
        return new PageResponse<>(List.of(), null, false);
    }

    public static <T> PageResponse<T> ofLastPage(List<T> items) {
        return new PageResponse<>(items, null, false);
    }

    public static <T> PageResponse<T> ofPage(List<T> items, String nextCursor) {
        return new PageResponse<>(items, nextCursor, nextCursor != null);
    }
}
