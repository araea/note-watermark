package com.jy.notewatermark;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Selection state of the picker with O(1) global counters and O(depth) folder counters.
 *
 * A note toggle only touches that row and its ancestor folders; only a change of the
 * visible scope or of the data set walks the rows. Folder checkboxes select or clear a
 * whole subtree in one operation, and the folder header always reflects the real state
 * of every selectable note underneath it.
 *
 * Plain Java, no Android imports.
 */
final class PickerSelection {
    private List<PickerIndex.Row> all = Collections.emptyList();
    private List<PickerIndex.Row> shown = Collections.emptyList();
    private final LinkedHashSet<String> selected = new LinkedHashSet<String>();
    private int selectableTotal, chosen, visibleSelectable, visibleChosen;

    PickerSelection(List<PickerIndex.Row> rows) {
        setAll(rows);
    }

    /** New data arrived; the whole library becomes the visible scope. */
    void setAll(List<PickerIndex.Row> rows) {
        all = rows == null ? Collections.<PickerIndex.Row>emptyList() : rows;
        shown = all;
        for (PickerIndex.Row row : all) row.visible = true;
        recount();
    }

    /** The scope changed (all notes, or the notes matching a search). */
    void setShown(List<PickerIndex.Row> rows) {
        for (PickerIndex.Row row : shown) row.visible = false;
        shown = rows == null ? Collections.<PickerIndex.Row>emptyList() : rows;
        for (PickerIndex.Row row : shown) row.visible = true;
        visibleSelectable = 0;
        visibleChosen = 0;
        for (PickerIndex.Row row : shown) {
            if (!row.selectable()) continue;
            visibleSelectable++;
            if (selected.contains(row.id)) visibleChosen++;
        }
    }

    /** Select every selectable row (the "all notes" state). */
    void selectAll() {
        selected.clear();
        for (PickerIndex.Row row : all) {
            if (row.selectable()) selected.add(row.id);
        }
        recount();
    }

    /**
     * Loads the saved range. A blank value means every selectable note; a saved range
     * keeps only ids that still exist and are still selectable.
     */
    void loadSaved(String saved) {
        selected.clear();
        if (saved == null || saved.trim().isEmpty()) {
            selectAll();
            return;
        }
        for (String line : saved.split("\n")) {
            String id = line.trim();
            if (!id.isEmpty()) selected.add(id);
        }
        retainKnownIds();
        recount();
    }

    /** A quiet refresh replaced the list underneath an unfinished choice. */
    void retainKnown() {
        retainKnownIds();
        recount();
    }

    private void retainKnownIds() {
        Set<String> known = new java.util.HashSet<String>();
        for (PickerIndex.Row row : all) if (row.selectable()) known.add(row.id);
        selected.retainAll(known);
    }

    boolean isSelected(String id) {
        return selected.contains(id);
    }

    /** Flips one selectable row and updates every counter in constant time (plus its folder depth). */
    boolean toggle(PickerIndex.Row row) {
        if (row == null || !row.selectable()) return false;
        boolean now;
        if (selected.remove(row.id)) {
            now = false;
            chosen--;
            if (row.visible) visibleChosen--;
            adjustFolders(row.folderNode, -1);
        } else {
            selected.add(row.id);
            now = true;
            chosen++;
            if (row.visible) visibleChosen++;
            adjustFolders(row.folderNode, 1);
        }
        return now;
    }

    /**
     * Checks or clears every selectable note under a folder. Returns true when the
     * folder ended fully selected. A partial folder becomes fully selected.
     */
    boolean toggleFolder(PickerTree.Folder folder) {
        if (folder == null || folder.selectable <= 0) return false;
        boolean choose = !folder.allChosen();
        int delta = choose ? folder.selectable - folder.chosen : -folder.chosen;
        applySubtree(folder, choose);
        chosen += delta;
        setSubtreeChosen(folder, choose);
        for (PickerTree.Folder parent = folder.parent; parent != null; parent = parent.parent) {
            parent.chosen += delta;
        }
        return choose;
    }

    private void applySubtree(PickerTree.Folder folder, boolean choose) {
        for (PickerIndex.Row row : folder.notes) {
            if (!row.selectable()) continue;
            boolean had = selected.contains(row.id);
            if (had == choose) continue;
            if (choose) selected.add(row.id);
            else selected.remove(row.id);
            if (row.visible) visibleChosen += choose ? 1 : -1;
        }
        for (PickerTree.Folder child : folder.children) applySubtree(child, choose);
    }

    private void setSubtreeChosen(PickerTree.Folder folder, boolean choose) {
        folder.chosen = choose ? folder.selectable : 0;
        for (PickerTree.Folder child : folder.children) setSubtreeChosen(child, choose);
    }

    /** Selects or clears every selectable row in the current scope (all notes, or search results). */
    void toggleVisible() {
        boolean choose = !allVisibleChosen();
        for (PickerIndex.Row row : shown) {
            if (!row.selectable()) continue;
            boolean had = selected.contains(row.id);
            if (had == choose) continue;
            if (choose) selected.add(row.id);
            else selected.remove(row.id);
            int delta = choose ? 1 : -1;
            chosen += delta;
            adjustFolders(row.folderNode, delta);
        }
        visibleChosen = choose ? visibleSelectable : 0;
    }

    /** The value stored in preferences: empty means every note, selected count otherwise. */
    String storeValue() {
        if (chosen <= 0 || chosen >= selectableTotal) return "";
        StringBuilder joined = new StringBuilder();
        for (String id : selected) {
            if (joined.length() > 0) joined.append('\n');
            joined.append(id);
        }
        return joined.toString();
    }

    int chosen() { return chosen; }
    int selectableTotal() { return selectableTotal; }
    int visibleSelectable() { return visibleSelectable; }
    boolean allVisibleChosen() { return visibleSelectable > 0 && visibleChosen == visibleSelectable; }
    Set<String> selectedIds() { return Collections.unmodifiableSet(selected); }

    private void adjustFolders(PickerTree.Folder folder, int delta) {
        for (PickerTree.Folder current = folder; current != null; current = current.parent) {
            current.chosen += delta;
        }
    }

    private void recount() {
        resetFolderCounts();
        selectableTotal = 0;
        chosen = 0;
        visibleSelectable = 0;
        visibleChosen = 0;
        for (PickerIndex.Row row : all) {
            if (!row.selectable()) continue;
            selectableTotal++;
            boolean picked = selected.contains(row.id);
            if (picked) {
                chosen++;
                adjustFolders(row.folderNode, 1);
            }
            if (row.visible) {
                visibleSelectable++;
                if (picked) visibleChosen++;
            }
        }
    }

    private void resetFolderCounts() {
        for (PickerIndex.Row row : all) {
            for (PickerTree.Folder folder = row.folderNode; folder != null; folder = folder.parent) {
                folder.chosen = 0;
            }
        }
    }
}
