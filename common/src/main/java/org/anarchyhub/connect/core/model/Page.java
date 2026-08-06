package org.anarchyhub.connect.core.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One page of a keyset-paginated list.
 *
 * <p>{@code nextCursor} being null is the only end-of-list signal. An empty
 * {@code items} array is explicitly not one: the API documents that a page can be full and
 * still be the last, and equally that a page can come back empty with more behind it.
 */
public record Page<T>(List<T> items, String nextCursor) {

    public Page {
        items = items == null ? List.of() : List.copyOf(items);
    }

    public static <T> Page<T> empty() {
        return new Page<>(List.of(), null);
    }

    public boolean hasMore() {
        return nextCursor != null && !nextCursor.isEmpty();
    }

    public boolean isEmpty() {
        return items.isEmpty();
    }

    public int size() {
        return items.size();
    }

    /**
     * Appends a later page onto this one, keeping the newer cursor.
     *
     * <p>Rows already present are dropped. Keyset pagination makes overlap unlikely rather
     * than impossible, and a roster that lists somebody twice because they were promoted
     * mid-scroll looks like a bug to whoever is reading it.
     */
    public Page<T> append(Page<T> next) {
        if (next == null) {
            return this;
        }
        List<T> combined = new ArrayList<>(items);
        for (T candidate : next.items()) {
            if (!combined.contains(candidate)) {
                combined.add(candidate);
            }
        }
        return new Page<>(Collections.unmodifiableList(combined), next.nextCursor());
    }
}
