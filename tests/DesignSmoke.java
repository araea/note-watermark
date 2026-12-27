package com.jy.notewatermark.test;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Checkable;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.util.Map;

/** Device UI regression checks; never exports the real Notes database. */
public final class DesignSmoke extends Instrumentation {
    private static final int MODE_HIDDEN = 0, MODE_BLANK = 1, MODE_CUSTOM = 2;
    private static final int STATUS_ACTIVE = 1, STATUS_INACTIVE = 3, STATUS_IDLE = 5, STATUS_SCOPE = 6;

    private boolean dark;
    private float fontScale = 1f;
    private int density;
    private Activity activity;
    private int displayId = -1;
    private SharedPreferences preferences;
    private Map<String, ?> original;
    private final StringBuilder report = new StringBuilder();

    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        String display = arguments == null ? null : arguments.getString("display");
        if (display != null) displayId = Integer.parseInt(display);
        start();
    }

    @Override public Activity newActivity(ClassLoader loader, String name, Intent intent)
            throws InstantiationException, IllegalAccessException, ClassNotFoundException {
        Activity activity = super.newActivity(loader, name, intent);
        Configuration config = new Configuration();
        config.uiMode = dark ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO;
        config.fontScale = fontScale;
        if (density != 0) config.densityDpi = density;
        activity.applyOverrideConfiguration(config);
        return activity;
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            checkShareAdapt();
            checkExportLinks();
            checkPaperShare();
            checkRelease();
            preferences = getTargetContext().getSharedPreferences("settings", 0);
            original = preferences.getAll();
            SharedPreferences.Editor clear = preferences.edit()
                    .remove("watermark_text").remove("keep_blank_space")
                    .remove("last_custom_text").remove("selected_mode")
                    .remove("selection_com.oplus.aipaper").remove("selection_com.coloros.note");
            for (String key : original.keySet()) {
                if (key.startsWith("status_") || key.startsWith("picker_expanded_")) clear.remove(key);
            }
            clear.commit();
            checkPicker();
            launch();
            onUi(() -> {
                check(mode() == MODE_BLANK, "unset settings start on the blank-spacing mode");
                check(((Checkable) button(MODE_BLANK)).isChecked(), "the chosen mode is the checked item");
                check(!((Checkable) button(MODE_HIDDEN)).isChecked()
                        && !((Checkable) button(MODE_CUSTOM)).isChecked(), "only one item is checked");
                check(button(MODE_BLANK).getClass().getSimpleName().equals("ChoiceButton"),
                        "choices are the connected M3E toggle buttons");
                android.view.accessibility.AccessibilityNodeInfo node =
                        button(MODE_BLANK).createAccessibilityNodeInfo();
                check("android.widget.RadioButton".contentEquals(node.getClassName())
                        && node.isCheckable() && node.isChecked(),
                        "a choice is announced as a checked radio button");
                check(node.getCollectionItemInfo() != null && node.getCollectionItemInfo().getRowIndex() == 1,
                        "a choice announces its place in the list");
                View modeGroup = (View) field(activity, "modeGroup");
                android.view.accessibility.AccessibilityNodeInfo groupNode = modeGroup.createAccessibilityNodeInfo();
                check(groupNode.getCollectionInfo() != null
                                && groupNode.getCollectionInfo().getSelectionMode()
                                == android.view.accessibility.AccessibilityNodeInfo.CollectionInfo.SELECTION_MODE_SINGLE,
                        "the three choices form one single-choice group");
                check(view("inputItem").getVisibility() == View.GONE,
                        "the text field only appears in the custom mode");
                check(text("modeDetail").getText().toString().contains("空白"),
                        "the supporting line explains the blank mode");
                check(view("previewFooter").getVisibility() == View.VISIBLE
                                && view("previewWatermark").getVisibility() == View.INVISIBLE
                                && view("previewDivider").getVisibility() == View.INVISIBLE,
                        "blank spacing keeps the footer's height without its text or rule");
                check(view("previewCard").getContentDescription().toString().contains("分享长图底部"),
                        "the preview is one summary node");
                check(view("shareCard").getHeight() > 0 && view("shareCard").getHeight() < dp(320),
                        "the share card stays compact at normal text");
                check(view("brandMark").getHeight() >= dp(52)
                                && view("brandMark").getWidth() == view("brandMark").getHeight(),
                        "the brand mark is a generous, square lockup anchor");
                check(text("brandTitle").getText().toString().equals("素笺")
                                && text("brandTitle").getTypeface() != null,
                        "the wordmark uses the serif brand title");
                for (View v : new View[] { button(MODE_HIDDEN), button(MODE_BLANK), button(MODE_CUSTOM),
                        exportButton(0), pickButton(0), view("versionCard"), view("autoCard"),
                        view("backupRow") })
                    if (v.getVisibility() == View.VISIBLE)
                        check(v.getHeight() >= dp(48), "target >= 48dp: " + idName(v));

                button(MODE_HIDDEN).performClick();
                check(view("previewFooter").getVisibility() == View.GONE, "hidden collapses the footer");
                check(text("modeDetail").getText().toString().contains("收起"),
                        "the supporting line explains the hidden outcome");
                flush();
                check(!preferences.getBoolean("keep_blank_space", true), "hidden persists by itself");
                check(preferences.getString("watermark_text", "x").isEmpty(), "hidden clears the text");

                button(MODE_CUSTOM).performClick();
                check(view("inputItem").getVisibility() == View.VISIBLE, "custom reveals the text field");
                check(text("modeDetail").getText().toString().contains("空白"),
                        "the supporting line explains the blank custom result");
                check(error() == null, "blank custom text is supported, not marked invalid");
                check(String.valueOf(helper()).contains("留白"),
                        "empty custom explains the actual blank result");
                edit().setText("  M3 Expressive  ");
                check(error() == null, "a written custom line has no validation error");
                check(helper() == null, "a written line needs no helper");
                check(text("previewWatermark").getText().toString().equals("M3 Expressive"),
                        "the preview trims what it shows");
                check(view("previewDivider").getVisibility() == View.VISIBLE,
                        "a custom watermark brings back the rule above it");
                check(text("modeDetail").getText().toString().contains("M3 Expressive"),
                        "the supporting line names the written line");
                flush();
                check(preferences.getString("watermark_text", "").equals("M3 Expressive"),
                        "typing persists on its own");

                button(MODE_BLANK).performClick();
                flush();
                check(preferences.getString("watermark_text", "x").isEmpty(),
                        "leaving the custom mode clears the stored watermark");
                check(preferences.getString("last_custom_text", "").equals("M3 Expressive"),
                        "the written line is remembered for next time");
                button(MODE_CUSTOM).performClick();
                check(mode() == MODE_CUSTOM, "picking custom again selects it");
                check(edit().getText().toString().trim().equals("M3 Expressive"),
                        "coming back offers the same line again");
                edit().setText("Draft survives recreation");
                flush();
            });

            Bundle saved = new Bundle();
            onUi(() -> {
                callActivityOnSaveInstanceState(activity, saved);
                check(saved.getInt("mode", -1) == MODE_CUSTOM, "instance state records the mode");
                check("Draft survives recreation".equals(saved.getString("draft")),
                        "instance state records the unfinished line");
                Object job = field(activity, "exportJob");
                set(job, "running", true);
                set(job, "message", "正在整理便签与附件，请稍候…");
            });
            ActivityMonitor monitor = addMonitor("com.jy.notewatermark.ConfigActivity", null, false);
            onUi(() -> activity.recreate());
            Activity replacement = monitor.waitForActivityWithTimeout(10000);
            check(replacement != null, "activity recreated");
            activity = replacement;
            removeMonitor(monitor);
            waitForIdleSync();
            onUi(() -> {
                for (View button : exportButtons())
                    check(!button.isEnabled(), "an in-flight export stays disabled after recreation");
                check(view("exportProgressRow").getVisibility() == View.VISIBLE,
                        "export progress survives recreation");
                Object job = field(activity, "exportJob");
                set(job, "running", false);
                set(job, "failed", true);
                set(job, "app", app("NOTES"));
                set(job, "message", "测试错误：请重试");
                invoke(activity, "renderExport");
                check(((TextView) exportButton(1)).getText().toString().equals("重试导出便签"),
                        "a failure offers a retry on the app that failed");
                check(((TextView) exportButton(0)).getText().toString().equals("导出全部笔记"),
                        "the other app's button is left as it was");
                check(exportButton(1).isEnabled(), "the retry is reachable");
                set(job, "failed", false);
                set(job, "app", null);
                set(job, "message", "");
                invoke(activity, "renderExport");
                check(view("exportStatus").getVisibility() == View.GONE, "an empty export state is hidden");
                preferences.edit().putString("selection_com.oplus.aipaper", "id-one\nid-two").commit();
                invoke(activity, "renderSelection");
                check(((TextView) exportButton(0)).getText().toString().equals("导出所选 2 条笔记"),
                        "a chosen range is named on the export button");
                check(((TextView) pickButton(0)).getText().toString().isEmpty(),
                        "the range button stays icon-only beside the export action");
                check(pickButton(0).getContentDescription().toString().contains("已选 2"),
                        "the range button explains its current range to a screen reader");
                preferences.edit().remove("selection_com.oplus.aipaper").commit();
                invoke(activity, "renderSelection");
                check(((TextView) exportButton(0)).getText().toString().equals("导出全部笔记"),
                        "clearing the range returns to exporting everything");
            });
            close();

            launch();
            onUi(() -> {
                button(MODE_CUSTOM).performClick();
                edit().setText("回到原处");
                flush();
            });
            close();
            launch();
            onUi(() -> {
                check(mode() == MODE_CUSTOM, "a cold start reopens on the saved mode");
                check(edit().getText().toString().equals("回到原处"),
                        "a cold start brings the saved line back");
                check(view("inputItem").getVisibility() == View.VISIBLE,
                        "a cold start reveals the field the mode needs");
                button(MODE_BLANK).performClick();
                flush();
            });
            close();

            launch();
            onUi(() -> {
                button(MODE_CUSTOM).performClick();
                edit().setText("");
                flush();
            });
            close();
            launch();
            onUi(() -> {
                check(mode() == MODE_CUSTOM, "empty custom selection survives a cold start");
                check(edit().length() == 0, "empty custom draft stays empty on cold start");
                button(MODE_BLANK).performClick();
                flush();
            });
            close();

            launch();
            capture("light", STATUS_ACTIVE, true);
            onUi(() -> {
                button(MODE_CUSTOM).performClick();
                edit().setText("摘自我的便签");
                flush();
            });
            capture("light-custom", STATUS_ACTIVE, true);
            onUi(() -> {
                button(MODE_HIDDEN).performClick();
                flush();
            });
            capture("light-hidden", STATUS_ACTIVE, true);
            onUi(() -> {
                button(MODE_BLANK).performClick();
                flush();
            });
            close();
            launch();
            capture("light-inactive", STATUS_INACTIVE, false);
            close();
            launch();
            capture("light-idle", STATUS_IDLE, false);
            capture("light-scope", STATUS_SCOPE, false);
            onUi(() -> {
                check(text("statusSummary").getText().toString().contains("待处理"),
                        "the header summarises a problem when one app needs attention");
                check(((TextView) field(rows()[0], "detail")).getText().toString().contains("授权")
                                || ((TextView) field(rows()[1], "detail")).getText().toString().contains("授权"),
                        "the scope tile says what action it offers");
            });
            close();
            dark = true;
            launch();
            capture("dark", STATUS_ACTIVE, true);
            close();
            capturePickerSnapshot("picker-dark");
            launch();
            pinUpdate(0, 0, "");
            capture("dark-update", STATUS_ACTIVE, true);
            close();
            dark = false;

            launch();
            pinUpdate(0, 0, "");
            capture("light-update", STATUS_ACTIVE, true);
            onUi(() -> {
                check(view("updateItem").getVisibility() == View.VISIBLE, "a newer release gets its card");
                check(text("updateTitle").getText().toString().contains("4.9.0"), "the card names the version");
                check(text("updateDetail").getText().toString().equals("新增：一键更新 · 修复：导出偶尔中断"),
                        "the card sums the release up by its section headings");
                check(text("updateAction").getText().toString().equals("立即更新"), "one button to update");
                check(view("updateAction").getHeight() >= dp(48) && view("updateNotes").getHeight() >= dp(48),
                        "update targets >= 48dp");
                check(text("versionDetail").getText().toString().contains("4.9.0"),
                        "the version row points at the new version too");
                android.view.accessibility.AccessibilityNodeInfo auto =
                        view("autoCard").createAccessibilityNodeInfo();
                check("android.widget.Switch".contentEquals(auto.getClassName()) && auto.isCheckable()
                                && auto.isChecked(), "the auto update row is announced as a checked switch");
            });
            pinUpdate(1, 2_000_000, "");
            capture("light-update-downloading", STATUS_ACTIVE, true);
            onUi(() -> {
                check(view("updateProgress").getVisibility() == View.VISIBLE, "a download shows its progress");
                check(text("updateAction").getText().toString().equals("取消"), "a download can be cancelled");
            });
            pinUpdate(2, 0, "");
            capture("light-update-permission", STATUS_ACTIVE, true);
            onUi(() -> check(text("updateAction").getText().toString().equals("去允许"),
                    "a missing install permission leads to the setting"));
            pinUpdate(0, 0, "安装包的签名与当前的素笺不同，没法覆盖安装");
            capture("light-update-failed", STATUS_ACTIVE, true);
            onUi(() -> {
                check(text("updateAction").getText().toString().equals("重试"), "a failure offers a retry");
                check(text("updateStatus").getText().toString().contains("签名"), "and says what went wrong");
            });
            close();

            fontScale = 2f;
            density = Math.round(getTargetContext().getResources().getDisplayMetrics().widthPixels / 320f * 160);
            launch();
            onUi(() -> {
                relayout(activity.getWindow().getDecorView());
                checkTextBounds(activity.getWindow().getDecorView());
                check(((LinearLayout) field(activity, "modeGroup")).getOrientation() == LinearLayout.VERTICAL,
                        "large text on a narrow screen stacks the three choices");
                check(button(MODE_BLANK).getHeight() >= dp(48), "stacked choice still has a 48dp target");
                check(((LinearLayout) field(activity, "statusGroup")).getOrientation() == LinearLayout.VERTICAL,
                        "large text gives each status tile the full width");
                check(view("brandMark").getHeight() >= dp(60), "the brand mark grows with the large-text header");
            });
            pinUpdate(1, 2_000_000, "");
            onUi(() -> {
                relayout(activity.getWindow().getDecorView());
                checkTextBounds(activity.getWindow().getDecorView());
                button(MODE_CUSTOM).performClick();
                edit().setText("ABCDEFGHIJKLMNOPQRSTUVWXYZABCDEFGHIJKLMNOPQRSTUVWXYZABCDEFGHIJKLMNOPQRSTUVWXYZABCDEFG");
                check(edit().length() == 80, "80-character input limit");
                flush();
                relayout(activity.getWindow().getDecorView());
                checkTextBounds(activity.getWindow().getDecorView());
            });
            capture("large-text-320dp", STATUS_ACTIVE, false);
            close();
            restore();
            result.putString("stream", "\n" + report + "PASS: expressive settings UI\n");
            finish(Activity.RESULT_OK, result);
        } catch (Throwable error) {
            try { if (activity != null) close(); restore(); } catch (Throwable ignored) {}
            result.putString("stream", "\n" + report + "FAIL: " + android.util.Log.getStackTraceString(error));
            finish(Activity.RESULT_CANCELED, result);
        }
    }

    /** The selection screen: tree folders, tri-state selection, search, expand-all and save. */
    private void checkPicker() throws Exception {
        Intent intent = new Intent().setClassName(getTargetContext(), "com.jy.notewatermark.PickerActivity")
                .putExtra("package", "com.oplus.aipaper")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        Activity picker = displayId < 0 ? startActivitySync(intent)
                : startActivitySync(intent, android.app.ActivityOptions.makeBasic()
                        .setLaunchDisplayId(displayId).toBundle());
        try {
            waitForIdleSync();
            boolean loaded = false;
            for (int attempt = 0; attempt < 100; attempt++) {
                final boolean[] state = { false, false };
                onUi(() -> {
                    try {
                        state[0] = (Boolean) field(picker, "loaded");
                        state[1] = (Boolean) field(picker, "failed");
                    } catch (Exception e) { throw new RuntimeException(e); }
                });
                if (state[0] || state[1]) { loaded = state[0]; break; }
                Thread.sleep(100);
            }
            if (!loaded) {
                final boolean[] cold = { false };
                onUi(() -> {
                    try {
                        View retry = (View) field(picker, "retry");
                        View open = (View) field(picker, "open");
                        String message = ((TextView) field(picker, "empty")).getText().toString();
                        check(retry.getVisibility() == View.VISIBLE
                                && open.getVisibility() == View.VISIBLE
                                && !message.isEmpty(),
                                "a cold notes app gets a clear retry / open-app state in the picker");
                        cold[0] = true;
                    } catch (Exception e) { throw new RuntimeException(e); }
                });
                check(cold[0], "the picker explains why the list is not available yet");
                return;
            }

            final int[] snapshot = new int[5]; // total, selectable, rows, roots, folders
            onUi(() -> {
                try {
                    relayout(picker.getWindow().getDecorView());
                    Object index = field(picker, "index");
                    Object tree = field(picker, "tree");
                    java.lang.reflect.Method allMethod = index.getClass().getDeclaredMethod("all");
                    allMethod.setAccessible(true);
                    java.util.List<?> all = (java.util.List<?>) allMethod.invoke(index);
                    snapshot[0] = all.size();
                    int selectable = 0;
                    for (Object item : all) {
                        if (!(Boolean) field(item, "encrypted")) selectable++;
                    }
                    snapshot[1] = selectable;
                    snapshot[2] = adapterCount(picker);
                    snapshot[3] = ((java.util.List<?>) field(tree, "roots")).size();
                    snapshot[4] = ((java.util.List<?>) field(tree, "folders")).size();
                    java.util.Set<String> selected = (java.util.Set<String>) field(picker, "selected");
                    check(selected.size() == selectable,
                            "opening the picker with no saved range checks every selectable note ("
                                    + selected.size() + " / " + selectable + " of " + snapshot[0] + ")");
                    check(snapshot[2] == snapshot[3],
                            "every notebook starts collapsed as one folder row (" + snapshot[2] + " rows, "
                                    + snapshot[3] + " top-level notebooks)");
                    java.util.List<?> entries = (java.util.List<?>) field(picker, "entries");
                    for (Object entry : entries) {
                        check(((Integer) field(entry, "type")) == 0, "collapsed rows are folder headers");
                    }
                    check(snapshot[4] > 0, "notebooks are grouped into a tree");
                } catch (Exception error) { throw new RuntimeException(error); }
            });

            // Expand all then collapse all via the summary icon action.
            onUi(() -> {
                try {
                    View expand = (View) field(picker, "expandAll");
                    check(expand.getVisibility() == View.VISIBLE, "expand-all action is available");
                    expand.performClick();
                    relayout(picker.getWindow().getDecorView());
                    check(adapterCount(picker) == snapshot[4] + snapshot[0],
                            "expand all reveals every notebook and note row");
                    expand.performClick();
                    relayout(picker.getWindow().getDecorView());
                    check(adapterCount(picker) == snapshot[3], "collapse all returns to notebook headers");
                } catch (Exception error) { throw new RuntimeException(error); }
            });
            Thread.sleep(160);
            waitForIdleSync();
            onUi(() -> {
                try {
                    relayout(picker.getWindow().getDecorView());
                    View reveal = recyclerRow(picker, 0);
                    check(reveal != null, "the first notebook header is on screen");
                    if (reveal != null) reveal.performClick();
                    relayout(picker.getWindow().getDecorView());
                    check(adapterCount(picker) > snapshot[3], "tapping a folder expands it");
                    Object tree = field(picker, "tree");
                    Object root = ((java.util.List<?>) field(tree, "roots")).get(0);
                    check(((Integer) field(root, "chosen")) > 0, "folder header counts selected notes");
                } catch (Exception error) { throw new RuntimeException(error); }
            });
            Thread.sleep(320);
            waitForIdleSync();
            onUi(() -> {
                try {
                    relayout(picker.getWindow().getDecorView());
                    View header = recyclerRow(picker, 0);
                    check(header != null, "expanded folder header is still attached");
                    if (header != null) header.performClick();
                    check(adapterCount(picker) == snapshot[3], "tapping an expanded folder collapses its subtree");
                } catch (Exception error) { throw new RuntimeException(error); }
            });
            waitForIdleSync();
            onUi(() -> {
                try {
                    relayout(picker.getWindow().getDecorView());
                    View header = recyclerRow(picker, 0);
                    if (header != null) header.performClick();
                    relayout(picker.getWindow().getDecorView());
                    check(adapterCount(picker) > snapshot[3], "re-expanding restores the folder subtree");
                } catch (Exception error) { throw new RuntimeException(error); }
            });
            Thread.sleep(320);
            waitForIdleSync();

            final int[] expandedRows = { 0 };
            onUi(() -> {
                try {
                    relayout(picker.getWindow().getDecorView());
                    expandedRows[0] = adapterCount(picker);
                    Object tree = field(picker, "tree");
                    Object root = ((java.util.List<?>) field(tree, "roots")).get(0);
                    int before = ((java.util.Set<String>) field(picker, "selected")).size();
                    int selectable = (Integer) field(root, "selectable");
                    View row = recyclerRow(picker, 0);
                    View checkView = row.findViewById(picker.getResources().getIdentifier(
                            "pickFolderCheck", "id", "com.jy.notewatermark"));
                    checkView.performClick();
                    int after = ((java.util.Set<String>) field(picker, "selected")).size();
                    check(after == before - selectable,
                            "folder checkbox clears its whole subtree (" + before + " -> " + after + ")");
                    check(((Integer) field(root, "chosen")) == 0, "folder counter reaches zero");
                } catch (Exception error) { throw new RuntimeException(error); }
            });
            Thread.sleep(180);
            waitForIdleSync();
            onUi(() -> {
                try {
                    relayout(picker.getWindow().getDecorView());
                    Object tree = field(picker, "tree");
                    Object root = ((java.util.List<?>) field(tree, "roots")).get(0);
                    int before = ((java.util.Set<String>) field(picker, "selected")).size() + (Integer) field(root, "selectable");
                    View row = recyclerRow(picker, 0);
                    View checkView = row == null ? null : row.findViewById(picker.getResources().getIdentifier(
                            "pickFolderCheck", "id", "com.jy.notewatermark"));
                    check(checkView != null, "folder checkbox survives its state change");
                    if (checkView != null) checkView.performClick();
                    check(((java.util.Set<String>) field(picker, "selected")).size() == before,
                            "clicking the empty folder checkbox selects it again");
                } catch (Exception error) { throw new RuntimeException(error); }
            });
            Thread.sleep(180);
            waitForIdleSync();

            // Find the first selectable note revealed under the expanded notebook, tap it off.
            final int[] notePosition = { -1 };
            onUi(() -> {
                try {
                    java.util.List<?> entries = (java.util.List<?>) field(picker, "entries");
                    for (int i = 1; i < entries.size(); i++) {
                        Object entry = entries.get(i);
                        if (((Integer) field(entry, "type")) == 0) break; // only direct note rows of the first folder
                        Object note = field(entry, "note");
                        if (!(Boolean) field(note, "encrypted")) { notePosition[0] = i; break; }
                    }
                    if (notePosition[0] < 0) {
                        for (int i = 1; i < entries.size(); i++) {
                            Object entry = entries.get(i);
                            if (((Integer) field(entry, "type")) == 1
                                    && !(Boolean) field(field(entry, "note"), "encrypted")) {
                                notePosition[0] = i;
                                break;
                            }
                        }
                    }
                    check(notePosition[0] >= 0, "the expanded notebook reveals a selectable note");
                    if (notePosition[0] >= 0) {
                        Object rv = field(picker, "list");
                        rv.getClass().getMethod("scrollToPosition", int.class).invoke(rv, notePosition[0]);
                    }
                } catch (Exception error) { throw new RuntimeException(error); }
            });
            Thread.sleep(160);
            waitForIdleSync();
            final int[] beforeNote = { 0 };
            onUi(() -> {
                try {
                    relayout(picker.getWindow().getDecorView());
                    Object rv = field(picker, "list");
                    Object holder = rv.getClass().getMethod("findViewHolderForAdapterPosition", int.class)
                            .invoke(rv, notePosition[0]);
                    View row = holder == null ? null : (View) holder.getClass().getField("itemView").get(holder);
                    check(row != null, "the note row is attached after scrolling");
                    if (row != null) {
                        beforeNote[0] = ((java.util.Set<String>) field(picker, "selected")).size();
                        row.performClick();
                        int after = ((java.util.Set<String>) field(picker, "selected")).size();
                        check(after == beforeNote[0] - 1, "tapping a note row toggles its selection");
                    }
                } catch (Exception error) { throw new RuntimeException(error); }
            });
            Thread.sleep(220);
            waitForIdleSync();
            onUi(() -> {
                try {
                    relayout(picker.getWindow().getDecorView());
                    Object tree = field(picker, "tree");
                    Object root = ((java.util.List<?>) field(tree, "roots")).get(0);
                    check((Integer) field(root, "chosen") == (Integer) field(root, "selectable") - 1,
                            "the folder header count follows the note toggle");
                    View folderRow = recyclerRow(picker, 0);
                    check(folderRow != null && ((TextView) folderRow.findViewById(picker.getResources()
                            .getIdentifier("pickFolderMeta", "id", "com.jy.notewatermark")))
                            .getText().toString().contains("已选"),
                            "the folder header paints the partial selection after one frame");
                    Object ui = field(picker, "ui");
                    write("picker-light", picker.getWindow().getDecorView(), (Integer) field(ui, "page"));
                } catch (Exception error) { throw new RuntimeException(error); }
            });
            Thread.sleep(160);
            waitForIdleSync();

            onUi(() -> {
                try {
                    EditText search = (EditText) field(picker, "search");
                    search.setText("no-such-note-zzz");
                } catch (Exception error) { throw new RuntimeException(error); }
            });
            Thread.sleep(220);
            waitForIdleSync();
            onUi(() -> {
                try {
                    check(adapterCount(picker) == 0 && ((java.util.List<?>) field(picker, "entries")).isEmpty(),
                            "a query with no match empties the tree");
                    EditText search = (EditText) field(picker, "search");
                    search.setText("");
                } catch (Exception error) { throw new RuntimeException(error); }
            });
            Thread.sleep(220);
            waitForIdleSync();
            final int[] searchCollapsedRows = { 0 };
            onUi(() -> {
                try {
                    relayout(picker.getWindow().getDecorView());
                    check(adapterCount(picker) == expandedRows[0],
                            "clearing the query restores the expanded rows (" + adapterCount(picker) + ")");
                    Object parent = field(picker, "tree");
                    check(((java.util.List<?>) field(parent, "folders")).size() == snapshot[4],
                            "notebook hierarchy is unchanged after searching");
                    View done = (View) field(picker, "done");
                    check(done.getHeight() >= Math.round(48 * picker.getResources().getDisplayMetrics().density),
                            "picker done target >= 48dp");
                    done.performClick();
                } catch (Exception error) { throw new RuntimeException(error); }
            });
            waitForIdleSync();
            String saved = preferences.getString("selection_com.oplus.aipaper", "");
            check(!saved.isEmpty() && saved.split("\n").length == snapshot[1] - 1,
                    "finishing the picker saves the selected range (" + saved.split("\n").length + " / "
                            + (snapshot[1] - 1) + ")");
            preferences.edit().remove("selection_com.oplus.aipaper").commit();
        } finally {
            onUi(() -> picker.finish());
            waitForIdleSync();
        }
    }

    /** Opens the picker on the live list just long enough to capture a review screenshot. */
    private void capturePickerSnapshot(String name) throws Exception {
        preferences.edit().remove("picker_expanded_com.oplus.aipaper").commit();
        Intent intent = new Intent().setClassName(getTargetContext(), "com.jy.notewatermark.PickerActivity")
                .putExtra("package", "com.oplus.aipaper")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        Activity picker = displayId < 0 ? startActivitySync(intent)
                : startActivitySync(intent, android.app.ActivityOptions.makeBasic()
                        .setLaunchDisplayId(displayId).toBundle());
        try {
            waitForIdleSync();
            boolean loaded = false;
            for (int attempt = 0; attempt < 80; attempt++) {
                final boolean[] state = { false, false };
                onUi(() -> {
                    try {
                        state[0] = (Boolean) field(picker, "loaded");
                        state[1] = (Boolean) field(picker, "failed");
                    } catch (Exception error) { throw new RuntimeException(error); }
                });
                if (state[0] || state[1]) { loaded = state[0]; break; }
                Thread.sleep(100);
            }
            if (!loaded) return;
            onUi(() -> {
                try {
                    relayout(picker.getWindow().getDecorView());
                    View row = recyclerRow(picker, 0);
                    if (row != null) row.performClick();
                } catch (Exception error) { throw new RuntimeException(error); }
            });
            Thread.sleep(800);
            waitForIdleSync();
            onUi(() -> {
                try {
                    View decor = picker.getWindow().getDecorView();
                    if (decor.getWidth() <= 0 || decor.getHeight() <= 0) {
                        relayout(decor);
                    }
                    Object ui = field(picker, "ui");
                    write(name, decor, (Integer) field(ui, "page"));
                } catch (Exception error) { throw new RuntimeException(error); }
            });
        } finally {
            onUi(() -> picker.finish());
            waitForIdleSync();
        }
    }

    private static int adapterCount(Activity picker) throws Exception {
        Object rv = field(picker, "list");
        Object adapter = rv.getClass().getMethod("getAdapter").invoke(rv);
        return adapter == null ? 0 : (Integer) adapter.getClass().getMethod("getItemCount").invoke(adapter);
    }

    private static View recyclerRow(Activity picker, int position) throws Exception {
        Object rv = field(picker, "list");
        Object holder = rv.getClass().getMethod("findViewHolderForAdapterPosition", int.class)
                .invoke(rv, position);
        return holder == null ? null : (View) holder.getClass().getField("itemView").get(holder);
    }

    private void launch() {
        Intent intent = new Intent().setClassName(getTargetContext(), "com.jy.notewatermark.ConfigActivity");
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        activity = displayId < 0 ? startActivitySync(intent)
                : startActivitySync(intent, android.app.ActivityOptions.makeBasic()
                        .setLaunchDisplayId(displayId).toBundle());
        waitForIdleSync();
    }

    private void close() { onUi(() -> activity.finish()); waitForIdleSync(); activity = null; }

    /** Runs a checked block on the main thread and rethrows its failure on the test thread. */
    private void onUi(Runnable block) {
        final Throwable[] failure = { null };
        runOnMainSync(() -> {
            try { block.run(); } catch (Throwable t) { failure[0] = t; }
        });
        Throwable t = failure[0];
        if (t instanceof RuntimeException) throw (RuntimeException) t;
        if (t instanceof Error) throw (Error) t;
        if (t != null) throw new RuntimeException(t);
    }

    private void restore() {
        if (original == null) return;
        SharedPreferences.Editor edit = preferences.edit().clear();
        for (Map.Entry<String, ?> entry : original.entrySet()) {
            Object value = entry.getValue();
            if (value instanceof String) edit.putString(entry.getKey(), (String) value);
            else if (value instanceof Boolean) edit.putBoolean(entry.getKey(), (Boolean) value);
            else if (value instanceof Long) edit.putLong(entry.getKey(), (Long) value);
            else if (value instanceof Integer) edit.putInt(entry.getKey(), (Integer) value);
            else if (value instanceof Float) edit.putFloat(entry.getKey(), (Float) value);
        }
        edit.commit();
        try {
            Class<?> bridge = Class.forName("com.jy.notewatermark.NotesBridge", true,
                    getTargetContext().getClassLoader());
            Class<?> apps = Class.forName("com.jy.notewatermark.NotesApp", true,
                    getTargetContext().getClassLoader());
            java.lang.reflect.Method sync = bridge.getDeclaredMethod("sync", android.content.Context.class, apps);
            sync.setAccessible(true);
            java.lang.reflect.Field all = apps.getDeclaredField("ALL");
            all.setAccessible(true);
            for (Object app : (Object[]) all.get(null))
                report.append("  restored settings synced to ").append(((String) field(app, "pkg")))
                        .append(": ").append(sync.invoke(null, getTargetContext(), app)).append('\n');
        } catch (Exception error) {
            throw new RuntimeException(error);
        }
    }

    /** Pins the module state so the review screenshots do not depend on what the phone answers. */
    private void capture(String name, int status, boolean checkSummary) {
        pin(status);
        settle();
        pin(status);
        settle();
        onUi(() -> relayout(activity.getWindow().getDecorView()));
        onUi(() -> {
            View content = view("content");
            check(content.getWidth() > 0 && content.getHeight() > 0, "measured " + name);
            Object ui = field(activity, "ui");
            for (Object row : rows()) {
                if (!(Boolean) field(row, "installed")) continue;
                View card = (View) field(row, "card");
                int bg = cardColor(card);
                if (status == STATUS_ACTIVE || status == STATUS_IDLE) {
                    check(bg == (Integer) field(ui, "card"), "a working module sits on the plain card surface");
                } else if (status == STATUS_SCOPE) {
                    check(bg == (Integer) field(ui, "tertiaryContainer"),
                            "a missing scope is flagged without the weight of an error");
                } else {
                    check(bg == (Integer) field(ui, "errorContainer"),
                            "a module that is not working turns its tile into an error container");
                }
                check(((View) field(row, "detail")).getVisibility() == View.VISIBLE,
                        "the status says what it means");
                check(((View) field(row, "loading")).getVisibility() == View.GONE,
                        "a settled status stops loading");
                check(((View) field(row, "card")).getHeight() >= dp(48), "status refresh target >= 48dp");
            }
            if (checkSummary) {
                check(text("statusSummary").getText().toString().contains("/"),
                        "the header summarises the two apps at a glance");
            }
            int densityScale = Math.round(activity.getResources().getDisplayMetrics().density);
            if (name.equals("light")) {
                check(content.getHeight() / densityScale <= 860,
                        "the common page is compact (" + (content.getHeight() / densityScale) + "dp)");
            }
            View viewport = activity.getWindow().getDecorView();
            write(name, viewport, (Integer) field(ui, "page"));
            write(name + "-page", (View) ((ViewGroup) view("scroll")).getChildAt(0), (Integer) field(ui, "page"));
            checkContrast(ui, "ink", "card");
            checkContrast(ui, "muted", "card");
            checkContrast(ui, "muted", "page");
            checkContrast(ui, "primary", "page");
            checkContrast(ui, "ink", "paper");
            checkContrast(ui, "muted", "paper");
            checkContrast(ui, "onPrimary", "primary");
            checkContrast(ui, "onPrimaryContainer", "primaryContainer");
            checkContrast(ui, "onSecondaryContainer", "secondaryContainer");
            checkContrast(ui, "onTertiary", "tertiary");
            checkContrast(ui, "onTertiaryContainer", "tertiaryContainer");
            checkContrast(ui, "onSurfaceInverse", "surfaceInverse");
            checkContrast(ui, "onError", "error");
            checkContrast(ui, "onErrorContainer", "errorContainer");
            for (View button : exportButtons())
                check(button.getHeight() >= dp(48), "export target >= 48dp");
            for (int i = 0; i < 3; i++)
                check(button(i).getHeight() >= dp(48), "mode target >= 48dp");
        });
    }

    private static void relayout(View root) {
        root.measure(View.MeasureSpec.makeMeasureSpec(root.getWidth(), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(root.getHeight(), View.MeasureSpec.EXACTLY));
        root.layout(root.getLeft(), root.getTop(), root.getRight(), root.getBottom());
    }

    private void pin(int status) {
        onUi(() -> {
            for (Object row : rows()) {
                set(row, "checking", true);
                set(row, "status", (Boolean) field(row, "installed") ? status : 4);
            }
            invoke(activity, "renderStatus");
        });
    }

    private void settle() {
        waitForIdleSync();
        try { Thread.sleep(650); } catch (InterruptedException ignored) { }
        waitForIdleSync();
    }

    private void write(String name, View source, int background) {
        if (source.getWidth() <= 0 || source.getHeight() <= 0) return;
        float scale = 600f / source.getWidth();
        Bitmap image = Bitmap.createBitmap(600, Math.round(source.getHeight() * scale), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(image);
        canvas.scale(scale, scale);
        canvas.drawColor(background);
        source.draw(canvas);
        try {
            File directory = new File(getTargetContext().getFilesDir(), "design-review");
            directory.mkdirs();
            try (FileOutputStream out = new FileOutputStream(new File(directory, name + ".png"))) {
                image.compress(Bitmap.CompressFormat.PNG, 100, out);
            }
        } catch (Exception error) {
            throw new RuntimeException(error);
        } finally {
            image.recycle();
        }
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    private int cardColor(View view) {
        try {
            Object fill = invokeResult(view.getBackground(), "getFillColor");
            return (Integer) invokeResult(fill, "getDefaultColor");
        } catch (Exception error) {
            throw new RuntimeException(error);
        }
    }

    private void checkContrast(Object ui, String foreground, String background) {
        double a = luminance((Integer) field(ui, foreground));
        double b = luminance((Integer) field(ui, background));
        double ratio = (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
        check(ratio >= 4.5, foreground + "/" + background + " text contrast >= 4.5:1");
    }

    private static double luminance(int color) {
        double result = 0;
        double[] weights = {0.2126, 0.7152, 0.0722};
        for (int i = 0; i < 3; i++) {
            double channel = ((color >> (16 - i * 8)) & 255) / 255.0;
            channel = channel <= 0.04045 ? channel / 12.92 : Math.pow((channel + 0.055) / 1.055, 2.4);
            result += channel * weights[i];
        }
        return result;
    }

    private void checkTextBounds(View view) {
        if (view.getVisibility() != View.VISIBLE) return;
        if (view instanceof TextView && !(view instanceof EditText)) {
            TextView text = (TextView) view;
            if (text.getLayout() != null) {
                check(text.getLayout().getHeight() <= text.getHeight() - text.getCompoundPaddingTop() - text.getCompoundPaddingBottom(),
                        "no vertical clipping: " + text.getText());
                for (int line = 0; line < text.getLayout().getLineCount(); line++)
                    check(text.getLayout().getEllipsisCount(line) == 0, "no truncated labels: " + text.getText());
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) checkTextBounds(group.getChildAt(i));
        }
    }

    private View view(String name) { return (View) field(activity, name); }
    private Object[] rows() { return (Object[]) field(activity, "rows"); }
    private View exportButton(int index) { return (View) Array.get(field(activity, "exportButtons"), index); }
    private View pickButton(int index) { return (View) Array.get(field(activity, "pickButtons"), index); }
    private View[] exportButtons() {
        Object[] buttons = (Object[]) field(activity, "exportButtons");
        java.util.List<View> shown = new java.util.ArrayList<>();
        for (Object button : buttons) if (((View) button).getVisibility() == View.VISIBLE) shown.add((View) button);
        check(!shown.isEmpty(), "an export button is shown for an installed app");
        return shown.toArray(new View[0]);
    }
    private Object app(String name) {
        try {
            java.lang.reflect.Field field = Class.forName("com.jy.notewatermark.NotesApp", true,
                    getTargetContext().getClassLoader()).getDeclaredField(name);
            field.setAccessible(true);
            return field.get(null);
        } catch (Exception error) { throw new RuntimeException(error); }
    }
    private TextView text(String name) { return (TextView) view(name); }
    private EditText edit() { return (EditText) view("watermarkInput"); }
    private int mode() { return (Integer) field(activity, "mode"); }
    private View button(int index) { return (View) Array.get(field(activity, "modeItems"), index); }
    private CharSequence helper() {
        Object layout = field(activity, "inputLayout");
        try { return (CharSequence) layout.getClass().getMethod("getHelperText").invoke(layout); }
        catch (Exception failure) { throw new RuntimeException(failure); }
    }
    private CharSequence error() {
        Object layout = field(activity, "inputLayout");
        try { return (CharSequence) layout.getClass().getMethod("getError").invoke(layout); }
        catch (Exception failure) { throw new RuntimeException(failure); }
    }
    private void flush() { invoke(activity, "flush"); }
    private String idName(View v) {
        try { return v.getResources().getResourceEntryName(v.getId()); }
        catch (Exception e) { return "view"; }
    }

    /** Exported pages must show their pictures from the archive, not from the Notes app. */
    private void checkExportLinks() throws Exception {
        Class<?> exporter = Class.forName("com.jy.notewatermark.NoteExporter", true,
                getTargetContext().getClassLoader());
        java.lang.reflect.Method id = exporter.getDeclaredMethod("attachmentId", String.class);
        id.setAccessible(true);
        check("2a57-cb8e".equals(id.invoke(null, "2a57-cb8e_thumb.png")), "thumbnail maps to its attachment id");
        check("f3eb".equals(id.invoke(null, "f3eb.paint")), "a drawing maps to its attachment id");
        java.lang.reflect.Method link = exporter.getDeclaredMethod("linkAttachments",
                String.class, String.class, Map.class);
        link.setAccessible(true);
        Map<String, String> files = new java.util.HashMap<>();
        files.put("2a57-cb8e", "2a57-cb8e_thumb.png");
        String html = "<img src=\"2a57-cb8e\" width=\"1\"/><img src=\"gone\"><a src=\"2a57-cb8e\">";
        String linked = (String) link.invoke(null, html, "001_今天 灵感_附件/", files);
        check(linked.contains("src=\"001_%E4%BB%8A%E5%A4%A9%20%E7%81%B5%E6%84%9F_%E9%99%84%E4%BB%B6/2a57-cb8e_thumb.png\""),
                "a picture points at its copy beside the page");
        check(linked.contains("<img src=\"gone\">"), "an unknown picture is left as it was");
        check(linked.endsWith("<a src=\"2a57-cb8e\">"), "only img sources are rewritten");
    }

    private void checkShareAdapt() throws Exception {
        Class<?> adapt = Class.forName("com.jy.notewatermark.ShareAdapt", true,
                getTargetContext().getClassLoader());
        java.lang.reflect.Method inspect = adapt.getDeclaredMethod("inspect", Class.class);
        inspect.setAccessible(true);
        Object target = inspect.invoke(null, ShareFixture.class);
        check(target != null, "share method signatures are recognized");
        java.lang.reflect.Field logo = target.getClass().getDeclaredField("logo");
        logo.setAccessible(true);
        check(logo.get(target) != null, "logo hook is independently available");
        check(inspect.invoke(null, UnrelatedFixture.class) == null,
                "unrelated methods are not hooked by a fuzzy name match");
        java.lang.reflect.Method resolve = adapt.getDeclaredMethod("resolve", Object.class);
        resolve.setAccessible(true);
        ShareFixture fixture = new ShareFixture();
        fixture.mLogoLinearLayout = new LinearLayout(getTargetContext());
        fixture.mWaterMark = new TextView(getTargetContext());
        Object views = resolve.invoke(null, fixture);
        java.lang.reflect.Field row = views.getClass().getDeclaredField("row");
        row.setAccessible(true);
        check(row.get(views) == fixture.mLogoLinearLayout,
                "reflection still resolves the verified share footer");
    }

    private void checkPaperShare() throws Exception {
        ClassLoader loader = getTargetContext().getClassLoader();
        Class<?> adapt = Class.forName("com.jy.notewatermark.ShareAdapt", true, loader);
        java.lang.reflect.Method own = adapt.getDeclaredMethod("paintsOwnFooter", Object.class);
        own.setAccessible(true);
        SimpleFixture simple = new SimpleFixture();
        check((Boolean) own.invoke(null, simple), "the simple style is recognized as painting its own footer");
        simple.mCurrentShareStyle = Style.CLASSIC;
        check(!(Boolean) own.invoke(null, simple), "the other styles keep using the legacy footer");
        check(!(Boolean) own.invoke(null, new ShareFixture()), "the older app has no such style");
        check(!(Boolean) own.invoke(null, (Object) null), "nothing is not a style");

        Class<?> config = Class.forName("com.jy.notewatermark.FooterConfig", true, loader);
        java.lang.reflect.Constructor<?> make = config.getDeclaredConstructor(String.class, boolean.class);
        make.setAccessible(true);
        Class<?> paper = Class.forName("com.jy.notewatermark.PaperShare", true, loader);
        java.lang.reflect.Method script = paper.getDeclaredMethod("script", config);
        script.setAccessible(true);
        String hidden = (String) script.invoke(null, make.newInstance("", false));
        String blank = (String) script.invoke(null, make.newInstance("", true));
        String custom = (String) script.invoke(null, make.newInstance("a\"</script>'b", true));
        check(hidden.contains("mode:\"hidden\"") && blank.contains("mode:\"blank\"")
                && custom.contains("mode:\"custom\""), "the page is told which of the three outcomes to show");
        check(custom.contains("a\\\"<\\/script>'b"), "a custom line is escaped into the script, not spliced");
        check(hidden.contains("--share-watermark-height:0px"), "hiding also gives back the room the footer reserved");
        check(blank.contains("visibility:hidden") && !blank.contains("--share-watermark-height:0px"),
                "blank keeps the room");
    }

    private static final String PAGE = "{\"releases\":["
            + "{\"tagName\":\"99-9.9.9\",\"isPrerelease\":true,\"releaseAssets\":[{\"name\":\"a.apk\","
            + "\"downloadUrl\":\"https://x/a.apk\",\"size\":1}]},"
            + "{\"tagName\":\"98-9.8.0\",\"isDraft\":true,\"releaseAssets\":[{\"name\":\"a.apk\","
            + "\"downloadUrl\":\"https://x/a.apk\",\"size\":1}]},"
            + "{\"tagName\":\"30-4.9.0\",\"publishedAt\":\"2026-10-20T03:00:00Z\","
            + "\"descriptionHTML\":\"<h2>4.9.0 · 素笺</h2><h3>新增：一键更新</h3><p>说明</p>"
            + "<h3>修复：导出偶尔中断</h3><h3>其他</h3><ul><li>零件</li></ul>\","
            + "\"releaseAssets\":[{\"name\":\"NoteWatermark.apk\",\"size\":5600000,"
            + "\"downloadUrl\":\"https://assets.lsposed.org/a.apk?sign=1\","
            + "\"originalDownloadUrl\":\"https://github.com/a.apk\"}]},"
            + "{\"tagName\":\"19-4.2.0\",\"releaseAssets\":[{\"name\":\"NoteWatermark.apk\","
            + "\"downloadUrl\":\"https://x/b.apk\",\"size\":5}]},"
            + "{\"tagName\":\"31-5.0.0\",\"releaseAssets\":[{\"name\":\"notes.txt\","
            + "\"downloadUrl\":\"https://x/n.txt\",\"size\":5}]},"
            + "{\"tagName\":\"32-5.1.0\",\"releaseAssets\":[{\"name\":\"NoteWatermark.apk\","
            + "\"downloadUrl\":\"http://plain/a.apk\",\"size\":5}]}]}";

    private static final String MIRROR = "{\"package\":\"com.jy.notewatermark\","
            + "\"tag\":\"23-5.1.0\",\"versionName\":\"5.1.0\",\"versionCode\":23,\"size\":5600000,"
            + "\"sha256\":\"0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef\","
            + "\"url\":\"https://120.26.241.127/note-watermark/NoteWatermark-5.1.0.apk\","
            + "\"fallbackUrl\":\"https://github.com/araea/note-watermark/releases/download/23-5.1.0/NoteWatermark.apk\","
            + "\"page\":\"https://120.26.241.127/note-watermark/\","
            + "\"publishedAt\":\"2026-12-28T01:00:00Z\","
            + "\"notes\":\"## 5.1.0 · 素笺\\n\\n### 新增：国内镜像\\n\\n- **快**：一次点按\\n\"}";

    private Object release;

    private void checkRelease() throws Exception {
        Class<?> type = Class.forName("com.jy.notewatermark.Release", true, getTargetContext().getClassLoader());
        java.lang.reflect.Method parse = type.getDeclaredMethod("parse", String.class);
        parse.setAccessible(true);
        release = parse.invoke(null, PAGE);
        check(release != null && (Long) field(release, "code") == 30L,
                "the newest stable release with an APK is offered; drafts, pre-releases, other files and plain http are not");
        check("4.9.0".equals(field(release, "version")), "the version name comes from the tag");
        check("https://assets.lsposed.org/a.apk?sign=1".equals(field(release, "url"))
                && "https://github.com/a.apk".equals(field(release, "fallback")),
                "the repository's mirror is tried first, GitHub second");
        check((Long) field(release, "published") == 1792465200000L, "the publish time is read as UTC");
        java.lang.reflect.Method summary = type.getDeclaredMethod("summary");
        summary.setAccessible(true);
        check("新增：一键更新 · 修复：导出偶尔中断".equals(summary.invoke(release)),
                "the summary keeps the headings that say what changed");
        java.lang.reflect.Method body = type.getDeclaredMethod("body");
        body.setAccessible(true);
        check(((String) body.invoke(release)).startsWith("<h3>新增"), "the sheet drops the notes' own title");
        java.lang.reflect.Method json = type.getDeclaredMethod("toJson");
        java.lang.reflect.Method back = type.getDeclaredMethod("fromJson", String.class);
        json.setAccessible(true);
        back.setAccessible(true);
        Object again = back.invoke(null, json.invoke(release));
        check(again != null && field(again, "url").equals(field(release, "url"))
                && field(again, "notes").equals(field(release, "notes")), "a saved release reads back the same");

        java.lang.reflect.Method github = type.getDeclaredMethod("parseGitHub", String.class);
        github.setAccessible(true);
        Object fromGitHub = github.invoke(null, "{\"tag_name\":\"30-4.9.0\",\"body\":\"## 4.9.0 · 素笺\\n\\n"
                + "### 新增：一键更新\\n\\n- **快**：`一次` 点按\\n- 二\\n\\n收尾 <b>\",\"assets\":[{\"name\":"
                + "\"NoteWatermark.apk\",\"size\":9,\"browser_download_url\":\"https://github.com/a.apk\","
                + "\"digest\":\"sha256:0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef\"}]}");
        check(fromGitHub != null && (Long) field(fromGitHub, "code") == 30L, "GitHub's latest release is read too");
        String notes = (String) field(fromGitHub, "notes");
        check(notes.contains("<h3>新增：一键更新</h3>") && notes.contains("<li><strong>快</strong>：<code>一次</code> 点按</li>")
                && notes.contains("</ul>\n<p>收尾 &lt;b&gt;</p>"), "its Markdown notes become the same HTML, escaped");
        check("新增：一键更新".equals(summary.invoke(fromGitHub)), "and sum up the same way");

        java.lang.reflect.Method mirror = type.getDeclaredMethod("parseMirror", String.class);
        mirror.setAccessible(true);
        Object domestic = mirror.invoke(null, MIRROR);
        check(domestic != null && (Long) field(domestic, "code") == 23L
                && "5.1.0".equals(field(domestic, "version")), "the domestic mirror manifest is read");
        check("https://120.26.241.127/note-watermark/NoteWatermark-5.1.0.apk".equals(field(domestic, "url"))
                && ((String) field(domestic, "fallback")).contains("github.com/araea/note-watermark"),
                "the mirror supplies both the domestic APK and a fallback");
        check(((String) field(domestic, "sha256")).startsWith("0123456789"), "the mirror's digest is kept");
        check("新增：国内镜像".equals(summary.invoke(domestic)), "the mirror's Markdown notes sum up like the rest");
        check(((String) field(domestic, "page")).equals("https://120.26.241.127/note-watermark/"),
                "the release page points at the domestic landing page");
        Object mirrorAgain = back.invoke(null, json.invoke(domestic));
        check(field(mirrorAgain, "sha256").equals(field(domestic, "sha256")),
                "the mirror digest survives the release cache");
        check(mirror.invoke(null, MIRROR.replace("com.jy.notewatermark", "com.example.other")) == null,
                "a manifest for another package is ignored");
        check(mirror.invoke(null, MIRROR.replace("https://120.26.241.127", "http://120.26.241.127")) == null,
                "a plain-http manifest is ignored");
        check(mirror.invoke(null, MIRROR.replace("\"versionCode\":23", "\"versionCode\":24")) == null,
                "a manifest whose tag and code disagree is ignored");
    }

    /** Shows the update card in a given state, detached from the real checks. */
    private void pinUpdate(int phase, long done, String failure) {
        onUi(() -> {
            try {
                ClassLoader loader = getTargetContext().getClassLoader();
                Object updater = field(activity, "updater");
                Class<?> listener = Class.forName("com.jy.notewatermark.Updater$Listener", true, loader);
                java.lang.reflect.Method unlisten = updater.getClass().getDeclaredMethod("unlisten", listener);
                unlisten.setAccessible(true);
                unlisten.invoke(updater, field(activity, "updateListener"));
                Class<?> state = Class.forName("com.jy.notewatermark.Updater$State", true, loader);
                java.lang.reflect.Constructor<?> make = state.getDeclaredConstructor(release.getClass(), boolean.class,
                        boolean.class, long.class, String.class, int.class, long.class, long.class, String.class,
                        String.class, Intent.class);
                make.setAccessible(true);
                set(activity, "update", make.newInstance(release, true, false, System.currentTimeMillis(), "",
                        phase, done, 5_600_000L, failure, "", null));
                invoke(activity, "renderUpdate");
            } catch (Exception error) {
                throw new RuntimeException(error);
            }
        });
    }

    public enum Style { SIMPLE, CLASSIC }

    public static final class SimpleFixture {
        Style mCurrentShareStyle = Style.SIMPLE;
    }

    public static final class ShareFixture {
        public View mLogoLinearLayout;
        public View mWaterMark;
        public void setLogo() { }
        public void createImageFile(int width, int height, int quality) { }
    }

    public static final class UnrelatedFixture {
        public void saveImage(String path) { }
    }

    private void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        report.append("  ok ").append(message).append('\n');
    }
    private static Object field(Object target, String name) {
        try { Field field = target.getClass().getDeclaredField(name); field.setAccessible(true); return field.get(target); }
        catch (Exception error) { throw new RuntimeException(error); }
    }
    private static void invoke(Object target, String name) {
        try { java.lang.reflect.Method method = target.getClass().getDeclaredMethod(name); method.setAccessible(true); method.invoke(target); }
        catch (Exception error) { throw new RuntimeException(error); }
    }
    private static Object invokeResult(Object target, String name) {
        try { return target.getClass().getMethod(name).invoke(target); }
        catch (Exception error) { throw new RuntimeException(error); }
    }
    private static void set(Object target, String name, Object value) {
        try { Field field = target.getClass().getDeclaredField(name); field.setAccessible(true); field.set(target, value); }
        catch (Exception error) { throw new RuntimeException(error); }
    }
}
