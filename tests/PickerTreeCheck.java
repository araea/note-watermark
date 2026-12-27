package com.jy.notewatermark;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Desktop JVM checks for the picker's notebook tree, selection counters and search scope. */
public final class PickerTreeCheck {
    private static int failures;

    public static void main(String[] args) {
        PickerIndex.Row a1 = row("a1", "项目 A 计划", "工作/项目A", false);
        PickerIndex.Row a2 = row("a2", "项目 A 复盘", "工作/项目A", false);
        PickerIndex.Row a3 = row("a3", "子项笔记", "工作/项目A/子项", false);
        PickerIndex.Row a4 = row("a4", "子项机密", "工作/项目A/子项", true);
        PickerIndex.Row b1 = row("b1", "项目 B 草稿", "工作/项目B", false);
        PickerIndex.Row p1 = row("p1", "个人随记", "个人", false);
        PickerIndex.Row u1 = row("u1", "未归档", "未分类", false);
        PickerIndex.Row r1 = row("r1", "旧想法", "回收站", false);
        List<PickerIndex.Row> rows = Arrays.asList(a1, a2, a3, a4, b1, p1, u1, r1);

        PickerTree tree = new PickerTree(rows);
        eq("roots keep library order and park special folders last",
                names(tree.roots), Arrays.asList("工作", "个人", "未分类", "回收站"));
        eq("every folder has a stable path", tree.byPath.size(), 7);
        PickerTree.Folder work = tree.byPath.get("工作");
        PickerTree.Folder projectA = tree.byPath.get("工作/项目A");
        PickerTree.Folder child = tree.byPath.get("工作/项目A/子项");
        PickerTree.Folder projectB = tree.byPath.get("工作/项目B");
        check(work.depth == 0 && projectA.depth == 1 && child.depth == 2, "depth mirrors nesting");
        eq("subtree totals aggregate through the hierarchy", work.total, 5);
        eq("encrypted notes are counted but not selectable", work.selectable, 4);
        eq("encrypted count reaches every ancestor", work.encrypted, 1);
        eq("tree total includes all rows", tree.total, 8);
        eq("tree selectable excludes encrypted rows", tree.selectable, 7);
        eq("folder names stay separate from their paths", child.name, "子项");

        Set<String> open = new HashSet<String>();
        List<PickerTree.Entry> collapsed = tree.flatten(open, false, new HashSet<String>());
        eq("collapsed tree shows only top-level folders", collapsed.size(), 4);
        check(allType(collapsed, PickerTree.TYPE_FOLDER), "collapsed rows are folder headers");

        open.add("工作");
        List<PickerTree.Entry> workOpen = tree.flatten(open, false, new HashSet<String>());
        eq("expanding a folder reveals its child folders", workOpen.size(), 6);
        eq("children stay folded until opened", types(workOpen), Arrays.asList(0, 0, 0, 0, 0, 0));
        List<PickerTree.Entry> inserted = tree.entriesAfterHeader(work, open, false, new HashSet<String>());
        eq("incremental insertion matches a full flatten", inserted.size(), 2);
        eq("child folders are the inserted rows", namesForFolders(inserted), Arrays.asList("项目A", "项目B"));

        open.add("工作/项目A");
        open.add("工作/项目A/子项");
        List<PickerTree.Entry> full = tree.flatten(open, false, new HashSet<String>());
        eq("opening nested folders interleaves notes and folders",
                describe(full), Arrays.asList("F:工作", "F:项目A", "N:a1", "N:a2", "F:子项", "N:a3", "N:a4",
                        "F:项目B", "F:个人", "F:未分类", "F:回收站"));
        List<PickerTree.Entry> aboutA = tree.entriesAfterHeader(projectA, open, false, new HashSet<String>());
        eq("entriesAfterHeader walks only the opened subtree", describe(aboutA),
                Arrays.asList("N:a1", "N:a2", "F:子项", "N:a3", "N:a4"));

        // Selection counters.
        PickerSelection selection = new PickerSelection(rows);
        selection.loadSaved("");
        eq("blank saved range selects every selectable note", selection.chosen(), 7);
        eq("folder counters include encrypted notes in their total", projectA.total, 4);
        eq("folder selected counter ignores encrypted notes", projectA.chosen, 3);
        check(projectA.allChosen(), "a folder with every selectable note chosen reports all chosen");

        selection.toggle(a1);
        eq("toggling one note changes the global count once", selection.chosen(), 6);
        check(projectA.partial(), "toggling one note leaves its folder partial");
        eq("ancestor folder reflects the same partial count", work.chosen, 3);

        check(selection.toggleFolder(projectA), "a partial folder becomes fully selected");
        eq("folder toggle updates the global count", selection.chosen(), 7);
        eq("nested folder is fully selected too", child.chosen, 1);
        eq("root folder stays fully selected", work.chosen, 4);
        String saved = selection.storeValue();
        check(saved.isEmpty(), "choosing every note collapses to the empty all-notes range");

        check(!selection.toggleFolder(work), "a full folder clears in one action");
        eq("clearing a folder clears every selectable descendant", selection.chosen(), 3);
        check(!selection.isSelected(a1.id) && !selection.isSelected(a3.id) && selection.isSelected(p1.id)
                && selection.isSelected(u1.id) && selection.isSelected(r1.id),
                "only notes outside the cleared subtree stay selected");
        eq("cleared folder reports zero", work.chosen, 0);
        eq("partial root ancestor includes sibling folder", tree.byPath.get("个人").chosen, 1);

        PickerSelection restored = new PickerSelection(rows);
        restored.loadSaved("a1\nb1\nmissing-id\n");
        eq("saved range keeps known selectable ids only", restored.chosen(), 2);
        check(restored.isSelected("a1") && restored.isSelected("b1"), "chosen ids survive a reload");
        eq("restored folder counts match the saved range", projectA.chosen, 1);
        check(projectA.partial(), "restored folder is partial");

        // Search scope: only folders on a matching path stay visible, and the scope
        // toggle only affects matching notes (here both notes in projectA).
        PickerIndex index = new PickerIndex(rows);
        List<PickerIndex.Row> matched = index.filter("项目 A");
        eq("search finds titled and folder matches", matched.size(), 2);
        selection.setShown(matched);
        tree.beginFilter(matched);
        List<PickerTree.Entry> filtered = tree.flatten(Collections.<String>emptySet(), true,
                new HashSet<String>());
        eq("search keeps ancestors and matched notes only", describe(filtered),
                Arrays.asList("F:工作", "F:项目A", "N:a1", "N:a2"));
        eq("folder header reports matched subtree count", work.matched, 2);
        selection.toggleVisible();
        check(selection.visibleSelectable() == 2 && selection.allVisibleChosen(),
                "scope toggle selects only the matching notes");
        eq("selecting every search result adds exactly those notes", selection.chosen(), 5);
        selection.toggleVisible();
        eq("clearing a search selection keeps notes outside the search", selection.chosen(), 3);
        check(selection.isSelected(p1.id) && !selection.isSelected(a1.id),
                "notes outside the search are untouched by the scope toggle");
        tree.clearFilter();
        eq("clearing the filter restores the full tree", tree.flatten(open, false,
                new HashSet<String>()).size(), full.size());

        // A folder can be collapsed even inside search results without losing its matches.
        Set<String> searchCollapsed = new HashSet<String>();
        searchCollapsed.add("工作");
        tree.beginFilter(matched);
        eq("collapsing a search branch hides its matches", tree.flatten(Collections.<String>emptySet(),
                true, searchCollapsed).size(), 1);
        tree.clearFilter();

        // Incremental invariants on a larger synthetic library.
        List<PickerIndex.Row> largeRows = buildLargeRows();
        PickerTree large = new PickerTree(largeRows);
        PickerSelection bigSelection = new PickerSelection(largeRows);
        bigSelection.loadSaved("");
        checkInvariant("load all", large, bigSelection);
        for (int i = 0; i < 50; i++) {
            PickerIndex.Row row = largeRows.get(i);
            bigSelection.toggle(row);
            checkInvariant("toggle note " + i, large, bigSelection);
        }
        PickerTree.Folder target = large.folders.get(10);
        bigSelection.toggleFolder(target);
        checkInvariant("folder toggle", large, bigSelection);
        bigSelection.toggleFolder(target);
        checkInvariant("folder untoggle", large, bigSelection);

        if (failures > 0) {
            System.out.println(failures + " failed");
            System.exit(1);
        }
        System.out.println("all passed");
    }

    private static List<PickerIndex.Row> buildLargeRows() {
        List<PickerIndex.Row> rows = new ArrayList<PickerIndex.Row>();
        for (int i = 0; i < 500; i++) {
            String folder = "库" + (i % 20) + "/子" + (i % 7);
            for (int j = 0; j < 4; j++) {
                int n = i * 4 + j;
                rows.add(row("n" + n, "笔记 " + n + " 会议记录", folder, n % 13 == 0));
            }
        }
        return rows;
    }

    private static void checkInvariant(String where, PickerTree tree, PickerSelection selection) {
        for (PickerTree.Folder folder : tree.folders) {
            int expected = 0;
            for (PickerIndex.Row row : folder.notes) {
                if (row.selectable() && selection.isSelected(row.id)) expected++;
            }
            for (PickerTree.Folder child : folder.children) expected += child.chosen;
            if (folder.chosen != expected) {
                check(false, where + ": folder " + folder.path + " chosen " + folder.chosen
                        + " != " + expected);
                return;
            }
        }
        int chosen = 0;
        for (PickerTree.Folder root : tree.roots) chosen += root.chosen;
        if (chosen != selection.chosen()) {
            check(false, where + ": global chosen " + selection.chosen() + " != roots " + chosen);
            return;
        }
        check(true, where + ": folder and global counters agree");
    }

    private static PickerIndex.Row row(String id, String title, String folder, boolean encrypted) {
        return new PickerIndex.Row(id, title, folder, "", 0L, encrypted, false);
    }

    private static List<String> names(List<PickerTree.Folder> folders) {
        List<String> names = new ArrayList<String>();
        for (PickerTree.Folder folder : folders) names.add(folder.name);
        return names;
    }

    private static List<String> namesForFolders(List<PickerTree.Entry> entries) {
        List<String> names = new ArrayList<String>();
        for (PickerTree.Entry entry : entries) {
            if (entry.type == PickerTree.TYPE_FOLDER) names.add(entry.folder.name);
        }
        return names;
    }

    private static boolean allType(List<PickerTree.Entry> entries, int type) {
        for (PickerTree.Entry entry : entries) if (entry.type != type) return false;
        return true;
    }

    private static List<Integer> types(List<PickerTree.Entry> entries) {
        List<Integer> types = new ArrayList<Integer>();
        for (PickerTree.Entry entry : entries) types.add(entry.type);
        return types;
    }

    private static List<String> describe(List<PickerTree.Entry> entries) {
        List<String> out = new ArrayList<String>();
        for (PickerTree.Entry entry : entries) {
            out.add(entry.type == PickerTree.TYPE_FOLDER ? "F:" + entry.folder.name : "N:" + entry.note.id);
        }
        return out;
    }

    private static void eq(String name, Object actual, Object expected) {
        boolean same = actual == null ? expected == null : actual.equals(expected);
        check(same, name + (same ? "" : " (got " + actual + ", expected " + expected + ")"));
    }

    private static void check(boolean ok, String name) {
        System.out.println((ok ? "ok   " : "FAIL ") + name);
        if (!ok) failures++;
    }
}
