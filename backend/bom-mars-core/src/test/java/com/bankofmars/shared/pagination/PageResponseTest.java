package com.bankofmars.shared.pagination;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class PageResponseTest {

    @Test
    void factoryMethodsAndDefensiveCopyWork() {
        PageResponse<String> empty = PageResponse.empty();
        assertTrue(empty.items().isEmpty());
        assertNull(empty.nextCursor());
        assertFalse(empty.hasMore());

        List<String> mutable = new ArrayList<>(List.of("a", "b"));
        String cursor = CursorCodec.encodeSequence(2L);
        PageResponse<String> page = PageResponse.ofPage(mutable, cursor);
        mutable.add("c");

        assertEquals(List.of("a", "b"), page.items());
        assertEquals(cursor, page.nextCursor());
        assertTrue(page.hasMore());
        assertThrows(UnsupportedOperationException.class, () -> page.items().add("d"));

        PageResponse<String> last = PageResponse.ofLastPage(List.of("x"));
        assertEquals(List.of("x"), last.items());
        assertNull(last.nextCursor());
        assertFalse(last.hasMore());
    }

    @Test
    void enforcesCursorConsistencyAndLength() {
        assertThrows(NullPointerException.class, () -> new PageResponse<>(null, null, false));
        assertThrows(IllegalArgumentException.class, () -> new PageResponse<>(List.of("a"), null, true));
        assertThrows(IllegalArgumentException.class, () -> new PageResponse<>(List.of("a"), "  ", true));
        assertThrows(IllegalArgumentException.class, () -> new PageResponse<>(List.of("a"), "abc", false));
        assertThrows(
                IllegalArgumentException.class,
                () -> new PageResponse<>(List.of("a"), "x".repeat(CursorCodec.MAX_CURSOR_LENGTH + 1), true));
    }
}
