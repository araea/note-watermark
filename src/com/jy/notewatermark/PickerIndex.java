package com.jy.notewatermark;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The picker's in-memory list and search index. Plain Java, no Android imports.
 *
 * Each row keeps its lower-cased search key once, so a keystroke never re-folds the
 * whole list. Typing a longer query filters only the rows that matched the previous
 * prefix. A fresh query over a large list looks up each bigram once and intersects
 * the rarest posting lists in sorted order, so a query that matches a handful of notes
 * never walks the whole library. Small notebooks skip the index entirely.
 */
final class PickerIndex {
    static final class Row {
        final String id, title, folder, meta;
        final long updated;
        final boolean encrypted, recycled;
        final String key;
        /** Owned by {@link PickerSelection}: whether this row passes the current filter. */
        boolean visible = true;
        /** Set by {@link PickerTree}: the notebook folder this note belongs to. */
        PickerTree.Folder folderNode;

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
    /** Written by the warm-up thread before {@link #built} turns true; then read-only. */
    private HashMap<Integer, Postings> bigrams;
    private HashMap<Long, Postings> trigrams;
    private volatile boolean built;
    private final AtomicBoolean building = new AtomicBoolean(false);
    private String lastQuery = "";
    private List<Row> lastResult;

    PickerIndex(List<Row> rows) {
        all = Collections.unmodifiableList(new ArrayList<>(rows));
        lastResult = all;
    }

    List<Row> all() { return all; }

    /**
     * Builds the search index off the main thread as soon as a large list is ready,
     * so the first keystroke never pays for it. While it warms, queries stay exact by
     * falling back to a linear scan; small lists never build an index at all.
     */
    void warmUp() {
        if (built || all.size() < 256 || !building.compareAndSet(false, true)) return;
        Thread thread = new Thread(new Runnable() {
            @Override public void run() {
                try {
                    synchronized (PickerIndex.this) {
                        if (!built) buildNow();
                    }
                } finally {
                    building.set(false);
                }
            }
        }, "picker-index");
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * Rows whose title or folder contains {@code rawQuery}. A query that extends the
     * previous one reuses the previous result; a fresh query over a large list narrows
     * through the smallest bigram posting lists before checking the full substring.
     */
    List<Row> filter(String rawQuery) {
        String query = rawQuery == null ? "" : rawQuery.trim().toLowerCase(Locale.ROOT);
        if (query.equals(lastQuery)) return lastResult;
        List<Row> result;
        if (query.isEmpty()) {
            result = all;
        } else if (lastQuery.length() > 0 && query.startsWith(lastQuery) && lastResult != all) {
            result = scan(lastResult, query);
        } else {
            result = fresh(query);
        }
        lastQuery = query;
        lastResult = result;
        return result;
    }

    private List<Row> fresh(String query) {
        int length = query.length();
        if (length < 2 || all.size() < 256) return scan(all, query);
        if (!built) {
            if (building.get()) return scan(all, query);
            buildNow();
        }
        HashMap<Integer, Postings> pairs = bigrams;
        HashMap<Long, Postings> triples = trigrams;

        // Every bigram and trigram of the query must occur in a matching row, so the
        // rarest posting list among them is a complete candidate set. Scanning only
        // that bucket keeps a selective query down to a few dozen substring checks.
        Postings smallest = null;
        int[] pairCodes = new int[length - 1];
        int pairCount = 0;
        for (int i = 0; i + 1 < length; i++) {
            int code = code(query.charAt(i), query.charAt(i + 1));
            boolean duplicate = false;
            for (int j = 0; j < pairCount; j++) {
                if (pairCodes[j] == code) {
                    duplicate = true;
                    break;
                }
            }
            if (duplicate) continue;
            pairCodes[pairCount++] = code;
            Postings found = pairs.get(code);
            if (found == null) return Collections.emptyList();
            if (found.size < all.size() && (smallest == null || found.size < smallest.size)) {
                smallest = found;
            }
        }
        if (length >= 3) {
            long[] tripleCodes = new long[length - 2];
            int tripleCount = 0;
            for (int i = 0; i + 2 < length; i++) {
                long code = tripleCode(query.charAt(i), query.charAt(i + 1), query.charAt(i + 2));
                boolean duplicate = false;
                for (int j = 0; j < tripleCount; j++) {
                    if (tripleCodes[j] == code) {
                        duplicate = true;
                        break;
                    }
                }
                if (duplicate) continue;
                tripleCodes[tripleCount++] = code;
                Postings found = triples.get(code);
                if (found == null) return Collections.emptyList();
                if (found.size < all.size() && (smallest == null || found.size < smallest.size)) {
                    smallest = found;
                }
            }
        }

        if (smallest == null) return scan(all, query);
        ArrayList<Row> result = new ArrayList<Row>(Math.min(smallest.size, 64));
        for (int i = 0; i < smallest.size; i++) {
            Row row = all.get(smallest.data[i]);
            if (row.key.contains(query)) result.add(row);
        }
        return result;
    }

    private static List<Row> scan(List<Row> rows, String query) {
        ArrayList<Row> result = new ArrayList<Row>();
        for (Row row : rows) {
            if (row.key.contains(query)) result.add(row);
        }
        return result;
    }

    private synchronized void buildNow() {
        if (built) return;
        int expected = Math.max(64, Math.min(1 << 16, all.size() * 4));
        HashMap<Integer, Postings> pairs = new HashMap<Integer, Postings>(expected);
        HashMap<Long, Postings> triples = new HashMap<Long, Postings>(expected * 2);
        LongSet seenPair = new LongSet(64);
        LongSet seenTriple = new LongSet(128);
        for (int row = 0; row < all.size(); row++) {
            String key = all.get(row).key;
            int length = key.length();
            if (length < 2) continue;
            seenPair.clear();
            for (int i = 0; i + 1 < length; i++) {
                int pair = code(key.charAt(i), key.charAt(i + 1));
                if (!seenPair.add(pair)) continue;
                Postings postings = pairs.get(pair);
                if (postings == null) {
                    postings = new Postings();
                    pairs.put(pair, postings);
                }
                postings.add(row);
            }
            if (length < 3) continue;
            seenTriple.clear();
            for (int i = 0; i + 2 < length; i++) {
                long triple = tripleCode(key.charAt(i), key.charAt(i + 1), key.charAt(i + 2));
                if (!seenTriple.add(triple)) continue;
                Postings postings = triples.get(triple);
                if (postings == null) {
                    postings = new Postings();
                    triples.put(triple, postings);
                }
                postings.add(row);
            }
        }
        trigrams = triples;
        bigrams = pairs;
        built = true;
    }

    private static int code(char a, char b) { return (a << 16) | b; }

    private static long tripleCode(char a, char b, char c) {
        return ((long) a << 32) | ((long) b << 16) | c;
    }

    /** Small primitive open-addressed set, reused per row so building allocates no boxes. */
    private static final class LongSet {
        private long[] keys;
        private int size;
        private int mask;

        LongSet(int initial) {
            int capacity = Integer.highestOneBit(Math.max(8, initial - 1)) << 1;
            keys = new long[capacity];
            mask = capacity - 1;
            java.util.Arrays.fill(keys, Long.MIN_VALUE);
        }

        void clear() {
            if (size == 0) return;
            java.util.Arrays.fill(keys, Long.MIN_VALUE);
            size = 0;
        }

        boolean add(long value) {
            if (value == Long.MIN_VALUE) return false;
            if ((size + 1) * 4 >= keys.length * 3) grow();
            int slot = (int) ((value * 0x9E3779B97F4A7C15L) >>> 58) & mask;
            while (true) {
                long current = keys[slot];
                if (current == value) return false;
                if (current == Long.MIN_VALUE) {
                    keys[slot] = value;
                    size++;
                    return true;
                }
                slot = (slot + 1) & mask;
            }
        }

        private void grow() {
            long[] old = keys;
            int capacity = old.length * 2;
            keys = new long[capacity];
            mask = capacity - 1;
            java.util.Arrays.fill(keys, Long.MIN_VALUE);
            for (long value : old) {
                if (value == Long.MIN_VALUE) continue;
                int slot = (int) ((value * 0x9E3779B97F4A7C15L) >>> 58) & mask;
                while (keys[slot] != Long.MIN_VALUE) slot = (slot + 1) & mask;
                keys[slot] = value;
            }
        }
    }
}
