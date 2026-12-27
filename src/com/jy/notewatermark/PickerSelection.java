package com.jy.notewatermark;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Selection state of the picker with O(1) counters. Plain Java, no Android imports.
 *
 * The previous code recounted the whole library twice every time a row was tapped.
 * Here a toggle only touches the tapped row and four integers; only a change of the
 * visible filter or of the data set walks the rows. That keeps a tap instant even in
 * a notebook with tens of thousands of notes.
 */
final class PickerSelection {
    private List<PickerIndex.Row> all = Collections.emptyList();
    private List<PickerIndex.Row> shown = Collections.emptyList();
    private final LinkedHashSet<String> selected = new LinkedHashSet<String>();
    private int selectableTotal, chosen, visibleSelectable, visibleChosen;

    PickerSelection(List<PickerIndex.Row> rows) {
        setAll(rows);
    }

    /** New data arrived; the visible set starts as the whole library. */
    void setAll(List<PickerIndex.Row> rows) {
        all = rows == null ? Collections.<PickerIndex.Row>emptyList() : rows;
        shown = all;
        for (PickerIndex.Row row : all) row.visible = true;
        recount();
        visibleSelectable = selectableTotal;
        visibleChosen = chosen;
    }

    /** The filter result changed. Marks visibility on the rows so toggles stay O(1). */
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
        Set<String> known = new java.util.HashSet<String>();
        for (PickerIndex.Row row : all) if (row.selectable()) known.add(row.id);
        selected.retainAll(known);
        recount();
    }

    /** A quiet refresh replaced the list underneath an unfinished choice. */
    void retainKnown() {
        Set<String> known = new java.util.HashSet<String>();
        for (PickerIndex.Row row : all) if (row.selectable()) known.add(row.id);
        selected.retainAll(known);
        recount();
    }

    boolean isSelected(String id) {
        return selected.contains(id);
    }

    /** Flips one selectable row and updates every counter in constant time. */
    boolean toggle(PickerIndex.Row row) {
        if (row == null || !row.selectable()) return false;
        boolean now;
        if (selected.contains(row.id)) {
            selected.remove(row.id);
            now = false;
            chosen--;
            if (row.visible) visibleChosen--;
        } else {
            selected.add(row.id);
            now = true;
            chosen++;
            if (row.visible) visibleChosen++;
        }
        return now;
    }

    /** Selects or clears every selectable row currently shown. */
    void toggleVisible() {
        boolean allChosen = visibleSelectable > 0 && visibleChosen == visibleSelectable;
        for (PickerIndex.Row row : shown) {
            if (!row.selectable()) continue;
            if (allChosen) selected.remove(row.id);
            else selected.add(row.id);
        }
        if (allChosen) {
            chosen -= visibleChosen;
            visibleChosen = 0;
        } else {
            chosen += visibleSelectable - visibleChosen;
            visibleChosen = visibleSelectable;
        }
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

    private void recount() {
        selectableTotal = 0;
        chosen = 0;
        for (PickerIndex.Row row : all) {
            if (!row.selectable()) continue;
            selectableTotal++;
            if (selected.contains(row.id)) chosen++;
        }
        visibleSelectable = 0;
        visibleChosen = 0;
        for (PickerIndex.Row row : shown) {
            if (!row.selectable()) continue;
            visibleSelectable++;
            if (selected.contains(row.id)) visibleChosen++;
        }
    }
}
