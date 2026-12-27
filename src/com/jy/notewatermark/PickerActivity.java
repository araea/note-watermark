package com.jy.notewatermark;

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
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.loadingindicator.LoadingIndicator;
import com.google.android.material.textfield.TextInputLayout;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Full-screen picker for choosing which notes an export covers. It asks the notes app
 * for its metadata through the same provider bridge the export uses; an empty choice
 * is kept as "every note" so new notes need no re-picking.
 *
 * The last list is kept in memory for the process lifetime: reopening the picker paints
 * it immediately and refreshes quietly. Searching uses {@link PickerIndex}, so a large
 * notebook filters per keystroke without re-folding titles.
 */
public final class PickerActivity extends Activity {
    static final String EXTRA_PKG = "package";
    private static final long CACHE_MS = 5L * 60 * 1000;

    private static String cachePkg;
    private static List<PickerIndex.Row> cacheRows;
    private static long cacheAt;

    private MaterialStyle ui;
    private NotesApp app;
    private SharedPreferences prefs;
    private PickerIndex index = new PickerIndex(Collections.<PickerIndex.Row>emptyList());
    private final PickerSelection selection = new PickerSelection(Collections.<PickerIndex.Row>emptyList());
    /** Live read-only view of the chosen ids, kept for diagnostics and tests. */
    private final Set<String> selected = selection.selectedIds();
    private List<PickerIndex.Row> shown = Collections.emptyList();
    private ListView list;
    private View state;
    private LoadingIndicator loading;
    private TextView empty, count;
    private EditText search;
    private MaterialButton toggle, cancel, done, retry, open;
    private TextInputLayout searchLayout;
    private Adapter adapter;
    private boolean loadingData = true;
    private boolean loaded;
    private boolean failed, wasPaused;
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
        cancel = findViewById(R.id.pickCancel);
        done = findViewById(R.id.pickDone);
        retry = findViewById(R.id.pickRetry);
        open = findViewById(R.id.pickOpen);
        com.google.android.material.appbar.MaterialToolbar toolbar = findViewById(R.id.pickToolbar);
        toolbar.setTitle(app == NotesApp.PAPER ? R.string.pick_title_paper : R.string.pick_title_notes);
        toolbar.setNavigationOnClickListener(v -> finish());
        searchLayout.setHint(app == NotesApp.PAPER ? R.string.pick_search_hint : R.string.pick_search_folder);
        adapter = new Adapter();
        list.setAdapter(adapter);
    }

    private void paint() {
        searchLayout.setStartIconTintList(ColorStateList.valueOf(ui.muted));
        searchLayout.setEndIconTintList(ColorStateList.valueOf(ui.muted));
        cancel.setOnClickListener(v -> finish());
        done.setOnClickListener(v -> store());
        toggle.setOnClickListener(v -> toggleVisible());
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
        com.google.android.material.appbar.MaterialToolbar toolbar = findViewById(R.id.pickToolbar);
        toolbar.setNavigationIconTint(ui.ink);
    }

    private void load() {
        main.removeCallbacks(timeout);
        loadingData = true;
        failed = false;
        boolean cached = app.pkg.equals(cachePkg) && cacheRows != null
                && System.currentTimeMillis() - cacheAt < CACHE_MS;
        if (cached) {
            // Show the last list at once, then refresh it without a spinner.
            loadingData = false;
            index = new PickerIndex(cacheRows);
            index.warmUp();
            selection.setAll(index.all());
            loaded = true;
            preloadSelection();
            filterNow();
            fetch(true);
            return;
        }
        shown = Collections.emptyList();
        selection.setShown(shown);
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
                        if (!cleanFolder.isEmpty()) meta.append(cleanFolder);
                        if (updated > 0) {
                            if (meta.length() > 0) meta.append(" · ");
                            meta.append(date.format(new Date(updated)));
                        }
                        if (encrypted) {
                            if (meta.length() > 0) meta.append(" · ");
                            meta.append(getString(R.string.pick_encrypted));
                        }
                        rows.add(new PickerIndex.Row(id, cleanTitle, cleanFolder, meta.toString(),
                                updated, encrypted, recycled));
                    }
                }
            } catch (Throwable t) {
                fail[0] = true;
                android.util.Log.w("NoteWatermark", "picker list failed", t);
            }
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
                cacheAt = System.currentTimeMillis();
                index = new PickerIndex(rows);
                index.warmUp();
                selection.setAll(index.all());
                if (silent && loaded) preserveSelection();
                else preloadSelection();
                loaded = true;
                filterNow();
            });
        }, "note-watermark-list").start();
    }

    /** Keeps an in-progress selection when the list refreshes quietly underneath it. */
    private void preserveSelection() {
        selection.retainKnown();
    }

    private void preloadSelection() {
        selection.loadSaved(prefs.getString(ConfigContract.KEY_SELECTION_PREFIX + app.pkg, ""));
    }

    private void filterNow() {
        String query = search.getText().toString().trim();
        shown = index.filter(query);
        selection.setShown(shown);
        adapter.notifyDataSetChanged();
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

    private void renderCount() {
        int selectableTotal = selection.selectableTotal();
        int chosen = selection.chosen();
        int visibleSelectable = selection.visibleSelectable();
        String query = search.getText().toString().trim();
        if (chosen == 0 && selectableTotal > 0) {
            count.setText(R.string.pick_none_selected_hint);
        } else if (query.isEmpty()) {
            count.setText(getString(R.string.pick_count, chosen, selectableTotal));
        } else {
            count.setText(getString(R.string.pick_count_filtered, shown.size(), chosen));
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

    private void toggleVisible() {
        selection.toggleVisible();
        adapter.notifyDataSetChanged();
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

    private final class Adapter extends BaseAdapter {
        @Override public int getCount() { return shown.size(); }
        @Override public Object getItem(int position) { return shown.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override public View getView(int position, View convert, ViewGroup parent) {
            Holder holder;
            if (convert == null) {
                convert = LayoutInflater.from(PickerActivity.this).inflate(R.layout.item_pick, parent, false);
                holder = new Holder(convert);
                convert.setTag(holder);
            } else {
                holder = (Holder) convert.getTag();
            }
            holder.bind(shown.get(position));
            return convert;
        }
    }

    private final class Holder {
        final View row;
        final TextView title, meta;
        final CheckBox check;
        PickerIndex.Row item;

        Holder(View row) {
            this.row = row;
            title = row.findViewById(R.id.pickTitle);
            meta = row.findViewById(R.id.pickMeta);
            check = row.findViewById(R.id.pickCheck);
            row.setOnClickListener(v -> {
                if (item == null || !item.selectable()) return;
                selection.toggle(item);
                adapter.notifyDataSetChanged();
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
            title.setText(value.title);
            meta.setText(value.meta);
            boolean chosen = value.selectable() && selection.isSelected(value.id);
            check.setChecked(chosen);
            check.setEnabled(value.selectable());
            title.setAlpha(value.selectable() ? 1f : 0.55f);
            meta.setAlpha(value.selectable() ? 1f : 0.55f);
            row.setEnabled(value.selectable());
            row.setClickable(value.selectable());
            row.setActivated(chosen);
        }
    }
}
