package com.jy.notewatermark;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The picker's notebook hierarchy. Notes carry a slash-separated notebook path from the
 * notes app ('工作/项目'), which maps one-to-one onto the nested notebooks shown in the
 * app. The tree is built once per list refresh; expanding or collapsing a folder only
 * walks that folder's subtree, never the whole library.
 *
 * Plain Java, no Android imports, so the hierarchy, search scope and selection counters
 * can be exercised on a desktop JVM.
 */
final class PickerTree {
    static final int TYPE_FOLDER = 0;
    static final int TYPE_NOTE = 1;

    static final String UNFILED = "未分类";
    static final String RECYCLED = "回收站";
    private static final String OTHER = "其他";

    static final class Folder {
        final String path;
        final String name;
        final Folder parent;
        final int depth;
        final List<Folder> children = new ArrayList<Folder>();
        /** Direct notes, newest first, as delivered by the notes app. */
        final List<PickerIndex.Row> notes = new ArrayList<PickerIndex.Row>();
        /** Direct notes passing the current search query. */
        final List<PickerIndex.Row> matches = new ArrayList<PickerIndex.Row>();
        int total;
        int selectable;
        int encrypted;
        int chosen;
        int matched;

        Folder(String path, String name, Folder parent, int depth) {
            this.path = path;
            this.name = name;
            this.parent = parent;
            this.depth = depth;
        }

        boolean allChosen() {
            return selectable > 0 && chosen >= selectable;
        }

        boolean partial() {
            return chosen > 0 && chosen < selectable;
        }
    }

    /** One row handed to the adapter: either a folder header or a note. */
    static final class Entry {
        final int type;
        final Folder folder;
        final PickerIndex.Row note;

        private Entry(int type, Folder folder, PickerIndex.Row note) {
            this.type = type;
            this.folder = folder;
            this.note = note;
        }

        static Entry folder(Folder folder) { return new Entry(TYPE_FOLDER, folder, null); }
        static Entry note(PickerIndex.Row note) { return new Entry(TYPE_NOTE, null, note); }
    }

    final List<Folder> roots = new ArrayList<Folder>();
    /** Every folder in display order (preorder), for expand-all and tests. */
    final List<Folder> folders = new ArrayList<Folder>();
    final Map<String, Folder> byPath = new HashMap<String, Folder>();
    int total;
    int selectable;
    int encrypted;
    int maxDepth;
    private boolean queryActive;

    PickerTree(List<PickerIndex.Row> rows) {
        Map<String, Folder> normal = new LinkedHashMap<String, Folder>();
        Map<String, Folder> unfiled = new LinkedHashMap<String, Folder>();
        Map<String, Folder> other = new LinkedHashMap<String, Folder>();
        Map<String, Folder> recycled = new LinkedHashMap<String, Folder>();
        List<PickerIndex.Row> safeRows = rows == null
                ? Collections.<PickerIndex.Row>emptyList() : rows;

        for (PickerIndex.Row row : safeRows) {
            String folderPath = row.folder == null ? "" : row.folder.trim();
            if (folderPath.isEmpty()) folderPath = UNFILED;
            String[] parts = folderPath.split("/");
            Folder parent = null;
            StringBuilder joined = new StringBuilder();
            for (String raw : parts) {
                String part = raw.trim();
                if (part.isEmpty()) continue;
                if (joined.length() > 0) joined.append('/');
                joined.append(part);
                String path = joined.toString();
                Folder folder = byPath.get(path);
                if (folder == null) {
                    folder = new Folder(path, part, parent, parent == null ? 0 : parent.depth + 1);
                    byPath.put(path, folder);
                    if (parent != null) parent.children.add(folder);
                    else if (RECYCLED.equals(part)) recycled.put(path, folder);
                    else if (UNFILED.equals(part)) unfiled.put(path, folder);
                    else if (OTHER.equals(part)) other.put(path, folder);
                    else normal.put(path, folder);
                }
                parent = folder;
            }
            if (parent != null) {
                parent.notes.add(row);
                row.folderNode = parent;
            }
        }

        roots.addAll(normal.values());
        roots.addAll(unfiled.values());
        roots.addAll(other.values());
        roots.addAll(recycled.values());

        for (Folder root : roots) aggregate(root);
    }

    private void aggregate(Folder folder) {
        int direct = folder.notes.size();
        int selectableHere = 0;
        for (PickerIndex.Row row : folder.notes) {
            if (row.selectable()) selectableHere++;
        }
        folder.total = direct;
        folder.selectable = selectableHere;
        folder.encrypted = direct - selectableHere;
        folder.chosen = 0;
        folder.matched = 0;
        folders.add(folder);
        maxDepth = Math.max(maxDepth, folder.depth);
        for (Folder child : folder.children) {
            aggregate(child);
            folder.total += child.total;
            folder.selectable += child.selectable;
            folder.encrypted += child.encrypted;
        }
        if (folder.parent == null) {
            total += folder.total;
            selectable += folder.selectable;
            encrypted += folder.encrypted;
        }
    }

    /** Marks the notes passing a query so folder headers can show match counts. */
    void beginFilter(List<PickerIndex.Row> matched) {
        queryActive = true;
        for (Folder folder : folders) {
            folder.matches.clear();
            folder.matched = 0;
        }
        if (matched == null) return;
        for (PickerIndex.Row row : matched) {
            Folder folder = row.folderNode;
            if (folder == null) continue;
            folder.matches.add(row);
            for (Folder current = folder; current != null; current = current.parent) {
                current.matched++;
            }
        }
    }

    void clearFilter() {
        queryActive = false;
        for (Folder folder : folders) {
            folder.matches.clear();
            folder.matched = 0;
        }
    }

    boolean filterActive() { return queryActive; }

    static boolean isExpanded(Folder folder, Set<String> expanded, boolean queryActive,
            Set<String> searchCollapsed) {
        if (folder == null) return false;
        return queryActive ? !searchCollapsed.contains(folder.path) : expanded.contains(folder.path);
    }

    /** Flattens the tree into rows: every folder header plus the notes/subfolders it reveals. */
    List<Entry> flatten(Set<String> expanded, boolean queryActive, Set<String> searchCollapsed) {
        ArrayList<Entry> out = new ArrayList<Entry>();
        appendSiblings(null, out, expanded, queryActive, searchCollapsed);
        return out;
    }

    /**
     * The rows currently revealed inside {@code folder}, excluding its own header.
     * Expanding a folder calls this for that folder only; the rest of the list is untouched.
     */
    List<Entry> entriesAfterHeader(Folder folder, Set<String> expanded, boolean queryActive,
            Set<String> searchCollapsed) {
        ArrayList<Entry> out = new ArrayList<Entry>();
        if (folder == null) return out;
        appendContents(folder, out, expanded, queryActive, searchCollapsed);
        return out;
    }

    private void appendSiblings(Folder parent, List<Entry> out, Set<String> expanded,
            boolean queryActive, Set<String> searchCollapsed) {
        List<Folder> siblings = parent == null ? roots : parent.children;
        for (Folder folder : siblings) {
            if (queryActive && folder.matched == 0) continue;
            out.add(Entry.folder(folder));
            if (isExpanded(folder, expanded, queryActive, searchCollapsed)) {
                appendContents(folder, out, expanded, queryActive, searchCollapsed);
            }
        }
    }

    private void appendContents(Folder folder, List<Entry> out, Set<String> expanded,
            boolean queryActive, Set<String> searchCollapsed) {
        List<PickerIndex.Row> direct = queryActive ? folder.matches : folder.notes;
        for (PickerIndex.Row row : direct) out.add(Entry.note(row));
        appendSiblings(folder, out, expanded, queryActive, searchCollapsed);
    }

    /** All folder paths, used by "expand all" and by tests. */
    Set<String> allPaths() {
        Set<String> paths = new HashSet<String>();
        for (Folder folder : folders) paths.add(folder.path);
        return paths;
    }
}
