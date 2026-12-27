package com.jy.notewatermark;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

/**
 * The picker's in-memory list and search index. Plain Java, no Android imports.
 *
 * Each row keeps its lower-cased search key once, so a keystroke never re-folds the
 * whole list. Typing a longer query filters only the rows that matched the previous
 * prefix, and for lists above a few hundred rows a bigram posting list narrows a new
 * query to its smallest candidate bucket before the substring check. On a large
 * notebook this turns per-keystroke scans into a handful of comparisons.
 */
final class PickerIndex {
    static final class Row {
        final String id, title, folder, meta;
        final long updated;
        final boolean encrypted, recycled;
        final String key;

        Row(String id, String title, String folder, String meta, long updated,
            boolean encrypted, boolean recycled) {
            this.id = id;
            this.title = title;
            this.folder = folder;
            this.meta = meta;
            this.updated = updated;
            this.encrypted = encrypted;
            this.recycled = recycled;
            this.key = (title + "\n" + folder).toLowerCase(Locale.ROOT);
        }

        boolean selectable() { return !encrypted; }
    }

    private static final class Postings {
        int[] data = new int[4];
        int size;

        void add(int value) {
            if (size == data.length) {
                int[] grown = new int[size * 2];
                System.arraycopy(data, 0, grown, 0, size);
                data = grown;
            }
            data[size++] = value;
        }
    }

    private final List<Row> all;
    private HashMap<Integer, Postings> bigrams;
    private String lastQuery = "";
    private List<Row> lastResult;

    PickerIndex(List<Row> rows) {
        all = Collections.unmodifiableList(new ArrayList<>(rows));
        lastResult = all;
    }

    List<Row> all() { return all; }

    /**
     * Rows whose title or folder contains {@code rawQuery}. A query that extends the
     * previous one reuses the previous result; a fresh query over a large list starts
     * from the smallest bigram posting list rather than from every row.
     */
    List<Row> filter(String rawQuery) {
        String query = rawQuery == null ? "" : rawQuery.trim().toLowerCase(Locale.ROOT);
        if (query.equals(lastQuery)) return lastResult;
        List<Row> result;
        if (query.isEmpty()) {
            result = all;
        } else if (lastQuery.length() > 0 && query.startsWith(lastQuery) && lastResult != all) {
            result = new ArrayList<>();
            for (Row row : lastResult) {
                if (row.key.contains(query)) result.add(row);
            }
            lastQuery = query;
            lastResult = result;
            return result;
        } else {
            Postings smallest = null;
            if (query.length() >= 2 && all.size() >= 256) {
                HashMap<Integer, Postings> index = index();
                for (int i = 0; i + 1 < query.length(); i++) {
                    Postings found = index.get(code(query.charAt(i), query.charAt(i + 1)));
                    if (found == null) {
                        lastQuery = query;
                        lastResult = Collections.emptyList();
                        return lastResult;
                    }
                    if (smallest == null || found.size < smallest.size) smallest = found;
                }
            }
            result = new ArrayList<>();
            if (smallest != null) {
                for (int i = 0; i < smallest.size; i++) {
                    Row row = all.get(smallest.data[i]);
                    if (row.key.contains(query)) result.add(row);
                }
            } else {
                for (Row row : all) {
                    if (row.key.contains(query)) result.add(row);
                }
            }
        }
        lastQuery = query;
        lastResult = result;
        return result;
    }

    private HashMap<Integer, Postings> index() {
        if (bigrams != null) return bigrams;
        HashMap<Integer, Postings> built = new HashMap<>();
        HashSet<Integer> seen = new HashSet<>();
        for (int row = 0; row < all.size(); row++) {
            String key = all.get(row).key;
            seen.clear();
            for (int i = 0; i + 1 < key.length(); i++) {
                int pair = code(key.charAt(i), key.charAt(i + 1));
                if (!seen.add(pair)) continue;
                Postings postings = built.get(pair);
                if (postings == null) {
                    postings = new Postings();
                    built.put(pair, postings);
                }
                postings.add(row);
            }
        }
        bigrams = built;
        return built;
    }

    private static int code(char a, char b) { return (a << 16) | b; }
}
