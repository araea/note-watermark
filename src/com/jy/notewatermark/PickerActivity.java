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
import com.google.android.material.color.DynamicColors;
import com.google.android.material.loadingindicator.LoadingIndicator;
import com.google.android.material.textfield.TextInputLayout;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Full-screen picker for choosing which notes an export covers. It asks the notes app
 * for its metadata through the same provider bridge the export uses; an empty choice
 * is kept as "every note" so new notes need no re-picking.
 */
public final class PickerActivity extends Activity {
    static final String EXTRA_PKG = "package";

    private MaterialStyle ui;
    private NotesApp app;
    private SharedPreferences prefs;
    private final List<Row> all = new ArrayList<Row>();
    private final List<Row> shown = new ArrayList<Row>();
    private final Set<String> selected = new HashSet<String>();
    private ListView list;
    private View state;
    private LoadingIndicator loading;
    private TextView empty, count;
    private EditText search;
    private MaterialButton toggle, cancel, done, retry, open;
    private TextInputLayout searchLayout;
    private Adapter adapter;
    private boolean loadingData = true;
    private boolean failed, wasPaused;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable timeout = () -> {
        if (!loadingData || isFinishing() || isDestroyed()) return;
        android.util.Log.w("NoteWatermark", "picker load timed out " + app.pkg);
        loadingData = false;
        failed = true;
        showState(getString(R.string.pick_failed), false);
        renderCount();
    };

    private static final class Row {
        final String id, title, folder;
        final long updated;
        final boolean encrypted, recycled;

        Row(String id, String title, String folder, long updated, boolean encrypted,
                boolean recycled) {
            this.id = id;
            this.title = title;
            this.folder = folder;
            this.updated = updated;
            this.encrypted = encrypted;
            this.recycled = recycled;
        }

        boolean selectable() {
            return !encrypted;
        }
    }

    @Override protected void onCreate(Bundle state) {
        DynamicColors.applyToActivityIfAvailable(this);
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
            public void afterTextChanged(Editable s) { filter(); }
        });
    }

    private void load() {
        main.removeCallbacks(timeout);
        loadingData = true;
        failed = false;
        shown.clear();
        adapter.notifyDataSetChanged();
        showState(getString(R.string.pick_loading), true);
        renderCount();
        main.postDelayed(timeout, 6000L);
        new Thread(() -> {
            final List<Row> rows = new ArrayList<Row>();
            final boolean[] fail = { false };
            try (Cursor cursor = getContentResolver().query(app.listUri(), null, null, null, null)) {
                if (cursor == null) {
                    fail[0] = true;
                } else {
                    while (cursor.moveToNext()) {
                        String id = cursor.getString(0);
                        if (id == null || id.isEmpty()) continue;
                        String title = cursor.getString(1);
                        String folder = cursor.getString(2);
                        boolean encrypted = cursor.getInt(4) != 0;
                        boolean recycled = cursor.getInt(5) != 0;
                        rows.add(new Row(id, title == null || title.trim().isEmpty()
                                ? ExportKit.UNTITLED : title,
                                folder == null ? "" : folder, cursor.getLong(3), encrypted, recycled));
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
                failed = fail[0];
                all.clear();
                all.addAll(rows);
                preloadSelection();
                filter();
            });
        }, "note-watermark-list").start();
    }

    private void preloadSelection() {
        selected.clear();
        String saved = prefs.getString(ConfigContract.KEY_SELECTION_PREFIX + app.pkg, "");
        if (saved.trim().isEmpty()) {
            for (Row row : all) {
                if (row.selectable()) selected.add(row.id);
            }
        } else {
            for (String line : saved.split("\n")) {
                String id = line.trim();
                if (!id.isEmpty()) selected.add(id);
            }
            // Drop ids that no longer exist, and never carry encrypted notes.
            Set<String> known = new HashSet<String>();
            for (Row row : all) known.add(row.id);
            selected.retainAll(known);
            for (Row row : all) if (!row.selectable()) selected.remove(row.id);
        }
    }

    private void filter() {
        String query = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        shown.clear();
        if (query.isEmpty()) {
            shown.addAll(all);
        } else {
            for (Row row : all) {
                if (row.title.toLowerCase(Locale.ROOT).contains(query)
                        || row.folder.toLowerCase(Locale.ROOT).contains(query)) {
                    shown.add(row);
                }
            }
        }
        adapter.notifyDataSetChanged();
        if (loadingData) {
            showState(getString(R.string.pick_loading), true);
        } else if (failed) {
            showState(getString(R.string.pick_failed), false);
        } else if (all.isEmpty()) {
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
        if (wasPaused && failed && !loadingData) {
            wasPaused = false;
            load();
        }
    }

    private void renderCount() {
        int selectableTotal = 0;
        for (Row row : all) if (row.selectable()) selectableTotal++;
        int chosen = 0;
        int visibleSelectable = 0;
        boolean allVisibleChosen = true;
        for (Row row : all) if (row.selectable() && selected.contains(row.id)) chosen++;
        for (Row row : shown) {
            if (!row.selectable()) continue;
            visibleSelectable++;
            if (!selected.contains(row.id)) allVisibleChosen = false;
        }
        String query = search.getText().toString().trim();
        if (chosen == 0 && selectableTotal > 0) {
            count.setText(R.string.pick_none_selected_hint);
        } else if (query.isEmpty()) {
            count.setText(getString(R.string.pick_count, chosen, selectableTotal));
        } else {
            count.setText(getString(R.string.pick_count_filtered, shown.size(), chosen));
        }
        toggle.setVisibility(visibleSelectable > 0 ? View.VISIBLE : View.GONE);
        toggle.setText(allVisibleChosen ? R.string.pick_none : R.string.pick_all);
        done.setEnabled(selectableTotal > 0 && !loadingData && !failed);
        done.setAlpha(selectableTotal > 0 && !loadingData && !failed ? 1f : 0.38f);
        done.setText(chosen > 0 && chosen < selectableTotal
                ? getString(R.string.pick_done) + " (" + chosen + ")"
                : getString(R.string.pick_done));
    }

    private void toggleVisible() {
        boolean allChosen = true;
        for (Row row : shown) {
            if (row.selectable() && !selected.contains(row.id)) {
                allChosen = false;
                break;
            }
        }
        for (Row row : shown) {
            if (!row.selectable()) continue;
            if (allChosen) selected.remove(row.id);
            else selected.add(row.id);
        }
        adapter.notifyDataSetChanged();
        renderCount();
    }

    private void store() {
        int selectableTotal = 0;
        int chosen = 0;
        for (Row row : all) {
            if (!row.selectable()) continue;
            selectableTotal++;
            if (selected.contains(row.id)) chosen++;
        }
        StringBuilder joined = new StringBuilder();
        // Choosing everything is the same as no range, and keeps future notes covered.
        if (chosen > 0 && chosen < selectableTotal) {
            for (String id : selected) {
                if (joined.length() > 0) joined.append('\n');
                joined.append(id);
            }
        }
        String value = joined.toString();
        SharedPreferences.Editor edit = prefs.edit();
        if (value.isEmpty()) edit.remove(ConfigContract.KEY_SELECTION_PREFIX + app.pkg);
        else edit.putString(ConfigContract.KEY_SELECTION_PREFIX + app.pkg, value);
        edit.apply();
        Remote.init();
        Remote.publishSelection(app.pkg, value);
        setResult(RESULT_OK);
        finish();
    }

    private String date(long millis) {
        if (millis <= 0) return "";
        return new SimpleDateFormat("M月d日 HH:mm", Locale.CHINA).format(new Date(millis));
    }

    private final class Adapter extends BaseAdapter {
        @Override public int getCount() { return shown.size(); }
        @Override public Object getItem(int position) { return shown.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override public View getView(int position, View convert, ViewGroup parent) {
            View row = convert != null ? convert
                    : LayoutInflater.from(PickerActivity.this).inflate(R.layout.item_pick, parent, false);
            Row item = shown.get(position);
            TextView title = row.findViewById(R.id.pickTitle);
            TextView meta = row.findViewById(R.id.pickMeta);
            CheckBox check = row.findViewById(R.id.pickCheck);
            title.setText(item.title);
            StringBuilder line = new StringBuilder();
            if (!item.folder.isEmpty()) line.append(item.folder);
            String when = date(item.updated);
            if (!when.isEmpty()) {
                if (line.length() > 0) line.append(" · ");
                line.append(when);
            }
            if (item.encrypted) {
                if (line.length() > 0) line.append(" · ");
                line.append(getString(R.string.pick_encrypted));
            }
            meta.setText(line.toString());
            check.setChecked(item.selectable() && selected.contains(item.id));
            check.setEnabled(item.selectable());
            title.setAlpha(item.selectable() ? 1f : 0.55f);
            meta.setAlpha(item.selectable() ? 1f : 0.55f);
            row.setEnabled(item.selectable());
            row.setClickable(item.selectable());
            row.setOnClickListener(item.selectable() ? v -> {
                if (selected.contains(item.id)) selected.remove(item.id);
                else selected.add(item.id);
                notifyDataSetChanged();
                renderCount();
            } : null);
            row.setAccessibilityDelegate(item.selectable() ? new View.AccessibilityDelegate() {
                @Override public void onInitializeAccessibilityNodeInfo(View host,
                        AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(host, info);
                    info.setClassName(CheckBox.class.getName());
                    info.setCheckable(true);
                    info.setChecked(selected.contains(item.id));
                    info.setEnabled(true);
                }
            } : null);
            return row;
        }
    }
}
