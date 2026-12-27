package com.jy.notewatermark;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DefaultItemAnimator;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.loadingindicator.LoadingIndicator;
import com.google.android.material.textfield.TextInputLayout;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Full-screen picker for choosing which notes an export covers. The notes app hands over
 * every note with its notebook path; {@link PickerTree} folds those paths back into the
 * same folder hierarchy the app shows, so a folder header can expand, collapse, and
 * select its whole subtree.
 *
 * A blank saved range still means "every note" so new notes need no re-picking. The last
 * list is kept in memory for the process lifetime: reopening the picker paints it immediately
 * and refreshes quietly. Searching uses {@link PickerIndex}; expanding or collapsing a
 * folder touches only that folder's rows, never the whole library.
 */
public final class PickerActivity extends Activity {
    static final String EXTRA_PKG = "package";
    static final String PICKER_EXPANDED_PREFIX = "picker_expanded_";
    private static final long CACHE_MS = 5L * 60 * 1000;
    private static final int INDENT_STEP_DP = 16;
    private static final int MAX_INDENT_LEVELS = 4;

    private static String cachePkg;
    private static List<PickerIndex.Row> cacheRows;
    private static PickerIndex cacheIndex;
    private static PickerTree cacheTree;
    private static long cacheAt;

    private MaterialStyle ui;
    private NotesApp app;
    private SharedPreferences prefs;
    private PickerIndex index = new PickerIndex(Collections.<PickerIndex.Row>emptyList());
    private PickerTree tree = new PickerTree(Collections.<PickerIndex.Row>emptyList());
    private final PickerSelection selection = new PickerSelection(Collections.<PickerIndex.Row>emptyList());
    /** Live read-only view of the chosen ids, kept for diagnostics and tests. */
    private final Set<String> selected = selection.selectedIds();
    private List<PickerIndex.Row> shown = Collections.emptyList();
    private final List<PickerTree.Entry> entries = new ArrayList<PickerTree.Entry>();
    private final Set<String> expanded = new HashSet<String>();
    private final Set<String> searchCollapsed = new HashSet<String>();
    private RecyclerView list;
    private View state;
    private LoadingIndicator loading;
    private TextView empty, count;
    private EditText search;
    private MaterialButton toggle, expandAll, cancel, done, retry, open;
    private TextInputLayout searchLayout;
    private Adapter adapter;
    private boolean loadingData = true;
    private boolean loaded;
    private boolean failed, wasPaused;
    private boolean queryActive;
    private boolean largeText;
    private boolean expandedInitialized;
    private String appliedQuery;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable filterTask = this::filterNow;
    private final Runnable timeout = () -> {
        if (!loadingData || isFinishing() || isDestroyed()) return;
        android.util.Log.w("NoteWatermark", "picker load timed out " + app.pkg);
        loadingData = false;
        failed = true;
        showState(getString(R.string.pick_failed), false);
        renderCount();
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        app = NotesApp.forPackage(getIntent().getStringExtra(EXTRA_PKG));
        if (app == null) {
            finish();
            return;
        }
        ui = new MaterialStyle(this);
        ui.applyWindow();
        prefs = getSharedPreferences(ConfigContract.PREFS, 0);
        setContentView(R.layout.activity_picker);
        bind();
        paint();
        load();
    }

    private void bind() {
        list = findViewById(R.id.pickList);
        state = findViewById(R.id.pickState);
        loading = findViewById(R.id.pickLoading);
        empty = findViewById(R.id.pickEmpty);
        count = findViewById(R.id.pickCount);
        search = findViewById(R.id.pickSearch);
        searchLayout = findViewById(R.id.pickSearchLayout);
        toggle = findViewById(R.id.pickToggle);
        expandAll = findViewById(R.id.pickExpandAll);
        cancel = findViewById(R.id.pickCancel);
        done = findViewById(R.id.pickDone);
        retry = findViewById(R.id.pickRetry);
        open = findViewById(R.id.pickOpen);
        MaterialToolbar toolbar = findViewById(R.id.pickToolbar);
        toolbar.setTitle(app == NotesApp.PAPER ? R.string.pick_title_paper : R.string.pick_title_notes);
        toolbar.setNavigationOnClickListener(v -> finish());
        searchLayout.setHint(app == NotesApp.PAPER ? R.string.pick_search_hint : R.string.pick_search_folder);
        list.setLayoutManager(new LinearLayoutManager(this));
        adapter = new Adapter();
        list.setAdapter(adapter);
        DefaultItemAnimator animator = new DefaultItemAnimator() {
            @Override public boolean animateChange(RecyclerView.ViewHolder oldHolder,
                    RecyclerView.ViewHolder newHolder, int fromX, int fromY, int toX, int toY) {
                // Chevrons animate themselves; rebinding a row should not flash it.
                return false;
            }
        };
        animator.setAddDuration(190L);
        animator.setRemoveDuration(150L);
        animator.setMoveDuration(220L);
        animator.setSupportsChangeAnimations(false);
        list.setItemAnimator(animator);
        list.setHasFixedSize(false);
    }

    private void paint() {
        largeText = getResources().getConfiguration().fontScale >= 1.5f;
        searchLayout.setStartIconTintList(ColorStateList.valueOf(ui.muted));
        searchLayout.setEndIconTintList(ColorStateList.valueOf(ui.muted));
        expandAll.setIconTint(ColorStateList.valueOf(ui.muted));
        cancel.setOnClickListener(v -> finish());
        done.setOnClickListener(v -> store());
        toggle.setOnClickListener(v -> toggleScope());
        expandAll.setOnClickListener(v -> toggleExpandAll());
        retry.setOnClickListener(v -> load());
        open.setOnClickListener(v -> openApp());
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int c, int a) { }
            public void onTextChanged(CharSequence s, int start, int b, int c) { }
            public void afterTextChanged(Editable s) {
                main.removeCallbacks(filterTask);
                if (s.length() == 0) main.post(filterTask);
                else main.postDelayed(filterTask, 60L);
            }
        });
        MaterialToolbar toolbar = findViewById(R.id.pickToolbar);
        toolbar.setNavigationIconTint(ui.ink);
    }

    // ----------------------------------------------------------------- loading

    private void load() {
        main.removeCallbacks(timeout);
        loadingData = true;
        failed = false;
        boolean cached = app.pkg.equals(cachePkg) && cacheRows != null && cacheIndex != null
                && cacheTree != null && System.currentTimeMillis() - cacheAt < CACHE_MS;
        if (cached) {
            // Show the last list at once, then refresh it without a spinner.
            loadingData = false;
            index = cacheIndex;
            tree = cacheTree;
            useData(false);
            loaded = true;
            filterNow();
            fetch(true);
            return;
        }
        shown = Collections.emptyList();
        entries.clear();
        adapter.notifyDataSetChanged();
        showState(getString(R.string.pick_loading), true);
        renderCount();
        main.postDelayed(timeout, 6000L);
        fetch(false);
    }

    /** Reads the list from the notes app; silent refreshes keep the visible cache on failure. */
    private void fetch(final boolean silent) {
        new Thread(() -> {
            final List<PickerIndex.Row> rows = new ArrayList<PickerIndex.Row>();
            final boolean[] fail = { false };
            PickerIndex builtIndex = null;
            PickerTree builtTree = null;
            try (Cursor cursor = getContentResolver().query(app.listUri(), null, null, null, null)) {
                if (cursor == null) {
                    fail[0] = true;
                } else {
                    SimpleDateFormat date = new SimpleDateFormat("M月d日 HH:mm", Locale.CHINA);
                    while (cursor.moveToNext()) {
                        String id = cursor.getString(0);
                        if (id == null || id.isEmpty()) continue;
                        String title = cursor.getString(1);
                        String folder = cursor.getString(2);
                        boolean encrypted = cursor.getInt(4) != 0;
                        boolean recycled = cursor.getInt(5) != 0;
                        long updated = cursor.getLong(3);
                        String cleanTitle = title == null || title.trim().isEmpty()
                                ? ExportKit.UNTITLED : title;
                        String cleanFolder = folder == null ? "" : folder;
                        StringBuilder meta = new StringBuilder();
                        if (updated > 0) meta.append(date.format(new Date(updated)));
                        if (encrypted) {
                            if (meta.length() > 0) meta.append(" · ");
                            meta.append(getString(R.string.pick_encrypted));
                        }
                        rows.add(new PickerIndex.Row(id, cleanTitle, cleanFolder, meta.toString(),
                                updated, encrypted, recycled));
                    }
                    builtIndex = new PickerIndex(rows);
                    builtTree = new PickerTree(rows);
                }
            } catch (Throwable t) {
                fail[0] = true;
                android.util.Log.w("NoteWatermark", "picker list failed", t);
            }
            final PickerIndex fetchedIndex = builtIndex;
            final PickerTree fetchedTree = builtTree;
            main.post(() -> {
                main.removeCallbacks(timeout);
                if (isFinishing() || isDestroyed()) return;
                loadingData = false;
                if (fail[0]) {
                    if (!silent) {
                        failed = true;
                        showState(getString(R.string.pick_failed), false);
                        renderCount();
                    }
                    return;
                }
                cachePkg = app.pkg;
                cacheRows = rows;
                cacheIndex = fetchedIndex;
                cacheTree = fetchedTree;
                cacheAt = System.currentTimeMillis();
                index = fetchedIndex;
                tree = fetchedTree;
                useData(silent && loaded);
                loaded = true;
                filterNow();
            });
        }, "note-watermark-list").start();
    }

    /** Binds a freshly built index/tree to the live selection and expansion state. */
    private void useData(boolean preserveSelection) {
        selection.setAll(index.all());
        if (preserveSelection) selection.retainKnown();
        else preloadSelection();
        index.warmUp();
        if (!expandedInitialized) {
            loadExpandedState();
            expandedInitialized = true;
        } else {
            expanded.retainAll(tree.allPaths());
        }
    }

    private void preloadSelection() {
        selection.loadSaved(prefs.getString(ConfigContract.KEY_SELECTION_PREFIX + app.pkg, ""));
    }

    private void loadExpandedState() {
        expanded.clear();
        String key = PICKER_EXPANDED_PREFIX + app.pkg;
        if (prefs.contains(key)) {
            expanded.addAll(parseLines(prefs.getString(key, "")));
        } else if (tree.roots.size() == 1 && tree.total <= 8) {
            // A single small notebook should show its notes without an extra tap.
            expanded.add(tree.roots.get(0).path);
        }
        expanded.retainAll(tree.allPaths());
    }

    private void persistExpanded() {
        StringBuilder value = new StringBuilder();
        for (String path : expanded) {
            if (value.length() > 0) value.append('\n');
            value.append(path);
        }
        prefs.edit().putString(PICKER_EXPANDED_PREFIX + app.pkg, value.toString()).apply();
    }

    private static Set<String> parseLines(String value) {
        Set<String> result = new HashSet<String>();
        if (value == null) return result;
        for (String line : value.split("\n")) {
            String path = line.trim();
            if (!path.isEmpty()) result.add(path);
        }
        return result;
    }

    // ---------------------------------------------------------------- filtering

    private void filterNow() {
        String raw = search.getText().toString().trim();
        boolean changedQuery = appliedQuery != null && !raw.equals(appliedQuery);
        String previous = appliedQuery;
        appliedQuery = raw;
        queryActive = !raw.isEmpty();
        searchCollapsed.clear();
        shown = index.filter(raw);
        selection.setShown(shown);
        if (queryActive) tree.beginFilter(shown);
        else tree.clearFilter();
        rebuildEntries();
        adapter.notifyDataSetChanged();
        if (changedQuery && previous != null) list.scrollToPosition(0);
        updateExpandAll();
        if (loadingData) {
            showState(getString(R.string.pick_loading), true);
        } else if (failed) {
            showState(getString(R.string.pick_failed), false);
        } else if (index.all().isEmpty()) {
            showState(getString(R.string.pick_empty), false);
        } else if (shown.isEmpty()) {
            showState(getString(R.string.pick_empty_search), false);
        } else {
            showState(null, false);
        }
        renderCount();
    }

    /** Rebuilds the visible row list from the tree; only called on load, filter and expand-all. */
    private void rebuildEntries() {
        entries.clear();
        entries.addAll(tree.flatten(expanded, queryActive, searchCollapsed));
    }

    /** Re-binds the handful of attached rows without invalidating the whole list. */
    private void rebindVisible() {
        for (int i = 0; i < list.getChildCount(); i++) {
            RecyclerView.ViewHolder holder = list.getChildViewHolder(list.getChildAt(i));
            if (holder instanceof FolderHolder) {
                FolderHolder folderHolder = (FolderHolder) holder;
                if (folderHolder.boundFolder != null) folderHolder.bind(folderHolder.boundFolder);
            } else if (holder instanceof NoteHolder) {
                NoteHolder noteHolder = (NoteHolder) holder;
                if (noteHolder.item != null) noteHolder.bind(noteHolder.item);
            }
        }
    }

    private void rebindFolderHeaders(PickerTree.Folder start) {
        for (PickerTree.Folder folder = start; folder != null; folder = folder.parent) {
            RecyclerView.ViewHolder holder = list.findViewHolderForItemId(folderItemId(folder.path));
            if (holder instanceof FolderHolder) ((FolderHolder) holder).bind(folder);
        }
    }

    private void showState(String message, boolean spin) {
        boolean show = message != null;
        state.setVisibility(show ? View.VISIBLE : View.GONE);
        list.setVisibility(show ? View.GONE : View.VISIBLE);
        loading.setVisibility(show && spin ? View.VISIBLE : View.GONE);
        empty.setVisibility(show && !spin ? View.VISIBLE : View.GONE);
        boolean error = show && !spin && failed;
        retry.setVisibility(error ? View.VISIBLE : View.GONE);
        open.setVisibility(error ? View.VISIBLE : View.GONE);
        if (error) {
            open.setText(getString(R.string.pick_open, "「" + getString(
                    app == NotesApp.PAPER ? R.string.app_paper : R.string.app_notes) + "」"));
        }
        if (message != null && !spin) empty.setText(message);
    }

    private void openApp() {
        Intent intent = getPackageManager().getLaunchIntentForPackage(app.pkg);
        if (intent == null) return;
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { startActivity(intent); } catch (RuntimeException ignored) { }
    }

    @Override protected void onPause() {
        wasPaused = true;
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        if (wasPaused) {
            wasPaused = false;
            if (failed && !loadingData) load();
            else if (!loadingData) fetch(true);
        }
    }

    @Override protected void onDestroy() {
        main.removeCallbacks(filterTask);
        main.removeCallbacks(timeout);
        super.onDestroy();
    }

    // ------------------------------------------------------------------ counts

    private void renderCount() {
        int selectableTotal = selection.selectableTotal();
        int chosen = selection.chosen();
        int visibleSelectable = selection.visibleSelectable();
        String query = search.getText().toString().trim();
        if (index.all().isEmpty()) {
            count.setText("");
        } else if (!query.isEmpty()) {
            count.setText(getString(R.string.pick_count_filtered, shown.size(), chosen));
        } else if (chosen == 0 && selectableTotal > 0) {
            count.setText(R.string.pick_none_selected_hint);
        } else {
            count.setText(getString(R.string.pick_count_folders, chosen, selectableTotal,
                    tree.folders.size()));
        }
        toggle.setVisibility(visibleSelectable > 0 ? View.VISIBLE : View.GONE);
        toggle.setText(selection.allVisibleChosen() ? R.string.pick_none : R.string.pick_all);
        boolean ready = selectableTotal > 0 && !loadingData && !failed;
        done.setEnabled(ready);
        done.setAlpha(ready ? 1f : 0.38f);
        done.setText(chosen > 0 && chosen < selectableTotal
                ? getString(R.string.pick_done) + " (" + chosen + ")"
                : getString(R.string.pick_done));
    }

    private void updateExpandAll() {
        boolean show = loaded && !queryActive && !tree.folders.isEmpty();
        expandAll.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show) return;
        boolean allExpanded = expanded.containsAll(tree.allPaths());
        expandAll.setIconResource(allExpanded ? R.drawable.ic_unfold_less : R.drawable.ic_unfold_more);
        String label = getString(allExpanded ? R.string.pick_collapse_all : R.string.pick_expand_all);
        expandAll.setContentDescription(label);
        expandAll.setTooltipText(label);
    }

    private void toggleScope() {
        if (selection.visibleSelectable() <= 0) return;
        ui.haptic(toggle);
        selection.toggleVisible();
        rebindVisible();
        renderCount();
    }

    private void toggleExpandAll() {
        if (queryActive || tree.folders.isEmpty()) return;
        ui.haptic(expandAll);
        Set<String> paths = tree.allPaths();
        boolean collapse = expanded.containsAll(paths);
        if (collapse) expanded.clear();
        else expanded.addAll(paths);
        persistExpanded();
        rebuildEntries();
        adapter.notifyDataSetChanged();
        updateExpandAll();
        if (collapse) list.scrollToPosition(0);
    }

    private void toggleExpanded(PickerTree.Folder folder, int pos) {
        if (folder == null) return;
        if (pos < 0 || pos >= entries.size() || entries.get(pos).type != PickerTree.TYPE_FOLDER
                || entries.get(pos).folder != folder) {
            rebuildEntries();
            adapter.notifyDataSetChanged();
            updateExpandAll();
            return;
        }
        boolean wasOpen = PickerTree.isExpanded(folder, expanded, queryActive, searchCollapsed);
        if (wasOpen) {
            List<PickerTree.Entry> removed = tree.entriesAfterHeader(folder, expanded,
                    queryActive, searchCollapsed);
            if (queryActive) searchCollapsed.add(folder.path);
            else {
                expanded.remove(folder.path);
                persistExpanded();
                updateExpandAll();
            }
            int start = pos + 1;
            int end = Math.min(entries.size(), start + removed.size());
            if (end > start) {
                entries.subList(start, end).clear();
                adapter.notifyItemRangeRemoved(start, end - start);
            }
        } else {
            if (queryActive) searchCollapsed.remove(folder.path);
            else {
                expanded.add(folder.path);
                persistExpanded();
                updateExpandAll();
            }
            List<PickerTree.Entry> inserted = tree.entriesAfterHeader(folder, expanded,
                    queryActive, searchCollapsed);
            int start = pos + 1;
            entries.addAll(start, inserted);
            adapter.notifyItemRangeInserted(start, inserted.size());
        }
        RecyclerView.ViewHolder holder = list.findViewHolderForItemId(folderItemId(folder.path));
        if (holder instanceof FolderHolder) ((FolderHolder) holder).bind(folder);
        else adapter.notifyItemChanged(pos);
    }

    private void toggleFolder(PickerTree.Folder folder) {
        if (folder == null || folder.selectable <= 0) return;
        selection.toggleFolder(folder);
        ui.haptic(list);
        rebindVisible();
        renderCount();
    }

    private void store() {
        // Choosing everything is the same as no range, and keeps future notes covered.
        String value = selection.storeValue();
        SharedPreferences.Editor edit = prefs.edit();
        if (value.isEmpty()) edit.remove(ConfigContract.KEY_SELECTION_PREFIX + app.pkg);
        else edit.putString(ConfigContract.KEY_SELECTION_PREFIX + app.pkg, value);
        edit.apply();
        Remote.init();
        Remote.publishSelection(app.pkg, value);
        setResult(RESULT_OK);
        finish();
    }

    private CharSequence folderMeta(PickerTree.Folder folder) {
        if (queryActive) {
            return folder.chosen > 0
                    ? getString(R.string.pick_folder_match_selected, folder.matched, folder.chosen)
                    : getString(R.string.pick_folder_match, folder.matched);
        }
        if (folder.selectable == 0 && folder.encrypted > 0) {
            return getString(R.string.pick_folder_encrypted, folder.total);
        }
        if (folder.chosen > 0) {
            return getString(R.string.pick_folder_meta_selected, folder.total, folder.chosen);
        }
        if (folder.encrypted > 0) {
            return getString(R.string.pick_folder_encrypted_some, folder.total, folder.encrypted);
        }
        return getString(R.string.pick_folder_meta, folder.total);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static long stableId(PickerTree.Entry entry) {
        return entry.type == PickerTree.TYPE_FOLDER
                ? folderItemId(entry.folder.path) : noteItemId(entry.note.id);
    }

    private static long folderItemId(String path) { return fnv("F:" + path); }
    private static long noteItemId(String id) { return fnv("N:" + id); }

    private static long fnv(String key) {
        long hash = 0xcbf29ce484222325L;
        for (int i = 0; i < key.length(); i++) {
            hash ^= key.charAt(i);
            hash *= 0x100000001b3L;
        }
        return hash;
    }

    // ----------------------------------------------------------------- adapter

    private PickerTree.Entry entryAt(int position) {
        if (position < 0 || position >= entries.size()) return null;
        return entries.get(position);
    }

    private final class Adapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        Adapter() { setHasStableIds(true); }

        @Override public int getItemCount() { return entries.size(); }

        @Override public long getItemId(int position) { return stableId(entries.get(position)); }

        @Override public int getItemViewType(int position) {
            return entries.get(position).type;
        }

        @NonNull @Override public RecyclerView.ViewHolder onCreateViewHolder(
                @NonNull ViewGroup parent, int viewType) {
            LayoutInflater inflater = LayoutInflater.from(PickerActivity.this);
            if (viewType == PickerTree.TYPE_FOLDER) {
                return new FolderHolder(inflater.inflate(R.layout.item_pick_folder, parent, false));
            }
            return new NoteHolder(inflater.inflate(R.layout.item_pick, parent, false));
        }

        @Override public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            PickerTree.Entry entry = entries.get(position);
            if (holder instanceof FolderHolder) ((FolderHolder) holder).bind(entry.folder);
            else ((NoteHolder) holder).bind(entry.note);
        }
    }

    private final class FolderHolder extends RecyclerView.ViewHolder {
        final View row, badge;
        final ImageView chevron, icon;
        final TextView title, meta;
        final TriStateCheckBox check;
        final android.graphics.drawable.Drawable badgeRoot, badgeNested;
        String boundPath, boundCheckPath;
        PickerTree.Folder boundFolder;
        boolean open;

        FolderHolder(View row) {
            super(row);
            this.row = row;
            badgeRoot = ui.shape(ui.primaryContainer, R.style.Shape_Sujian_Notice);
            badgeNested = ui.shape(ui.secondaryContainer, R.style.Shape_Sujian_Notice);
            chevron = row.findViewById(R.id.pickFolderChevron);
            badge = row.findViewById(R.id.pickFolderBadge);
            icon = row.findViewById(R.id.pickFolderIcon);
            title = row.findViewById(R.id.pickFolderTitle);
            meta = row.findViewById(R.id.pickFolderMeta);
            check = row.findViewById(R.id.pickFolderCheck);
            check.setColors(ui.primary, ui.outline, ui.onPrimary);
            row.setOnClickListener(v -> {
                int position = getBindingAdapterPosition();
                PickerTree.Entry entry = entryAt(position);
                if (entry != null && entry.type == PickerTree.TYPE_FOLDER) {
                    ui.haptic(row);
                    toggleExpanded(entry.folder, position);
                }
            });
            check.setOnClickListener(v -> {
                PickerTree.Entry entry = entryAt(getBindingAdapterPosition());
                if (entry != null && entry.type == PickerTree.TYPE_FOLDER) {
                    toggleFolder(entry.folder);
                }
            });
        }

        void bind(PickerTree.Folder folder) {
            boundFolder = folder;
            boolean isOpen = PickerTree.isExpanded(folder, expanded, queryActive, searchCollapsed);
            int depth = Math.min(folder.depth, MAX_INDENT_LEVELS);
            row.setPadding(dp(10 + depth * INDENT_STEP_DP), dp(3), 0, dp(3));
            title.setText(folder.name);
            title.setMaxLines(largeText ? Integer.MAX_VALUE : 2);
            CharSequence summary = folderMeta(folder);
            meta.setText(summary);
            meta.setMaxLines(largeText ? Integer.MAX_VALUE : 2);
            badge.setBackground(folder.depth == 0 ? badgeRoot : badgeNested);
            badge.setClipToOutline(true);
            icon.setImageResource(isOpen ? R.drawable.ic_folder_open : R.drawable.ic_folder);
            icon.setImageTintList(ColorStateList.valueOf(
                    folder.depth == 0 ? ui.onPrimaryContainer : ui.onSecondaryContainer));
            chevron.setImageTintList(ColorStateList.valueOf(ui.muted));

            if (!folder.path.equals(boundPath)) {
                boundPath = folder.path;
                open = isOpen;
                chevron.setRotation(isOpen ? 90f : 0f);
            } else if (open != isOpen) {
                open = isOpen;
                if (ValueAnimator.areAnimatorsEnabled()) {
                    chevron.animate().rotation(isOpen ? 90f : 0f).setDuration(220L)
                            .setInterpolator(ui.expressive()).start();
                } else {
                    chevron.setRotation(isOpen ? 90f : 0f);
                }
            }

            check.setEnabled(folder.selectable > 0);
            check.setAlpha(folder.selectable > 0 ? 1f : 0.38f);
            int state = folder.allChosen() ? TriStateCheckBox.CHECKED
                    : folder.partial() ? TriStateCheckBox.PARTIAL : TriStateCheckBox.UNCHECKED;
            check.setState(state, folder.path.equals(boundCheckPath));
            boundCheckPath = folder.path;
            check.setContentDescription(getString(R.string.pick_folder_check_cd, folder.name));
            row.setActivated(isOpen);
            row.setContentDescription(getString(R.string.pick_folder_cd, folder.name, summary.toString(),
                    getString(isOpen ? R.string.pick_expanded : R.string.pick_collapsed)));
        }
    }

    private final class NoteHolder extends RecyclerView.ViewHolder {
        final View row;
        final TextView title, meta;
        final MaterialCheckBox check;
        PickerIndex.Row item;

        NoteHolder(View row) {
            super(row);
            this.row = row;
            title = row.findViewById(R.id.pickTitle);
            meta = row.findViewById(R.id.pickMeta);
            check = row.findViewById(R.id.pickCheck);
            row.setOnClickListener(v -> {
                if (item == null || !item.selectable()) return;
                selection.toggle(item);
                ui.haptic(row);
                bind(item);
                rebindFolderHeaders(item.folderNode);
                renderCount();
            });
            row.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override public void onInitializeAccessibilityNodeInfo(View host,
                        AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(host, info);
                    PickerIndex.Row current = item;
                    info.setClassName(CheckBox.class.getName());
                    info.setCheckable(true);
                    info.setChecked(current != null && selection.isSelected(current.id));
                    info.setEnabled(current != null && current.selectable());
                }
            });
        }

        void bind(PickerIndex.Row value) {
            item = value;
            int depth = value.folderNode == null ? 0 : value.folderNode.depth;
            int level = Math.min(depth + 1, MAX_INDENT_LEVELS);
            row.setPadding(dp(75 + level * INDENT_STEP_DP), dp(7), dp(4), dp(7));
            title.setText(value.title);
            title.setMaxLines(largeText ? Integer.MAX_VALUE : 2);
            meta.setText(value.meta);
            meta.setMaxLines(largeText ? Integer.MAX_VALUE : 1);
            meta.setVisibility(value.meta.isEmpty() ? View.GONE : View.VISIBLE);
            boolean chosen = value.selectable() && selection.isSelected(value.id);
            check.setChecked(chosen);
            check.setEnabled(value.selectable());
            float alpha = value.selectable() ? 1f : 0.55f;
            title.setAlpha(alpha);
            meta.setAlpha(alpha);
            check.setAlpha(value.selectable() ? 1f : 0.55f);
            row.setEnabled(value.selectable());
            row.setClickable(value.selectable());
            row.setActivated(chosen);
        }
    }
}
