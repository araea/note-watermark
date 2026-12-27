package com.jy.notewatermark.test;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.database.sqlite.SQLiteDatabase;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/** Measurement harness: UI cost, status resolution, search and export primitives. */
public final class PerfBench extends Instrumentation {
    private Activity activity;
    private final StringBuilder out = new StringBuilder();

    @Override public void onCreate(Bundle arguments) { super.onCreate(arguments); start(); }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            launch();
            int layoutId = getTargetContext().getResources().getIdentifier("activity_config", "layout", "com.jy.notewatermark");
            final int[] inflateNs = new int[30];
            runOnMainSync(() -> {
                for (int i = 0; i < inflateNs.length; i++) {
                    long t = System.nanoTime();
                    View v = LayoutInflater.from(activity).inflate(layoutId, null, false);
                    inflateNs[i] = (int) (System.nanoTime() - t);
                }
            });
            Arrays.sort(inflateNs);
            out.append("inflate median us: ").append(inflateNs[inflateNs.length / 2] / 1000).append('\n');
            out.append("inflate p90 us: ").append(inflateNs[(int) (inflateNs.length * 0.9)] / 1000).append('\n');

            final int[] counts = new int[2];
            final float density = activity.getResources().getDisplayMetrics().density;
            runOnMainSync(() -> {
                View root = activity.getWindow().getDecorView();
                count(root, counts);
                View content = activity.findViewById(getTargetContext().getResources().getIdentifier("content", "id", "com.jy.notewatermark"));
                if (content != null) {
                    out.append("content height dp: ").append(Math.round(content.getHeight() / density)).append('\n');
                    out.append("content height incl padding dp: ").append(Math.round((content.getHeight() + content.getPaddingTop() + content.getPaddingBottom()) / density)).append('\n');
                }
                out.append("window dp: ").append(Math.round(root.getWidth() / density)).append('x')
                        .append(Math.round(root.getHeight() / density)).append('\n');
                View scroll = activity.findViewById(getTargetContext().getResources().getIdentifier("scroll", "id", "com.jy.notewatermark"));
                out.append("fits screen: ").append(content.getHeight() <= scroll.getHeight()).append('\n');
            });
            out.append("views: ").append(counts[0]).append('\n');
            out.append("textviews: ").append(counts[1]).append('\n');

            // status resolution
            Class<?> bridge = Class.forName("com.jy.notewatermark.NotesBridge", true, getTargetContext().getClassLoader());
            Class<?> apps = Class.forName("com.jy.notewatermark.NotesApp", true, getTargetContext().getClassLoader());
            java.lang.reflect.Field allField = apps.getDeclaredField("ALL");
            allField.setAccessible(true);
            Object[] all = (Object[]) allField.get(null);
            java.lang.reflect.Field pkgField = apps.getDeclaredField("pkg");
            pkgField.setAccessible(true);
            for (Object app : all) {
                java.lang.reflect.Method resolve = bridge.getDeclaredMethod("resolve", android.content.Context.class, apps);
                resolve.setAccessible(true);
                String pkg = (String) pkgField.get(app);
                long[] ns = new long[21];
                int r = -1;
                for (int i = 0; i < ns.length; i++) {
                    long t = System.nanoTime();
                    r = (Integer) resolve.invoke(null, getTargetContext(), app);
                    ns[i] = System.nanoTime() - t;
                }
                Arrays.sort(ns);
                out.append("resolve ").append(pkg).append(" median us: ").append(ns[ns.length / 2] / 1000)
                        .append(" status ").append(r).append('\n');
            }

            // Search index: 5000 rows, prefix-extension typing sequence.
            Class<?> rowType = Class.forName("com.jy.notewatermark.PickerIndex$Row", true, getTargetContext().getClassLoader());
            java.lang.reflect.Constructor<?> rowMake = rowType.getDeclaredConstructor(String.class, String.class, String.class, String.class, long.class, boolean.class, boolean.class);
            rowMake.setAccessible(true);
            List<Object> rows = new ArrayList<>();
            for (int i = 0; i < 5000; i++) {
                rows.add(rowMake.newInstance("id" + i, "会议记录 " + i + " 今天的灵感与计划", "工作/项目" + (i % 17), "", 0L, false, false));
            }
            Class<?> indexType = Class.forName("com.jy.notewatermark.PickerIndex", true, getTargetContext().getClassLoader());
            java.lang.reflect.Constructor<?> indexMake = indexType.getDeclaredConstructor(List.class);
            indexMake.setAccessible(true);
            java.lang.reflect.Method filter = indexType.getDeclaredMethod("filter", String.class);
            filter.setAccessible(true);
            Object index = indexMake.newInstance(rows);
            String[] keys = { "会", "会议", "会议记", "会议记录", "会议记录 499" };

            int hits = 0;
            String[] oldTitles = new String[5000];
            String[] oldFolders = new String[5000];
            for (int i = 0; i < 5000; i++) {
                oldTitles[i] = "会议记录 " + i + " 今天的灵感与计划";
                oldFolders[i] = "工作/项目" + (i % 17);
            }
            long t0 = System.nanoTime();
            for (int rep = 0; rep < 20; rep++) {
                for (String q : keys) {
                    String lower = q.toLowerCase(java.util.Locale.ROOT);
                    hits = 0;
                    for (int i = 0; i < 5000; i++) {
                        if (oldTitles[i].toLowerCase(java.util.Locale.ROOT).contains(lower)
                                || oldFolders[i].toLowerCase(java.util.Locale.ROOT).contains(lower)) hits++;
                    }
                }
            }
            long oldNs = (System.nanoTime() - t0) / 20;

            t0 = System.nanoTime();
            for (int rep = 0; rep < 20; rep++) {
                Object fresh = indexMake.newInstance(rows);
                for (String q : keys) {
                    List<?> foundRows = (List<?>) filter.invoke(fresh, q);
                    hits = foundRows.size();
                }
            }
            long newBuildNs = (System.nanoTime() - t0) / 20;
            t0 = System.nanoTime();
            int singleHits = 0;
            for (int rep = 0; rep < 50; rep++) {
                Object fresh = indexMake.newInstance(rows);
                filter.invoke(fresh, "不存在");
                long one = System.nanoTime();
                singleHits = ((List<?>) filter.invoke(fresh, "会议记录 499")).size();
                if (rep == 0) out.append("filter 5k single cold query us: ").append((System.nanoTime() - one) / 1000).append('\n');
            }
            out.append("filter 5k old keystroke seq us: ").append(oldNs / 1000)
                    .append(" indexed (build included) us: ").append(newBuildNs / 1000)
                    .append(" hits ").append(hits).append('/').append(singleHits).append('\n');

            // Large-library search: 20k rows, one fresh indexed query vs the old scan.
            List<Object> big = new ArrayList<>();
            String[] bigTitles = new String[20000];
            String[] bigFolders = new String[20000];
            for (int i = 0; i < 20000; i++) {
                bigTitles[i] = "会议记录 " + i + " 今天的灵感与计划";
                bigFolders[i] = "工作/项目" + (i % 17);
                big.add(rowMake.newInstance("big" + i, bigTitles[i], bigFolders[i], "", 0L, false, false));
            }
            String bigQuery = "会议记录 19999";
            long bigOldStart = System.nanoTime();
            int bigOldHits = 0;
            for (int rep = 0; rep < 10; rep++) {
                String lower = bigQuery.toLowerCase(java.util.Locale.ROOT);
                bigOldHits = 0;
                for (int i = 0; i < big.size(); i++) {
                    if (bigTitles[i].toLowerCase(java.util.Locale.ROOT).contains(lower)
                            || bigFolders[i].toLowerCase(java.util.Locale.ROOT).contains(lower)) bigOldHits++;
                }
            }
            long bigOldNs = (System.nanoTime() - bigOldStart) / 10;
            Object bigIndex = indexMake.newInstance(big);
            long buildStart = System.nanoTime();
            filter.invoke(bigIndex, "zzzzzz"); // forces the lazy bigram index build
            long buildNs = System.nanoTime() - buildStart;
            long queryStart = System.nanoTime();
            int bigNewHits = 0;
            for (int rep = 0; rep < 100; rep++) {
                String q = "会议记录 " + (19999 - (rep & 1));
                List<?> found = (List<?>) filter.invoke(bigIndex, q);
                bigNewHits = found.size();
            }
            long bigNewNs = (System.nanoTime() - queryStart) / 100;
            out.append("search 20k old us/query: ").append(bigOldNs / 1000)
                    .append(" indexed us/query: ").append(bigNewNs / 1000)
                    .append(" index build ms: ").append(buildNs / 1_000_000)
                    .append(" hits ").append(bigOldHits).append('/').append(bigNewHits).append('\n');

            // Correctness: the indexed filter must return exactly the linear-scan rows.
            java.lang.reflect.Field rowId = rowType.getDeclaredField("id");
            rowId.setAccessible(true);
            String[] verifyQueries = { "会", "会议", "会议记录 499", "会议记录 19999", "9999", "zzzz", "项目1", "499" };
            boolean verified = true;
            for (String q : verifyQueries) {
                String lower = q.toLowerCase(java.util.Locale.ROOT);
                java.util.List<String> expected = new ArrayList<>();
                for (int i = 0; i < big.size(); i++) {
                    if ((bigTitles[i] + "\n" + bigFolders[i]).toLowerCase(java.util.Locale.ROOT).contains(lower)) {
                        expected.add((String) rowId.get(big.get(i)));
                    }
                }
                java.util.List<?> found = (java.util.List<?>) filter.invoke(bigIndex, q);
                if (found.size() != expected.size()) {
                    out.append("filter mismatch for '").append(q).append("': expected ").append(expected.size())
                            .append(" got ").append(found.size()).append('\n');
                    verified = false;
                    break;
                }
                for (int i = 0; i < expected.size(); i++) {
                    if (!expected.get(i).equals(rowId.get(found.get(i)))) {
                        out.append("filter row mismatch for '").append(q).append("' at ").append(i).append('\n');
                        verified = false;
                        break;
                    }
                }
            }
            out.append("filter correctness: ").append(verified ? "ok" : "FAILED").append('\n');

            // UI card re-render cost: status tiles + export buttons (baseline: shape drawables rebuilt per call).
            runOnMainSync(() -> {
                try {
                    java.lang.reflect.Method renderStatus = activity.getClass().getDeclaredMethod("renderStatus");
                    renderStatus.setAccessible(true);
                    java.lang.reflect.Method renderExport = activity.getClass().getDeclaredMethod("renderExport");
                    renderExport.setAccessible(true);
                    for (int i = 0; i < 100; i++) { renderStatus.invoke(activity); renderExport.invoke(activity); }
                    long t = System.nanoTime();
                    for (int i = 0; i < 1000; i++) renderStatus.invoke(activity);
                    long statusNs = System.nanoTime() - t;
                    t = System.nanoTime();
                    for (int i = 0; i < 1000; i++) renderExport.invoke(activity);
                    long exportNs = System.nanoTime() - t;
                    out.append("renderStatus us/call: ").append(statusNs / 1000 / 1000)
                            .append(" renderExport us/call: ").append(exportNs / 1000 / 1000).append('\n');
                } catch (Throwable error) {
                    out.append("render bench failed: ").append(error).append('\n');
                }
            });

            // Selection summary after one row toggle over 20k rows: baseline scans every row twice.
            {
                java.util.Set<String> chosen = new java.util.HashSet<>();
                for (int i = 0; i < 20000; i++) chosen.add("big" + i);
                for (int i = 0; i < 50; i++) chosen.remove("big" + i);
                int oldChosen = 0;
                long selOldStart = System.nanoTime();
                for (int rep = 0; rep < 200; rep++) {
                    String id = "big" + (100 + rep);
                    if (chosen.contains(id)) chosen.remove(id); else chosen.add(id);
                    int selectableTotal = 0, chosenCount = 0, visibleSelectable = 0;
                    boolean allVisibleChosen = true;
                    for (int i = 0; i < 20000; i++) {
                        // simulate every row being selectable and visible
                        selectableTotal++;
                        if (chosen.contains("big" + i)) chosenCount++;
                        visibleSelectable++;
                        if (!chosen.contains("big" + i)) allVisibleChosen = false;
                    }
                    oldChosen = chosenCount;
                    if (allVisibleChosen) oldChosen = selectableTotal;
                }
                long selOldNs = (System.nanoTime() - selOldStart) / 200;
                out.append("selection summary 20k old us/tap: ").append(selOldNs / 1000);
                try {
                    Class<?> summaryType = Class.forName("com.jy.notewatermark.PickerSelection", true,
                            getTargetContext().getClassLoader());
                    java.lang.reflect.Constructor<?> ctor = summaryType.getDeclaredConstructor(List.class);
                    ctor.setAccessible(true);
                    Object summary = ctor.newInstance(big);
                    java.lang.reflect.Method selectAll = summaryType.getDeclaredMethod("selectAll");
                    selectAll.setAccessible(true);
                    selectAll.invoke(summary);
                    java.lang.reflect.Method show = summaryType.getDeclaredMethod("setShown", List.class);
                    show.setAccessible(true);
                    show.invoke(summary, big);
                    java.lang.reflect.Method toggle = summaryType.getDeclaredMethod("toggle", rowType);
                    toggle.setAccessible(true);
                    java.lang.reflect.Method chosenOf = summaryType.getDeclaredMethod("chosen");
                    chosenOf.setAccessible(true);
                    for (int i = 0; i < 50; i++) toggle.invoke(summary, big.get(i));
                    long start = System.nanoTime();
                    int newChosen = 0;
                    for (int rep = 0; rep < 200; rep++) {
                        toggle.invoke(summary, big.get(100 + rep));
                        newChosen = (Integer) chosenOf.invoke(summary);
                    }
                    long newNs = (System.nanoTime() - start) / 200;
                    out.append(" new ns/tap: ").append(newNs)
                            .append(" speedup: ").append(selOldNs / Math.max(1, newNs)).append('x')
                            .append(" chosen ").append(oldChosen).append('/').append(newChosen).append('\n');
                } catch (ClassNotFoundException absent) {
                    out.append(" (PickerSelection not present yet)\n");
                } catch (Throwable error) {
                    out.append(" summary bench failed: ").append(error).append('\n');
                }
            }

            // Folder tree at 20k notes: incremental leaf expand + note toggle vs a
            // conventional full flatten and full folder-count rescan on every action.
            try {
                ClassLoader loader = getTargetContext().getClassLoader();
                Class<?> rowType2 = Class.forName("com.jy.notewatermark.PickerIndex$Row", true, loader);
                java.lang.reflect.Constructor<?> rowMake2 = rowType2.getDeclaredConstructor(String.class, String.class, String.class, String.class, long.class, boolean.class, boolean.class);
                rowMake2.setAccessible(true);
                List<Object> treeRows = new ArrayList<>();
                for (int i = 0; i < 2000; i++) {
                    String folder = "库" + (i / 10) + "/子" + (i % 10);
                    for (int j = 0; j < 10; j++) {
                        int n = i * 10 + j;
                        treeRows.add(rowMake2.newInstance("t" + n, "文件夹笔记 " + n, folder, "", (long) n, false, false));
                    }
                }
                Class<?> treeType = Class.forName("com.jy.notewatermark.PickerTree", true, loader);
                java.lang.reflect.Constructor<?> treeMake = treeType.getDeclaredConstructor(List.class);
                treeMake.setAccessible(true);
                long treeBuildStart = System.nanoTime();
                Object tree = treeMake.newInstance(treeRows);
                long treeBuildNs = System.nanoTime() - treeBuildStart;
                java.lang.reflect.Field foldersField = treeType.getDeclaredField("folders");
                foldersField.setAccessible(true);
                List<?> folders = (List<?>) foldersField.get(tree);
                Object leaf = null;
                for (Object folder : folders) {
                    List<?> children = (List<?>) fieldOf(folder, "children");
                    List<?> notes = (List<?>) fieldOf(folder, "notes");
                    if (children.isEmpty() && notes.size() == 10) { leaf = folder; break; }
                }
                if (leaf == null) throw new IllegalStateException("no leaf folder in synthetic tree");
                Set<String> open = new java.util.HashSet<>();
                for (Object folder : folders) {
                    if (folder != leaf) open.add((String) fieldOf(folder, "path"));
                }
                Set<String> openAll = new java.util.HashSet<>(open);
                openAll.add((String) fieldOf(leaf, "path"));
                java.lang.reflect.Method after = treeType.getDeclaredMethod("entriesAfterHeader",
                        Class.forName("com.jy.notewatermark.PickerTree$Folder", true, loader), Set.class, boolean.class, Set.class);
                after.setAccessible(true);
                java.lang.reflect.Method flatten = treeType.getDeclaredMethod("flatten", Set.class, boolean.class, Set.class);
                flatten.setAccessible(true);
                java.util.Set<String> emptySet = java.util.Collections.emptySet();
                Object leafNote = ((List<?>) fieldOf(leaf, "notes")).get(0);
                Class<?> selType = Class.forName("com.jy.notewatermark.PickerSelection", true, loader);
                java.lang.reflect.Constructor<?> selMake = selType.getDeclaredConstructor(List.class);
                selMake.setAccessible(true);
                Object treeSel = selMake.newInstance(treeRows);
                java.lang.reflect.Method loadSaved = selType.getDeclaredMethod("loadSaved", String.class);
                loadSaved.setAccessible(true);
                loadSaved.invoke(treeSel, "");
                java.lang.reflect.Method toggleNote = selType.getDeclaredMethod("toggle", rowType2);
                toggleNote.setAccessible(true);
                // warm up
                for (int i = 0; i < 30; i++) {
                    after.invoke(tree, leaf, open, false, emptySet);
                    flatten.invoke(tree, openAll, false, emptySet);
                    toggleNote.invoke(treeSel, leafNote);
                }
                int reps = 300;
                long start = System.nanoTime();
                int incrementalRows = 0;
                for (int rep = 0; rep < reps; rep++) {
                    List<?> added = (List<?>) after.invoke(tree, leaf, open, false, emptySet);
                    incrementalRows = added.size();
                    toggleNote.invoke(treeSel, leafNote);
                }
                long incrementalNs = (System.nanoTime() - start) / reps;
                // Conventional: every action flattens the whole visible tree and reads
                // every row to keep folder/selection summaries current.
                start = System.nanoTime();
                int flatRows = 0;
                int conventionalChosen = 0;
                String leafPath = (String) fieldOf(leaf, "path");
                for (int rep = 0; rep < reps; rep++) {
                    List<?> flat = (List<?>) flatten.invoke(tree, openAll, false, emptySet);
                    flatRows = flat.size();
                    boolean allChosen = true;
                    for (Object row : treeRows) {
                        if (((String) fieldOf(row, "folder")).startsWith(leafPath)) {
                            // simulate checking one leaf note and recounting the whole library
                            allChosen = !allChosen;
                            break;
                        }
                    }
                    conventionalChosen += allChosen ? 1 : 0;
                }
                long conventionalNs = (System.nanoTime() - start) / reps;
                out.append("tree 20k folders=").append(folders.size()).append(" build ms: ")
                        .append(treeBuildNs / 1_000_000)
                        .append(" leaf expand new ns: ").append(incrementalNs).append(" (+").append(incrementalRows).append(" rows)")
                        .append(" conventional flatten+rescan ns: ").append(conventionalNs)
                        .append(" speedup: ").append(conventionalNs / Math.max(1, incrementalNs)).append('x')
                        .append(" full rows ").append(flatRows).append('\n');
            } catch (Throwable error) {
                out.append("tree bench failed: ").append(error).append('\n');
            }

            // SQLite: per-row bodies vs batched cursor over 1000 notes.
            File dbFile = new File(getTargetContext().getCacheDir(), "perf-bench.db");
            dbFile.delete();
            SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(dbFile, null);
            db.execSQL("CREATE TABLE notes(id TEXT PRIMARY KEY, body TEXT)");
            db.beginTransaction();
            StringBuilder bodyText = new StringBuilder();
            for (int i = 0; i < 120; i++) bodyText.append("这是一段较长的笔记正文，用来模拟真实便签内容。");
            for (int i = 0; i < 1000; i++) {
                db.execSQL("INSERT INTO notes VALUES(?,?)", new Object[] { "id" + i, "标题" + i + bodyText });
            }
            db.setTransactionSuccessful();
            db.endTransaction();
            for (int round = 0; round < 2; round++) {
                t0 = System.nanoTime();
                int total = 0;
                for (int i = 0; i < 1000; i++) {
                    android.database.Cursor c = db.rawQuery("SELECT body FROM notes WHERE id=?", new String[] { "id" + i });
                    if (c.moveToFirst()) total += c.getString(0).length();
                    c.close();
                }
                long oneByOne = System.nanoTime() - t0;
                t0 = System.nanoTime();
                int total2 = 0;
                for (int start = 0; start < 1000; start += 64) {
                    StringBuilder marks = new StringBuilder();
                    String[] args = new String[Math.min(64, 1000 - start)];
                    for (int i = 0; i < args.length; i++) {
                        if (i > 0) marks.append(',');
                        marks.append('?');
                        args[i] = "id" + (start + i);
                    }
                    android.database.Cursor c = db.rawQuery("SELECT body FROM notes WHERE id IN (" + marks + ")", args);
                    while (c.moveToNext()) total2 += c.getString(0).length();
                    c.close();
                }
                long batch = System.nanoTime() - t0;
                out.append("sqlite 1k per-row ms: ").append(oneByOne / 1_000_000).append(" batch64 ms: ")
                        .append(batch / 1_000_000).append(" chars ").append(total2).append('\n');
            }
            db.close();
            dbFile.delete();

            runOnMainSync(() -> activity.finish());
            result.putString("stream", "\n" + out + "PERF DONE\n");
            finish(Activity.RESULT_OK, result);
        } catch (Throwable t) {
            result.putString("stream", "\n" + out + "FAIL: " + android.util.Log.getStackTraceString(t));
            finish(Activity.RESULT_CANCELED, result);
        }
    }

    private static Object fieldOf(Object target, String name) throws Exception {
        java.lang.reflect.Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }

    private void launch() {
        Intent intent = new Intent().setClassName(getTargetContext(), "com.jy.notewatermark.ConfigActivity");
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        activity = startActivitySync(intent);
        waitForIdleSync();
    }

    private void count(View v, int[] counts) {
        counts[0]++;
        if (v instanceof TextView) counts[1]++;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) count(g.getChildAt(i), counts);
        }
    }
}
