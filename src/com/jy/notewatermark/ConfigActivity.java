package com.jy.notewatermark;

import android.Manifest;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.view.animation.LinearInterpolator;
import android.app.Activity;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.ShapeDrawable;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.Html;
import android.text.InputFilter;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.format.Formatter;
import android.text.method.LinkMovementMethod;
import android.text.style.BulletSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.text.style.TextAppearanceSpan;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import androidx.core.widget.NestedScrollView;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.loadingindicator.LoadingIndicator;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.google.android.material.shape.MaterialShapeDrawable;
import com.google.android.material.shape.MaterialShapes;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import java.lang.ref.WeakReference;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * One screen for the one setting this module owns, plus export and updates.
 *
 * The page is a compact paper dashboard: two status tiles, the share preview with a
 * connected M3E toggle group, the export card and the update card. Cards are flat with
 * a hairline ring instead of elevation; every transition is scoped to the card that
 * changed. Choices apply as they are made, so there is no draft state, no save bar and
 * no "are you sure" on the way out.
 */
public final class ConfigActivity extends Activity {
    /** Set by the update notification's button: start updating as soon as the screen is up. */
    static final String EXTRA_UPDATE = "update";
    private static final String MARKET_PAGE = "https://modules.lsposed.org/module/com.jy.notewatermark/";
    /** Screens started and not yet stopped; the daily job keeps quiet while one is on show. */
    private static int started;

    static boolean visible() { return started > 0; }

    /** The three states {@link Main} can put the share footer in. */
    private static final int MODE_HIDDEN = 0, MODE_BLANK = 1, MODE_CUSTOM = 2;

    private static final int STATUS_CHECKING = 0, STATUS_ACTIVE = NotesBridge.ACTIVE,
            STATUS_STALE = NotesBridge.STALE, STATUS_INACTIVE = NotesBridge.INACTIVE,
            STATUS_MISSING = NotesBridge.MISSING, STATUS_IDLE = NotesBridge.IDLE,
            STATUS_SCOPE = NotesBridge.NEEDS_SCOPE;

    /** One queue for every hand-off to the framework, so a later setting never lands before an earlier one. */
    private static final ExecutorService BRIDGE = Executors.newSingleThreadExecutor(named("note-watermark-bridge"));
    /** Status checks run in parallel and never block the framework hand-off queue. */
    private static final ExecutorService PROBE = Executors.newFixedThreadPool(2, named("note-watermark-probe"));

    private static ThreadFactory named(final String name) {
        return new ThreadFactory() {
            @Override public Thread newThread(Runnable run) {
                Thread thread = new Thread(run, name);
                thread.setDaemon(true);
                return thread;
            }
        };
    }

    /** Long enough that typing is not saved letter by letter, short enough to feel immediate. */
    private static final long SAVE_DELAY_MS = 320L;

    private MaterialStyle ui;
    private SharedPreferences prefs;

    private ScrollView scroll;
    private LinearLayout content, headerRow, headerText, statusGroup, shareCard, previewCard, previewFooter, inputItem, exportBlock, exportItem;
    private LinearLayout updateGroup, autoText;
    private View updateItem, updateCard, versionCard, backupRow, previewDivider, exportProgressRow;
    private LinearLayout autoCard;
    private MaterialButtonToggleGroup modeGroup;
    private MaterialButton[] modeItems;
    private ImageView brandMark, exportPrivacyIcon, backupIcon;
    private Drawable summaryGood, summaryAttention, summaryNone;
    private Drawable exportFailure, updateFailure;
    private Drawable badgeNew, badgeLatest, badgeStale;
    private final int[] selectedCounts = new int[2];
    private String appVersion = "";
    private boolean headerStacked, statusStacked;
    private TextView brandTitle, statusSummary, statusEmpty, previewLabel, previewNote, sampleTitle, sampleBody, previewWatermark,
            modeDetail, exportTitle, exportBody, exportPrivacy, exportStatus, updateTitle,
            updateDetail, updateMeta, updateStatus, versionTitle, versionDetail, autoTitle, autoDetail,
            updateSource;
    private TextInputLayout inputLayout;
    private TextInputEditText watermarkInput;
    private MaterialButton[] exportButtons;
    private MaterialButton[] pickButtons;
    private MaterialButton cancelExport, updateAction, updateNotes;
    private LinearProgressIndicator exportProgress, updateProgress;
    private BottomSheetDialog backupSheet;
    /** One per app, in {@link NotesApp#ALL} order; only the installed ones are shown. */
    private StatusRow[] rows;

    private Updater updater;
    private Updater.State update;
    private ImageView updateIcon, versionIcon, versionAction;
    private LoadingIndicator versionLoading;
    private MaterialSwitch autoSwitch;
    private BottomSheetDialog sheet;
    /** The confirmation screen already started, so a repeated snapshot does not open it twice. */
    private Intent confirmShown;
    private ObjectAnimator versionSpin;
    private final Updater.Listener updateListener = this::updated;

    private boolean resumed;
    private int mode = MODE_BLANK;
    private ExportJob exportJob;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable persist = this::persist;
    /** The framework's binder can arrive after the screen is up: hand it the settings and look again. */
    private final Remote.Listener remoteListener = () -> main.post(() -> {
        if (isFinishing() || isDestroyed()) return;
        publish();
        checkModule(false);
    });

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ui = new MaterialStyle(this);
        ui.applyWindow();
        prefs = getSharedPreferences(ConfigContract.PREFS, 0);
        appVersion = loadVersionName();
        updater = Updater.get(this);
        update = updater.state();
        Remote.listen(remoteListener);
        Remote.init();
        setContentView(R.layout.activity_config);
        bind();
        paint();

        exportJob = (ExportJob) getLastNonConfigurationInstance();
        if (exportJob == null) exportJob = new ExportJob(getApplicationContext());
        if (state != null && !exportJob.running) {
            exportJob.message = state.getBoolean("exportRunning")
                    ? getString(R.string.export_interrupted)
                    : state.getString("exportMessage", exportJob.message);
            exportJob.failed = state.getBoolean("exportFailed");
            exportJob.backup = state.getBoolean("exportBackup");
            exportJob.app = NotesApp.forPackage(state.getString("exportApp", ""));
        }
        exportJob.activity = new WeakReference<>(this);

        String saved = prefs.getString(ConfigContract.KEY_WATERMARK_TEXT, "");
        boolean keepBlank = prefs.getBoolean(ConfigContract.KEY_KEEP_BLANK_SPACE, true);
        int legacyMode = !saved.isEmpty() ? MODE_CUSTOM : keepBlank ? MODE_BLANK : MODE_HIDDEN;
        int selectedMode = prefs.getInt(ConfigContract.KEY_SELECTED_MODE, legacyMode);
        mode = state != null ? state.getInt("mode", legacyMode)
                : selectedMode >= MODE_HIDDEN && selectedMode <= MODE_CUSTOM ? selectedMode : legacyMode;
        String lastCustom = prefs.getString(ConfigContract.KEY_LAST_CUSTOM_TEXT, "");
        watermarkInput.setText(state != null ? state.getString("draft", "")
                : !saved.isEmpty() ? saved : mode == MODE_CUSTOM ? "" : lastCustom);
        watermarkInput.setSelection(watermarkInput.length());

        modeGroup.check(modeItems[mode].getId());
        modeGroup.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked) return;
            int choice = checkedId == modeItems[MODE_HIDDEN].getId() ? MODE_HIDDEN
                    : checkedId == modeItems[MODE_BLANK].getId() ? MODE_BLANK : MODE_CUSTOM;
            if (choice != mode) choose(choice);
        });
        watermarkInput.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                render(false);
                save();
            }
            public void afterTextChanged(Editable text) {}
        });
        watermarkInput.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_DONE) return false;
            flush();
            hideKeyboard();
            return true;
        });
        for (StatusRow row : rows) {
            row.card.setOnClickListener(v -> {
                if (row.status == STATUS_SCOPE) requestScope(row); else check(row, true);
            });
        }
        for (int i = 0; i < exportButtons.length; i++) {
            final NotesApp app = NotesApp.ALL[i];
            exportButtons[i].setOnClickListener(v -> startExport(app, false));
            pickButtons[i].setOnClickListener(v -> openPicker(app));
        }
        cancelExport.setOnClickListener(v -> cancelExport());
        backupRow.setOnClickListener(v -> showBackup());
        versionCard.setOnClickListener(v -> updater.check(true));
        autoCard.setOnClickListener(v -> {
            updater.setAuto(!updater.auto());
            ui.haptic(autoCard);
            updater.check(false);
            renderUpdate();
        });
        updateAction.setOnClickListener(v -> act());
        updateNotes.setOnClickListener(v -> showNotes());

        refreshSelectionCounts();
        render(false);
        renderExport();
        renderStatus();
        renderUpdate();
        manifestText();
        checkModule(false);
        if (state != null) scroll.post(() -> scroll.scrollTo(0, state.getInt("scroll")));

        // Hand the framework the saved settings before any status check, so a cold process
        // already has the right footer waiting the first time Notes starts.
        BRIDGE.execute(this::publish);
        updater.listen(updateListener);
        UpdateJob.schedule(this, updater.auto());
        // The screen says it all from here; the notification has done its job.
        UpdateJob.clear(this);
        updater.check(false);
        if (state == null) follow(getIntent());
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        follow(intent);
    }

    /** The notification's 「立即更新」: the user has already decided. */
    private void follow(Intent intent) {
        if (intent == null || !intent.getBooleanExtra(EXTRA_UPDATE, false)) return;
        intent.removeExtra(EXTRA_UPDATE);
        UpdateJob.clear(this);
        updater.update();
    }

    private void bind() {
        scroll = findViewById(R.id.scroll);
        content = findViewById(R.id.content);
        headerRow = findViewById(R.id.headerRow);
        headerText = findViewById(R.id.headerText);
        brandTitle = findViewById(R.id.brandTitle);
        statusGroup = findViewById(R.id.statusGroup);
        statusSummary = findViewById(R.id.statusSummary);
        statusEmpty = findViewById(R.id.statusEmpty);
        rows = new StatusRow[] {
            new StatusRow(NotesApp.PAPER, findViewById(R.id.statusPaper)),
            new StatusRow(NotesApp.NOTES, findViewById(R.id.statusNotes)),
        };
        shareCard = findViewById(R.id.shareCard);
        previewCard = findViewById(R.id.previewCard);
        previewFooter = findViewById(R.id.previewFooter);
        previewDivider = findViewById(R.id.previewDivider);
        previewWatermark = findViewById(R.id.previewWatermark);
        previewLabel = findViewById(R.id.previewLabel);
        previewNote = findViewById(R.id.previewNote);
        sampleTitle = findViewById(R.id.sampleTitle);
        sampleBody = findViewById(R.id.sampleBody);
        modeGroup = findViewById(R.id.modeGroup);
        modeDetail = findViewById(R.id.modeDetail);
        modeItems = new MaterialButton[] {
            findViewById(R.id.modeHidden), findViewById(R.id.modeBlank), findViewById(R.id.modeCustom),
        };
        for (int i = 0; i < modeItems.length; i++) {
            if (modeItems[i] instanceof ChoiceButton) ((ChoiceButton) modeItems[i]).setPosition(i);
        }
        inputItem = findViewById(R.id.inputItem);
        inputLayout = findViewById(R.id.inputLayout);
        watermarkInput = findViewById(R.id.watermarkInput);
        exportBlock = findViewById(R.id.exportBlock);
        exportItem = findViewById(R.id.exportItem);
        exportTitle = findViewById(R.id.exportTitle);
        exportBody = findViewById(R.id.exportBody);
        exportPrivacy = findViewById(R.id.exportPrivacy);
        exportPrivacyIcon = findViewById(R.id.exportPrivacyIcon);
        exportProgressRow = findViewById(R.id.exportProgressRow);
        exportProgress = findViewById(R.id.exportProgress);
        exportStatus = findViewById(R.id.exportStatus);
        backupRow = findViewById(R.id.backupRow);
        backupIcon = findViewById(R.id.backupIcon);
        exportButtons = new MaterialButton[] {
            findViewById(R.id.exportPaper), findViewById(R.id.exportNotes),
        };
        pickButtons = new MaterialButton[] {
            findViewById(R.id.pickPaper), findViewById(R.id.pickNotes),
        };
        cancelExport = findViewById(R.id.cancelExport);
        updateItem = findViewById(R.id.updateItem);
        updateCard = findViewById(R.id.updateCard);
        updateIcon = findViewById(R.id.updateIcon);
        updateTitle = findViewById(R.id.updateTitle);
        updateDetail = findViewById(R.id.updateDetail);
        updateMeta = findViewById(R.id.updateMeta);
        updateProgress = findViewById(R.id.updateProgress);
        updateStatus = findViewById(R.id.updateStatus);
        updateAction = findViewById(R.id.updateAction);
        updateNotes = findViewById(R.id.updateNotes);
        updateGroup = findViewById(R.id.updateGroup);
        versionCard = findViewById(R.id.versionCard);
        versionIcon = findViewById(R.id.versionIcon);
        versionAction = findViewById(R.id.versionAction);
        versionLoading = findViewById(R.id.versionLoading);
        versionTitle = findViewById(R.id.versionTitle);
        versionDetail = findViewById(R.id.versionDetail);
        autoCard = findViewById(R.id.autoCard);
        autoText = findViewById(R.id.autoText);
        autoSwitch = findViewById(R.id.autoSwitch);
        autoTitle = findViewById(R.id.autoTitle);
        autoDetail = findViewById(R.id.autoDetail);
        updateSource = findViewById(R.id.updateSource);
        brandMark = findViewById(R.id.brandMark);
    }

    /** Everything a token cannot express in XML: tinted shapes, limits, accessibility roles. */
    private void paint() {
        // The brand mark is one self-clipped artwork; no runtime shape or shadow needed.
        brandMark.setBackground(null);
        brandMark.setClipToOutline(false);
        previewCard.setBackground(ui.shape(ui.paper, R.style.Shape_Sujian_Paper));
        previewDivider.setBackgroundColor(ui.outlineVariant);
        shareCard.setBackground(ui.ring(ui.card, R.style.Shape_Sujian_Card));
        exportItem.setBackground(ui.ring(ui.card, R.style.Shape_Sujian_Card));
        updateGroup.setBackground(ui.ring(ui.card, R.style.Shape_Sujian_Card));
        exportPrivacyIcon.setImageTintList(ColorStateList.valueOf(ui.muted));
        watermarkInput.setFilters(new InputFilter[] { new InputFilter.LengthFilter(80) });
        inputLayout.setEndIconTintList(ColorStateList.valueOf(ui.muted));
        inputLayout.setEndIconOnClickListener(v -> clearWithUndo());
        heading(findViewById(R.id.shareSection));
        heading(findViewById(R.id.exportSection));
        heading(findViewById(R.id.updateSection));

        // Shapes that are swapped on state changes are built once, not on every render.
        summaryGood = ui.shape(ui.primaryContainer, R.style.Shape_Sujian_Pill);
        summaryAttention = ui.shape(ui.errorContainer, R.style.Shape_Sujian_Pill);
        summaryNone = ui.shape(ui.errorContainer, R.style.Shape_Sujian_Pill);
        exportFailure = ui.shape(ui.errorContainer, R.style.Shape_Sujian_Notice);
        updateFailure = ui.shape(ui.errorContainer, R.style.Shape_Sujian_Notice);
        badgeNew = ui.badge(MaterialShapes.SOFT_BURST, ui.primary);
        badgeLatest = ui.badge(MaterialShapes.COOKIE_9, ui.primaryContainer);
        badgeStale = ui.badge(MaterialShapes.COOKIE_9, ui.secondaryContainer);
        statusEmpty.setBackground(ui.shape(ui.errorContainer, R.style.Shape_Sujian_Notice));
        statusEmpty.setTextColor(ui.onErrorContainer);
        statusEmpty.setPadding(ui.dimen(R.dimen.space_md), ui.dimen(R.dimen.space_md),
                ui.dimen(R.dimen.space_md), ui.dimen(R.dimen.space_md));
        backupIcon.setBackground(ui.shape(ui.primaryContainer, R.style.Shape_Sujian_Notice));
        backupIcon.setClipToOutline(true);
        backupIcon.setImageTintList(ColorStateList.valueOf(ui.onPrimaryContainer));
        for (MaterialButton pick : pickButtons) {
            pick.setIconTint(ColorStateList.valueOf(ui.onSecondaryContainer));
        }

        // The update banner is not a list row: its own container and accent button carry it.
        updateCard.setBackground(ui.shape(ui.primaryContainer, R.style.Shape_Sujian_Card));
        updateIcon.setBackground(ui.badge(MaterialShapes.SOFT_BURST, ui.primary));
        updateIcon.setImageTintList(ColorStateList.valueOf(ui.onPrimary));
        for (TextView text : new TextView[] { updateTitle, updateDetail, updateMeta }) {
            text.setTextColor(ui.onPrimaryContainer);
        }
        updateNotes.setTextColor(ui.onPrimaryContainer);
        updateProgress.setIndicatorColor(ui.primary);
        updateProgress.setTrackColor(ColorUtils.setAlphaComponent(ui.onPrimaryContainer, 0x24));
        versionTitle.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        ((View) versionTitle.getParent()).setImportantForAccessibility(
                View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        versionCard.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        autoText.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        autoCard.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(Switch.class.getName());
                info.setCheckable(true);
                info.setChecked(updater.auto());
            }
        });
        statusSummary.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);

        // The toggle buttons already report as radio buttons and mark their place; only the
        // large-text fallback and the two-line label need to be restored after the group's
        // own single-line setup.
        ColorStateList checkTint = ColorStateList.valueOf(ui.onSurfaceInverse);
        for (int i = 0; i < modeItems.length; i++) {
            modeItems[i].setSingleLine(false);
            modeItems[i].setMaxLines(2);
            modeItems[i].setEllipsize(null);
            modeItems[i].setAllCaps(false);
            modeItems[i].setIconTint(checkTint);
        }

        // The preview is one summary node; its sample text is not read out line by line.
        previewCard.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        previewCard.setFocusable(true);
        previewWatermark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        previewFooter.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        sampleTitle.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        sampleBody.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        previewLabel.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        previewNote.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        for (StatusRow row : rows) {
            row.text.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            row.card.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        }
        exportStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);

        scroll.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int width = Math.min(v.getWidth(), ui.dimen(R.dimen.content_max_width));
            if (width > 0 && content.getLayoutParams().width != width) {
                content.getLayoutParams().width = width;
                content.requestLayout();
            }
        });
    }

    /** Large text on a narrow screen stacks the three choices instead of squeezing them. */
    private void adaptToggleLayout() {
        float fontScale = getResources().getConfiguration().fontScale;
        int width = getResources().getDisplayMetrics().widthPixels;
        float widthDp = width / getResources().getDisplayMetrics().density;
        boolean stacked = modeGroup.getOrientation() == LinearLayout.VERTICAL;
        boolean wantStacked = fontScale >= 1.5f && widthDp < 420f;
        if (stacked == wantStacked) return;
        modeGroup.setOrientation(wantStacked ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        for (int i = 0; i < modeItems.length; i++) {
            LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) modeItems[i].getLayoutParams();
            params.width = wantStacked ? ViewGroup.LayoutParams.MATCH_PARENT : 0;
            params.weight = wantStacked ? 0 : 1;
            params.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            if (wantStacked && i > 0) params.topMargin = ui.dimen(R.dimen.space_xxs);
            else params.topMargin = 0;
            modeItems[i].setLayoutParams(params);
        }
    }

    /** On narrow screens with large text the status pill moves under the wordmark. */
    private void adaptHeaderLayout() {
        float fontScale = getResources().getConfiguration().fontScale;
        float widthDp = getResources().getDisplayMetrics().widthPixels
                / getResources().getDisplayMetrics().density;
        boolean compact = fontScale >= 1.5f && widthDp < 420f;
        if (compact == headerStacked) return;
        headerStacked = compact;
        if (compact) {
            headerRow.setGravity(android.view.Gravity.TOP);
            LinearLayout.LayoutParams mark = (LinearLayout.LayoutParams) brandMark.getLayoutParams();
            int size = Math.round(64 * getResources().getDisplayMetrics().density);
            mark.width = size;
            mark.height = size;
            brandMark.setLayoutParams(mark);
            headerRow.removeView(statusSummary);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            params.topMargin = ui.dimen(R.dimen.space_xs);
            headerText.addView(statusSummary, params);
        } else {
            headerRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams mark = (LinearLayout.LayoutParams) brandMark.getLayoutParams();
            int size = ui.dimen(R.dimen.brand_mark);
            mark.width = size;
            mark.height = size;
            brandMark.setLayoutParams(mark);
            headerText.removeView(statusSummary);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            params.leftMargin = ui.dimen(R.dimen.space_sm);
            headerRow.addView(statusSummary, params);
        }
    }

    /** Two tiles side by side cannot hold 2x text; stacking gives each app the full width. */
    private void adaptStatusLayout() {
        float fontScale = getResources().getConfiguration().fontScale;
        float widthDp = getResources().getDisplayMetrics().widthPixels
                / getResources().getDisplayMetrics().density;
        boolean stacked = fontScale >= 1.5f && widthDp < 420f;
        if (stacked == statusStacked) return;
        statusStacked = stacked;
        statusGroup.setOrientation(stacked ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        for (int i = 0; i < rows.length; i++) {
            LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) rows[i].item.getLayoutParams();
            params.width = stacked ? ViewGroup.LayoutParams.MATCH_PARENT : 0;
            params.weight = stacked ? 0 : 1;
            params.leftMargin = stacked || i == 0 ? 0 : ui.dimen(R.dimen.space_sm);
            params.topMargin = stacked && i > 0 ? ui.dimen(R.dimen.space_sm) : 0;
            rows[i].item.setLayoutParams(params);
        }
    }

    /** The manifest's last values, shown before the first paint so the layout never jumps. */
    private void manifestText() {
        adaptHeaderLayout();
        adaptStatusLayout();
        adaptToggleLayout();
    }

    private void choose(int choice) {
        if (mode == choice) return;
        ui.haptic(modeGroup);
        mode = choice;
        ui.animate(shareCard);
        render(true);
        save();
    }

    private String versionName() {
        if (!appVersion.isEmpty()) return appVersion;
        return appVersion = loadVersionName();
    }

    private String loadVersionName() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (Exception ignored) { return ""; }
    }

    private String draft() { return watermarkInput.getText().toString().trim(); }

    // ---------------------------------------------------------------- rendering

    /** The preview mirrors exactly what {@link Main} does to the real footer row. */
    private void render(boolean animated) {
        boolean custom = mode == MODE_CUSTOM;
        boolean written = custom && !draft().isEmpty();
        int footerVisibility = mode == MODE_HIDDEN ? View.GONE : View.VISIBLE;
        if (previewFooter.getVisibility() != footerVisibility) {
            if (!animated) previewFooter.setVisibility(footerVisibility); else previewFooter.setVisibility(footerVisibility);
        }
        previewDivider.setVisibility(written ? View.VISIBLE : View.INVISIBLE);
        previewWatermark.setVisibility(written ? View.VISIBLE : View.INVISIBLE);
        previewWatermark.setText(written ? draft() : getString(sampleBrand()));

        if (modeGroup.getCheckedButtonId() != modeItems[mode].getId()) {
            modeGroup.check(modeItems[mode].getId());
        }
        boolean showingInput = inputItem.getVisibility() == View.VISIBLE;
        if (showingInput != custom) {
            inputItem.setVisibility(custom ? View.VISIBLE : View.GONE);
            adaptToggleLayout();
        }
        // An empty custom line is a supported blank footer, not a validation error.
        inputLayout.setHelperText(written ? null : getString(R.string.mode_custom_empty));
        String outcome = mode == MODE_HIDDEN ? getString(R.string.mode_hidden_detail)
                : mode == MODE_BLANK || !written ? getString(R.string.mode_blank_detail)
                : getString(R.string.mode_custom_detail) + "：" + draft();
        modeDetail.setText(outcome);
        previewCard.setContentDescription(getString(R.string.preview_label) + "，"
                + getString(R.string.share_section) + "：" + outcome);
    }

    /** The brand word the real picture would carry, for whichever app is installed (the newer one first). */
    private int sampleBrand() {
        return rows[0].installed || !rows[1].installed
                ? R.string.preview_sample_watermark_paper : R.string.preview_sample_watermark_notes;
    }

    private void renderStatus() {
        boolean any = false;
        int good = 0, installed = 0, attention = 0;
        boolean checking = false;
        for (StatusRow row : rows) {
            any |= row.installed;
            if (row.installed) {
                installed++;
                if (row.status == STATUS_ACTIVE || row.status == STATUS_IDLE) good++;
                else if (row.status == STATUS_CHECKING) checking = true;
                else attention++;
            }
            row.item.setVisibility(row.installed ? View.VISIBLE : View.GONE);
            // Repainting an unchanged tile is pure waste: the hot path only touches what moved.
            if (row.installed && row.renderedStatus != row.status) {
                row.render();
                row.renderedStatus = row.status;
            }
        }
        statusGroup.setVisibility(any ? View.VISIBLE : View.GONE);
        statusEmpty.setVisibility(any ? View.GONE : View.VISIBLE);
        exportBlock.setVisibility(any ? View.VISIBLE : View.GONE);
        if (!any) {
            statusEmpty.setText(R.string.status_missing);
            statusSummary.setText(R.string.status_summary_none);
            styleSummary(summaryNone, ui.onErrorContainer);
            return;
        }
        if (attention > 0) {
            statusSummary.setText(getString(R.string.status_summary_attention, attention, installed));
            styleSummary(summaryAttention, ui.onErrorContainer);
        } else if (checking && good == 0) {
            statusSummary.setText(R.string.status_summary_checking);
            styleSummary(summaryGood, ui.onPrimaryContainer);
        } else {
            statusSummary.setText(getString(R.string.status_summary_good, good, installed));
            styleSummary(summaryGood, ui.onPrimaryContainer);
        }
    }

    private void styleSummary(Drawable background, int ink) {
        if (statusSummary.getBackground() != background) statusSummary.setBackground(background);
        statusSummary.setTextColor(ink);
        statusSummary.setClipToOutline(true);
    }

    private void renderExport() {
        for (int i = 0; i < exportButtons.length; i++) {
            NotesApp app = NotesApp.ALL[i];
            MaterialButton button = exportButtons[i];
            boolean mine = exportJob.app == app;
            boolean failedHere = exportJob.failed && mine && !exportJob.running;
            int chosen = selectedCounts[i];
            boolean selected = chosen > 0;
            button.setVisibility(rows[i].installed ? View.VISIBLE : View.GONE);
            button.setEnabled(!exportJob.running);
            pickButtons[i].setVisibility(rows[i].installed ? View.VISIBLE : View.GONE);
            pickButtons[i].setEnabled(!exportJob.running);
            button.setIconResource(failedHere ? R.drawable.ic_refresh
                    : exportJob.running && mine && exportJob.backup ? R.drawable.ic_backup
                    : R.drawable.ic_export);
            if (exportJob.running && mine) {
                button.setText(exportJob.backup
                        ? (app == NotesApp.PAPER ? R.string.backup_running_paper : R.string.backup_running_notes)
                        : R.string.export_running);
            } else if (failedHere) {
                button.setText(app == NotesApp.PAPER ? R.string.export_retry_paper : R.string.export_retry_notes);
            } else if (selected) {
                button.setText(getString(app == NotesApp.PAPER ? R.string.export_selected_paper
                        : R.string.export_selected_notes, chosen));
            } else {
                button.setText(app == NotesApp.PAPER ? R.string.export_action_paper : R.string.export_action_notes);
            }
        }
        for (int i = 0; i < pickButtons.length; i++) {
            NotesApp app = NotesApp.ALL[i];
            int count = selectedCounts[i];
            String label = count > 0 ? getString(R.string.export_select_count, count)
                    : getString(R.string.export_range_all);
            pickButtons[i].setContentDescription(getString(
                    app == NotesApp.PAPER ? R.string.export_select_cd_paper : R.string.export_select_cd_notes,
                    label));
        }
        boolean running = exportJob.running;
        exportProgressRow.setVisibility(running ? View.VISIBLE : View.GONE);
        cancelExport.setEnabled(running && !exportJob.cancelling);
        cancelExport.setText(exportJob.cancelling ? R.string.export_cancelling : R.string.export_cancel);
        if (running) {
            exportProgress.setIndeterminate(exportJob.progressTotal <= 0);
            if (exportJob.progressTotal > 0) {
                exportProgress.setMax(exportJob.progressTotal);
                exportProgress.setProgressCompat(Math.min(exportJob.progressIndex,
                        exportJob.progressTotal), true);
            }
            String status = progressText(exportJob);
            exportStatus.setVisibility(View.VISIBLE);
            exportStatus.setText(status);
            exportStatus.setContentDescription(status);
        } else {
            exportStatus.setContentDescription(null);
            exportStatus.setVisibility(exportJob.message.isEmpty() ? View.GONE : View.VISIBLE);
            exportStatus.setText(exportJob.message);
        }
        exportStatus.setTextColor(exportJob.failed ? ui.onErrorContainer : ui.muted);
        Drawable notice = exportJob.failed ? exportFailure : null;
        if (exportStatus.getBackground() != notice) exportStatus.setBackground(notice);
        int padding = exportJob.failed ? ui.dimen(R.dimen.space_md) : 0;
        exportStatus.setPadding(padding, padding, padding, padding);
    }

    private void renderSelection() {
        if (exportJob == null) return;
        refreshSelectionCounts();
        renderExport();
    }

    /** Recounts a chosen range only when the picker comes back, never on every render. */
    private void refreshSelectionCounts() {
        for (int i = 0; i < selectedCounts.length; i++) {
            selectedCounts[i] = countSelected(NotesApp.ALL[i]);
        }
    }

    /** How many ids the picker chose for an app; 0 means every note. */
    private int countSelected(NotesApp app) {
        String saved = prefs.getString(ConfigContract.KEY_SELECTION_PREFIX + app.pkg, "");
        if (saved.trim().isEmpty()) return 0;
        int count = 0;
        for (String line : saved.split("\\n")) {
            if (!line.trim().isEmpty()) count++;
        }
        return count;
    }

    private String appName(NotesApp app) {
        return getString(app == NotesApp.PAPER ? R.string.app_paper : R.string.app_notes);
    }

    private String progressText(ExportJob job) {
        if (job.cancelling) return getString(R.string.export_cancelling);
        if (job.backup) return getString(job.app == NotesApp.PAPER
                ? R.string.backup_running_paper : R.string.backup_running_notes);
        if (job.progressTotal > 0) {
            int current = Math.min(job.progressIndex + 1, job.progressTotal);
            return getString(R.string.export_progress_count, current, job.progressTotal,
                    job.progressTitle.isEmpty() ? getString(R.string.export_progress_prepare) : job.progressTitle);
        }
        return job.message.isEmpty() ? getString(R.string.export_progress_prepare) : job.message;
    }

    private void applyProgress(ExportJob job) {
        if (!job.running || job.activity.get() != this || isFinishing() || isDestroyed()) return;
        boolean known = job.progressTotal > 0;
        exportProgress.setIndeterminate(!known);
        if (known) {
            exportProgress.setMax(job.progressTotal);
            exportProgress.setProgressCompat(Math.min(job.progressIndex, job.progressTotal), true);
        }
        String status = progressText(job);
        exportStatus.setText(status);
        exportStatus.setContentDescription(status);
        cancelExport.setEnabled(!job.cancelling);
        cancelExport.setText(job.cancelling ? R.string.export_cancelling : R.string.export_cancel);
    }

    // ------------------------------------------------------------------ saving

    /** Choices apply on their own; the delay only keeps typing out of every keystroke. */
    private void save() {
        main.removeCallbacks(persist);
        main.postDelayed(persist, SAVE_DELAY_MS);
    }

    private void flush() {
        main.removeCallbacks(persist);
        persist();
    }

    private void persist() {
        String watermark = mode == MODE_CUSTOM ? draft() : "";
        boolean keepBlank = mode != MODE_HIDDEN;
        if (watermark.equals(prefs.getString(ConfigContract.KEY_WATERMARK_TEXT, ""))
                && keepBlank == prefs.getBoolean(ConfigContract.KEY_KEEP_BLANK_SPACE, true)
                && mode == prefs.getInt(ConfigContract.KEY_SELECTED_MODE, -1)) {
            return;
        }
        SharedPreferences.Editor edit = prefs.edit()
                .putString(ConfigContract.KEY_WATERMARK_TEXT, watermark)
                .putBoolean(ConfigContract.KEY_KEEP_BLANK_SPACE, keepBlank)
                .putInt(ConfigContract.KEY_SELECTED_MODE, mode);
        if (!watermark.isEmpty()) edit.putString(ConfigContract.KEY_LAST_CUSTOM_TEXT, watermark);
        edit.apply();
        publish();
        push();
    }

    /** The framework keeps the settings where every hooked process can read them, awake or not. */
    private void publish() {
        final String text = prefs.getString(ConfigContract.KEY_WATERMARK_TEXT, "");
        final boolean keepBlank = prefs.getBoolean(ConfigContract.KEY_KEEP_BLANK_SPACE, true);
        BRIDGE.execute(() -> {
            Remote.publishSettings(text, keepBlank);
            publishSelections();
        });
    }

    private void publishSelections() {
        for (NotesApp app : NotesApp.ALL) {
            Remote.publishSelection(app.pkg,
                    prefs.getString(ConfigContract.KEY_SELECTION_PREFIX + app.pkg, ""));
        }
    }

    /** When the framework cannot carry preferences, hand them to each running app through its bridge. */
    private void push() {
        if (Remote.bound()) return;
        final Context context = getApplicationContext();
        for (final StatusRow row : rows) {
            if (!row.installed) continue;
            PROBE.execute(() -> {
                final int result = NotesBridge.resolve(context, row.app);
                main.post(() -> {
                    if (row.checking || isFinishing() || isDestroyed() || row.status == result) return;
                    row.status = result;
                    cacheStatus(row.app, result);
                    ui.animate(statusGroup);
                    renderStatus();
                });
            });
        }
    }

    private void clearWithUndo() {
        final String before = watermarkInput.getText().toString();
        if (before.isEmpty()) return;
        watermarkInput.setText("");
        flush();
        Snackbar.make(findViewById(R.id.content), getString(R.string.watermark_cleared),
                Snackbar.LENGTH_LONG)
                .setAction(R.string.undo, v -> {
                    watermarkInput.setText(before);
                    watermarkInput.setSelection(watermarkInput.length());
                    flush();
                })
                .show();
    }

    private void hideKeyboard() {
        watermarkInput.clearFocus();
        InputMethodManager keyboard = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(watermarkInput.getWindowToken(), 0);
    }

    @Override protected void onStart() {
        super.onStart();
        started++;
    }

    @Override protected void onStop() {
        started--;
        super.onStop();
    }

    @Override protected void onRestart() {
        super.onRestart();
        for (StatusRow row : rows) {
            if (row.installed && row.status != STATUS_ACTIVE && row.status != STATUS_IDLE) {
                checkModule(false);
                return;
            }
        }
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        // Back from the install permission page, or from the notification settings.
        updater.resume();
        renderUpdate();
        renderSelection();
        BRIDGE.execute(this::publishSelections);
        showConfirm();
        seen();
    }

    @Override protected void onPause() {
        resumed = false;
        flush();
        super.onPause();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        out.putInt("mode", mode);
        out.putString("draft", watermarkInput.getText().toString());
        out.putInt("scroll", scroll.getScrollY());
        out.putString("exportMessage", exportJob.message);
        out.putBoolean("exportRunning", exportJob.running);
        out.putBoolean("exportFailed", exportJob.failed);
        out.putBoolean("exportBackup", exportJob.backup);
        out.putString("exportApp", exportJob.app == null ? "" : exportJob.app.pkg);
        super.onSaveInstanceState(out);
    }

    @Override public Object onRetainNonConfigurationInstance() { return exportJob; }

    @Override protected void onDestroy() {
        main.removeCallbacks(persist);
        Remote.unlisten(remoteListener);
        updater.unlisten(updateListener);
        if (sheet != null) sheet.dismiss();
        if (backupSheet != null) backupSheet.dismiss();
        if (versionSpin != null) versionSpin.cancel();
        if (exportJob.activity.get() == this) exportJob.activity.clear();
        super.onDestroy();
    }

    // ------------------------------------------------------------ module status

    private static String statusKey(NotesApp app) { return ConfigContract.KEY_STATUS_PREFIX + app.pkg; }

    private void cacheStatus(NotesApp app, int status) {
        if (status >= STATUS_ACTIVE && status <= STATUS_SCOPE) {
            prefs.edit().putInt(statusKey(app), status).apply();
        }
    }

    /**
     * One notes app's tile: asks the framework (or the hook when no binder exists) what
     * state the app is in. The last answer is painted first, so opening the screen never
     * flashes a loading state for something already known.
     */
    private final class StatusRow {
        final NotesApp app;
        final View item;
        final LinearLayout card, text;
        final LoadingIndicator loading;
        final ImageView icon, action;
        final TextView title, detail;
        final boolean installed;
        final MaterialShapeDrawable ringOk, ringStale, ringError;
        final ShapeDrawable badgeOk, badgeAlert;
        int status = STATUS_CHECKING;
        int renderedStatus = -1;
        boolean checking;

        StatusRow(NotesApp app, View item) {
            this.app = app;
            this.item = item;
            card = item.findViewById(R.id.statusCard);
            text = item.findViewById(R.id.statusText);
            loading = item.findViewById(R.id.statusLoading);
            icon = item.findViewById(R.id.statusIcon);
            action = item.findViewById(R.id.statusAction);
            title = item.findViewById(R.id.statusTitle);
            detail = item.findViewById(R.id.statusDetail);
            ringOk = ui.ring(ui.card, R.style.Shape_Sujian_Tile);
            ringStale = ui.ring(ui.tertiaryContainer, R.style.Shape_Sujian_Tile);
            ringError = ui.ring(ui.errorContainer, R.style.Shape_Sujian_Tile);
            badgeOk = ui.badge(MaterialShapes.COOKIE_9, ui.primaryContainer);
            badgeAlert = ui.badge(MaterialShapes.SUNNY, ui.tertiary);
            installed = NotesBridge.installed(ConfigActivity.this, app);
            if (!installed) {
                status = STATUS_MISSING;
            } else {
                int cached = prefs.getInt(statusKey(app), -1);
                status = cached >= STATUS_ACTIVE && cached <= STATUS_SCOPE ? cached : STATUS_CHECKING;
            }
        }

        String name() {
            return getString(app == NotesApp.PAPER ? R.string.app_paper : R.string.app_notes);
        }

        void render() {
            boolean checkingNow = status == STATUS_CHECKING;
            boolean good = status == STATUS_ACTIVE || status == STATUS_IDLE;
            boolean stale = status == STATUS_STALE || status == STATUS_SCOPE;
            int onSurface = checkingNow || good ? ui.ink : stale ? ui.onTertiaryContainer : ui.onErrorContainer;
            int onSurfaceVariant = checkingNow || good ? ui.muted : onSurface;
            MaterialShapeDrawable ring = checkingNow || good ? ringOk : stale ? ringStale : ringError;
            if (card.getBackground() != ring) card.setBackground(ring);
            card.setClipToOutline(true);
            title.setTextColor(onSurface);
            detail.setTextColor(onSurfaceVariant);
            action.setImageTintList(ColorStateList.valueOf(onSurfaceVariant));

            loading.setVisibility(checkingNow ? View.VISIBLE : View.GONE);
            icon.setVisibility(checkingNow ? View.GONE : View.VISIBLE);
            action.setVisibility(checkingNow ? View.INVISIBLE : View.VISIBLE);
            if (!checkingNow) {
                ShapeDrawable badge = good ? badgeOk : badgeAlert;
                badge.getPaint().setColor(good ? ui.primaryContainer : stale ? ui.tertiary : ui.error);
                if (icon.getBackground() != badge) icon.setBackground(badge);
                icon.setImageResource(good ? R.drawable.ic_status_active
                        : status == STATUS_STALE ? R.drawable.ic_refresh : R.drawable.ic_status_alert);
                icon.setImageTintList(ColorStateList.valueOf(
                        good ? ui.onPrimaryContainer : stale ? ui.onTertiary : ui.onError));
            }

            String name = name();
            title.setText(name);
            detail.setText(checkingNow ? getString(R.string.status_short_checking)
                    : status == STATUS_ACTIVE ? getString(R.string.status_short_active, versionName())
                    : status == STATUS_IDLE ? getString(R.string.status_short_idle)
                    : status == STATUS_SCOPE ? getString(R.string.status_short_scope)
                    : status == STATUS_STALE ? getString(R.string.status_short_stale)
                    : status == STATUS_MISSING ? getString(R.string.status_short_inactive)
                    : getString(R.string.status_short_inactive));

            String fullTitle = checkingNow ? getString(R.string.status_checking, name)
                    : status == STATUS_ACTIVE ? getString(R.string.status_active, name)
                    : status == STATUS_IDLE ? getString(R.string.status_idle, name)
                    : status == STATUS_SCOPE ? getString(R.string.status_scope, name)
                    : status == STATUS_STALE ? getString(R.string.status_stale, name)
                    : status == STATUS_MISSING ? getString(R.string.status_missing)
                    : getString(R.string.status_inactive, name);
            String fullDetail = checkingNow ? getString(R.string.status_checking_detail, name)
                    : status == STATUS_ACTIVE ? getString(R.string.status_active_detail, name, versionName())
                    : status == STATUS_IDLE ? getString(R.string.status_idle_detail, name)
                    : status == STATUS_SCOPE ? getString(R.string.status_scope_detail)
                    : status == STATUS_STALE ? getString(R.string.status_stale_detail, name)
                    : status == STATUS_MISSING ? getString(R.string.status_missing_detail)
                    : getString(R.string.status_inactive_detail, name);
            card.setEnabled(!checkingNow && installed);
            card.setContentDescription(fullTitle + "。" + fullDetail
                    + (checkingNow || !installed || status == STATUS_SCOPE ? ""
                            : "。" + getString(R.string.status_recheck)));
        }
    }

    private void checkModule(boolean showProgress) {
        for (StatusRow row : rows) {
            if (row.installed) check(row, showProgress);
        }
    }

    private void check(final StatusRow row, final boolean showProgress) {
        if (row.checking || !row.installed) return;
        row.checking = true;
        if (showProgress || row.status == STATUS_CHECKING) {
            row.status = STATUS_CHECKING;
            renderStatus();
        }
        final Context context = getApplicationContext();
        PROBE.execute(() -> {
            final int result = NotesBridge.resolve(context, row.app);
            main.post(() -> {
                boolean wasChecking = row.status == STATUS_CHECKING;
                row.checking = false;
                if (isFinishing() || isDestroyed()) return;
                boolean changed = row.status != result;
                row.status = result;
                cacheStatus(row.app, result);
                if (changed || wasChecking || showProgress) {
                    if (changed) ui.animate(statusGroup);
                    renderStatus();
                }
            });
        });
    }

    /** The framework asks the user itself; whatever the answer, look again afterwards. */
    private void requestScope(final StatusRow row) {
        BRIDGE.execute(() -> Remote.requestScope(java.util.Collections.singletonList(row.app.pkg),
                () -> main.post(() -> {
                    if (!isFinishing() && !isDestroyed()) check(row, true);
                })));
    }

    // ------------------------------------------------------------------ update

    private void updated(Updater.State state) {
        if (isFinishing() || isDestroyed()) return;
        Updater.State before = update;
        update = state;
        if (state.phase != Updater.INSTALLING) confirmShown = null;
        boolean cardBefore = updateItem.getVisibility() == View.VISIBLE;
        boolean cardAfter = state.release != null && (state.newer || state.phase != Updater.IDLE);
        // Begin the transition before the layout changes so it has a start state to move from.
        if (cardBefore != cardAfter) {
            // The banner appearing or leaving moves the page once; everything else stays put.
            ui.animate(content);
        } else if (before.phase != state.phase || !before.failure.equals(state.failure)
                || !before.note.equals(state.note)) {
            ui.animate(updateGroup);
        }
        renderUpdate();
        showConfirm();
        showJust();
        seen();
        if (state.newer && !before.newer) askNotifications();
    }

    /** A version the user has seen here needs no notification later. */
    private void seen() {
        if (resumed && update.newer) updater.markNotified(update.release.tag);
    }

    /** Said once, by whichever copy of the screen is up after the update. */
    private void showJust() {
        String just = updater.takeJust();
        if (just.isEmpty()) return;
        UpdateJob.clear(this);
        Snackbar.make(findViewById(R.id.content), getString(R.string.update_done, just),
                Snackbar.LENGTH_LONG).show();
    }

    /** The one button does whatever the update needs next. */
    private void act() {
        switch (update.phase) {
            case Updater.DOWNLOADING:
                updater.cancel();
                break;
            case Updater.PERMISSION:
                Intent allow = updater.permissionIntent();
                if (allow == null) { updater.resume(); break; }
                try { startActivity(allow); }
                catch (RuntimeException missing) { updater.update(); }
                break;
            default:
                confirmShown = null;
                updater.update();
        }
    }

    /** The system's 「install this update?」, shown from here so it opens over this screen. */
    private void showConfirm() {
        Intent confirm = update.confirm;
        if (!resumed || confirm == null || confirm == confirmShown) return;
        confirmShown = confirm;
        updater.confirmShown();
        try { startActivity(confirm); }
        catch (RuntimeException gone) { updater.status(android.content.pm.PackageInstaller.STATUS_FAILURE, null, null); }
    }

    /** Asked once, at the moment there is something worth being told about. */
    private void askNotifications() {
        if (Build.VERSION.SDK_INT < 33 || !resumed || !updater.askNotifications()) return;
        updater.markAsked();
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] { Manifest.permission.POST_NOTIFICATIONS }, 1);
        }
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        renderUpdate();
    }

    private void renderUpdate() {
        Updater.State state = update;
        boolean card = state.release != null && (state.newer || state.phase != Updater.IDLE);
        updateItem.setVisibility(card ? View.VISIBLE : View.GONE);
        if (card) renderCard(state);
        renderVersion(state);
        boolean on = updater.auto();
        autoSwitch.setChecked(on);
        autoCard.invalidate();
        autoDetail.setText(!on ? R.string.auto_off : notifying() ? R.string.auto_on : R.string.auto_on_silent);
        autoCard.setContentDescription(getString(R.string.auto_title) + "。" + autoDetail.getText());
    }

    /** Whether a new version will actually reach the user as a notification. */
    private boolean notifying() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null && manager.areNotificationsEnabled()) return true;
        // Not asked yet: it will be, as soon as there is something to tell.
        return Build.VERSION.SDK_INT >= 33 && updater.askNotifications();
    }

    private void renderCard(Updater.State state) {
        Release release = state.release;
        updateTitle.setText(getString(R.string.update_available, release.version));
        String summary = release.summary();
        updateDetail.setVisibility(summary.isEmpty() ? View.GONE : View.VISIBLE);
        updateDetail.setText(summary);
        updateMeta.setText(meta(release));

        boolean downloading = state.phase == Updater.DOWNLOADING;
        updateProgress.setVisibility(downloading ? View.VISIBLE : View.GONE);
        if (downloading) {
            updateProgress.setProgressCompat(state.total > 0 ? (int) (state.done * 100 / state.total) : 0, true);
        }
        boolean failed = state.phase == Updater.IDLE && !state.failure.isEmpty();
        String status = downloading ? getString(R.string.update_downloading, size(state.done), size(state.total))
                : state.phase == Updater.PERMISSION ? getString(R.string.update_permission)
                : state.phase == Updater.INSTALLING
                        ? getString(state.confirm == null && confirmShown == null
                                ? R.string.update_installing : R.string.update_confirm)
                : failed ? state.failure : state.note;
        updateStatus.setVisibility(status.isEmpty() ? View.GONE : View.VISIBLE);
        updateStatus.setText(status);
        updateStatus.setTextColor(failed ? ui.onErrorContainer : ui.onPrimaryContainer);
        Drawable notice = failed ? updateFailure : null;
        if (updateStatus.getBackground() != notice) updateStatus.setBackground(notice);
        int padding = failed ? ui.dimen(R.dimen.space_md) : 0;
        updateStatus.setPadding(padding, padding, padding, padding);
        // Read out when the situation changes, not on every tick of the download.
        updateStatus.setAccessibilityLiveRegion(downloading ? View.ACCESSIBILITY_LIVE_REGION_NONE
                : View.ACCESSIBILITY_LIVE_REGION_POLITE);
        updateProgress.setContentDescription(status);

        updateAction.setText(downloading ? R.string.update_cancel
                : state.phase == Updater.PERMISSION ? R.string.update_allow
                : state.phase == Updater.INSTALLING ? R.string.update_continue
                : failed ? R.string.update_retry : R.string.update_now);
        updateNotes.setVisibility(release.notes.isEmpty() ? View.GONE : View.VISIBLE);
    }

    /** A quiet continuous turn on the refresh glyph says the check is still working. */
    private void spinVersion(boolean spin) {
        if (spin) {
            if (versionSpin == null) {
                if (!ValueAnimator.areAnimatorsEnabled()) return;
                versionSpin = ObjectAnimator.ofFloat(versionAction, View.ROTATION, 0f, 360f)
                        .setDuration(900);
                versionSpin.setRepeatCount(ValueAnimator.INFINITE);
                versionSpin.setInterpolator(new LinearInterpolator());
            }
            if (!versionSpin.isStarted()) versionSpin.start();
        } else if (versionSpin != null && versionSpin.isStarted()) {
            versionSpin.cancel();
            versionAction.setRotation(0f);
        }
    }

    private void renderVersion(Updater.State state) {
        versionTitle.setText(getString(R.string.version_title, versionName()));
        versionLoading.setVisibility(state.checking ? View.VISIBLE : View.GONE);
        versionIcon.setVisibility(state.checking ? View.INVISIBLE : View.VISIBLE);
        boolean latest = !state.newer && state.checkError.isEmpty() && state.checkedAt > 0;
        if (state.checking) spinVersion(true); else spinVersion(false);
        if (state.newer) {
            if (versionIcon.getBackground() != badgeNew) versionIcon.setBackground(badgeNew);
            versionIcon.setImageResource(R.drawable.ic_download);
            versionIcon.setImageTintList(ColorStateList.valueOf(ui.onPrimary));
        } else {
            Drawable badge = latest ? badgeLatest : badgeStale;
            if (versionIcon.getBackground() != badge) versionIcon.setBackground(badge);
            versionIcon.setImageResource(latest ? R.drawable.ic_status_active : R.drawable.ic_refresh);
            versionIcon.setImageTintList(ColorStateList.valueOf(
                    latest ? ui.onPrimaryContainer : ui.onSecondaryContainer));
        }
        versionDetail.setText(state.checking ? getString(R.string.version_checking)
                : state.newer ? getString(R.string.version_newer, state.release.version)
                : !state.checkError.isEmpty() ? getString(R.string.version_failed, state.checkError)
                : state.checkedAt > 0 ? getString(R.string.version_latest, checked(state.checkedAt))
                : getString(R.string.version_unchecked));
        versionCard.setEnabled(!state.checking);
        versionCard.setContentDescription(versionTitle.getText() + "。" + versionDetail.getText()
                + (state.checking ? "" : "。" + getString(R.string.status_recheck)));
    }

    private String size(long bytes) { return Formatter.formatShortFileSize(this, bytes); }

    /** 「5.3 MB · 10 月 20 日发布」 */
    private String meta(Release release) {
        return release.published <= 0 ? size(release.size)
                : getString(R.string.update_meta, size(release.size), day(release.published));
    }

    private String day(long time) {
        Calendar then = Calendar.getInstance();
        then.setTimeInMillis(time);
        boolean thisYear = then.get(Calendar.YEAR) == Calendar.getInstance().get(Calendar.YEAR);
        return new SimpleDateFormat(getString(thisYear ? R.string.date_this_year : R.string.date_other_year),
                Locale.CHINA).format(new Date(time));
    }

    /** 「刚刚检查」「12 分钟前检查」「今天 09:30 检查」「10 月 18 日检查」 */
    private String checked(long time) {
        long ago = System.currentTimeMillis() - time;
        if (ago < 60_000L) return getString(R.string.checked_now);
        if (ago < 3_600_000L) return getString(R.string.checked_minutes, (int) (ago / 60_000L));
        Calendar then = Calendar.getInstance();
        then.setTimeInMillis(time);
        Calendar now = Calendar.getInstance();
        if (then.get(Calendar.YEAR) == now.get(Calendar.YEAR)
                && then.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR)) {
            return getString(R.string.checked_today,
                    new SimpleDateFormat("HH:mm", Locale.CHINA).format(new Date(time)));
        }
        return getString(R.string.checked_day, day(time));
    }

    /** The release notes in a sheet: read them, then update from right there. */
    private void showNotes() {
        Release release = update.release;
        if (release == null || (sheet != null && sheet.isShowing())) return;
        BottomSheetDialog dialog = new BottomSheetDialog(this);
        View view = getLayoutInflater().inflate(R.layout.sheet_release, null);
        ((TextView) view.findViewById(R.id.sheetTitle)).setText(getString(R.string.sheet_title, release.version));
        ((TextView) view.findViewById(R.id.sheetMeta)).setText(meta(release));
        TextView notes = view.findViewById(R.id.sheetNotes);
        CharSequence body = notes(release.body());
        notes.setText(body.length() == 0 ? getString(R.string.sheet_empty) : body);
        notes.setMovementMethod(LinkMovementMethod.getInstance());
        final String page = release.page == null || release.page.isEmpty() ? MARKET_PAGE : release.page;
        view.findViewById(R.id.sheetPage).setOnClickListener(v -> {
            try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(page))); }
            catch (RuntimeException noBrowser) { /* Nothing to open it with. */ }
        });
        View go = view.findViewById(R.id.sheetUpdate);
        go.setVisibility(update.newer && update.phase == Updater.IDLE ? View.VISIBLE : View.GONE);
        go.setOnClickListener(v -> {
            dialog.dismiss();
            act();
        });
        dialog.setContentView(view);
        // Long notes scroll inside the sheet, so the actions under them stay in reach.
        NestedScrollView notesScroll = view.findViewById(R.id.sheetScroll);
        int limit = Math.round(getResources().getDisplayMetrics().heightPixels * 0.55f);
        notesScroll.measure(View.MeasureSpec.makeMeasureSpec(getResources().getDisplayMetrics().widthPixels,
                View.MeasureSpec.AT_MOST), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        if (notesScroll.getMeasuredHeight() > limit) notesScroll.getLayoutParams().height = limit;
        dialog.getBehavior().setSkipCollapsed(true);
        dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        dialog.show();
        sheet = dialog;
    }

    /** The marketplace's HTML, restyled: headings take the title role, bullets the theme's colour. */
    private CharSequence notes(String html) {
        SpannableStringBuilder text = new SpannableStringBuilder(
                Html.fromHtml(html, Html.FROM_HTML_SEPARATOR_LINE_BREAK_LIST_ITEM));
        TypedValue title = new TypedValue();
        getTheme().resolveAttribute(com.google.android.material.R.attr.textAppearanceTitleSmall, title, true);
        for (RelativeSizeSpan heading : text.getSpans(0, text.length(), RelativeSizeSpan.class)) {
            int start = text.getSpanStart(heading), end = text.getSpanEnd(heading);
            text.removeSpan(heading);
            for (StyleSpan bold : text.getSpans(start, end, StyleSpan.class)) {
                if (text.getSpanStart(bold) == start && text.getSpanEnd(bold) == end) text.removeSpan(bold);
            }
            if (title.resourceId != 0) {
                text.setSpan(new TextAppearanceSpan(this, title.resourceId), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        if (Build.VERSION.SDK_INT >= 28) {
            for (BulletSpan bullet : text.getSpans(0, text.length(), BulletSpan.class)) {
                int start = text.getSpanStart(bullet), end = text.getSpanEnd(bullet);
                text.removeSpan(bullet);
                text.setSpan(new BulletSpan(ui.dimen(R.dimen.space_sm), ui.primary, ui.dimen(R.dimen.bullet_radius)),
                        start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        int end = text.length();
        while (end > 0 && Character.isWhitespace(text.charAt(end - 1))) end--;
        return text.subSequence(0, end);
    }

    // ------------------------------------------------------------------ export

    private void openPicker(NotesApp app) {
        if (exportJob.running) return;
        try {
            startActivity(new Intent(this, PickerActivity.class)
                    .putExtra(PickerActivity.EXTRA_PKG, app.pkg));
        } catch (RuntimeException ignored) {
            // The picker will simply not open; the export range stays as it was.
        }
    }

    private void showBackup() {
        if (exportJob.running || (backupSheet != null && backupSheet.isShowing())) return;
        final BottomSheetDialog dialog = new BottomSheetDialog(this);
        View view = getLayoutInflater().inflate(R.layout.sheet_backup, null);
        MaterialButton paper = view.findViewById(R.id.backupPaper);
        MaterialButton notes = view.findViewById(R.id.backupNotes);
        paper.setVisibility(rows[0].installed ? View.VISIBLE : View.GONE);
        notes.setVisibility(rows[1].installed ? View.VISIBLE : View.GONE);
        paper.setOnClickListener(v -> {
            dialog.dismiss();
            startExport(NotesApp.PAPER, true);
        });
        notes.setOnClickListener(v -> {
            dialog.dismiss();
            startExport(NotesApp.NOTES, true);
        });
        dialog.setContentView(view);
        dialog.show();
        backupSheet = dialog;
    }

    private void startExport(NotesApp app, boolean backup) {
        if (exportJob.running) return;
        exportJob.running = true;
        exportJob.failed = false;
        exportJob.backup = backup;
        exportJob.cancelling = false;
        exportJob.progressIndex = 0;
        exportJob.progressTotal = 0;
        exportJob.progressTitle = "";
        exportJob.app = app;
        exportJob.message = backup
                ? getString(R.string.backup_running, appName(app))
                : getString(R.string.export_working, appName(app));
        ui.animate(exportItem);
        renderExport();
        final ExportJob job = exportJob;
        final NotesApp target = app;
        new Thread(() -> {
            String result = job.exportThrough(target, backup);
            main.post(() -> {
                job.message = result;
                job.running = false;
                job.cancelling = false;
                ConfigActivity activity = job.activity.get();
                if (activity != null && !activity.isFinishing()) {
                    activity.ui.animate(activity.exportItem);
                    activity.renderExport();
                }
            });
        }, "note-watermark-export").start();
        new Thread(() -> pollProgress(job, target), "note-watermark-progress").start();
    }

    private void cancelExport() {
        final ExportJob job = exportJob;
        if (!job.running || job.cancelling) return;
        job.cancelling = true;
        applyProgress(job);
        final NotesApp target = job.app;
        new Thread(() -> {
            try (Cursor cursor = getContentResolver().query(target.cancelUri(),
                    null, null, null, null)) {
                if (cursor != null) cursor.moveToFirst();
            } catch (Throwable ignored) {
                // The export may have finished already.
            }
        }, "note-watermark-cancel").start();
    }

    private void pollProgress(ExportJob job, NotesApp target) {
        int lastIndex = -1, lastTotal = -1;
        String lastTitle = null;
        boolean lastCancelling = false;
        while (job.running) {
            try {
                Cursor cursor = getContentResolver().query(target.progressUri(),
                        null, null, null, null);
                if (cursor != null) {
                    try {
                        if (cursor.moveToFirst()) {
                            int running = cursor.getColumnIndex(ConfigContract.PROGRESS_RUNNING);
                            int index = cursor.getColumnIndex(ConfigContract.PROGRESS_INDEX);
                            int total = cursor.getColumnIndex(ConfigContract.PROGRESS_TOTAL);
                            int title = cursor.getColumnIndex(ConfigContract.PROGRESS_TITLE);
                            if (running >= 0 && cursor.getInt(running) != 0) {
                                int nextIndex = index >= 0 ? cursor.getInt(index) : 0;
                                int nextTotal = total >= 0 ? cursor.getInt(total) : 0;
                                String nextTitle = title >= 0 && !cursor.isNull(title)
                                        ? cursor.getString(title) : "";
                                if (nextTitle == null) nextTitle = "";
                                if (nextIndex != lastIndex || nextTotal != lastTotal
                                        || !nextTitle.equals(lastTitle) || job.cancelling != lastCancelling) {
                                    lastIndex = nextIndex;
                                    lastTotal = nextTotal;
                                    lastTitle = nextTitle;
                                    lastCancelling = job.cancelling;
                                    job.progressIndex = nextIndex;
                                    job.progressTotal = nextTotal;
                                    job.progressTitle = nextTitle;
                                    main.post(() -> applyProgress(job));
                                }
                            }
                        }
                    } finally {
                        cursor.close();
                    }
                }
            } catch (Throwable ignored) {
                // Waiting for the app to answer; try again shortly.
            }
            try {
                Thread.sleep(160L);
            } catch (InterruptedException done) {
                return;
            }
        }
    }

    /** Retained worker only holds application context; rotation neither leaks nor duplicates export. */
    private static final class ExportJob {
        final Context context;
        WeakReference<ConfigActivity> activity = new WeakReference<>(null);
        boolean running, failed, backup, cancelling;
        NotesApp app;
        String message = "";
        volatile int progressIndex, progressTotal;
        volatile String progressTitle = "";
        ExportJob(Context context) { this.context = context; }

        String exportThrough(NotesApp target, boolean backup) {
            String name = context.getString(
                    target == NotesApp.PAPER ? R.string.app_paper : R.string.app_notes);
            try (Cursor cursor = context.getContentResolver().query(
                    backup ? target.backupUri() : target.exportUri(), null, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    int column = cursor.getColumnIndex(ConfigContract.COLUMN_EXPORT_MESSAGE);
                    if (column >= 0 && !cursor.isNull(column)) {
                        int ok = cursor.getColumnIndex(ConfigContract.COLUMN_EXPORT_OK);
                        failed = ok >= 0 && cursor.getInt(ok) == 0;
                        return cursor.getString(column);
                    }
                }
            } catch (Exception ignored) { /* The hook may need a cold start. */ }
            Intent intent = context.getPackageManager().getLaunchIntentForPackage(target.pkg);
            if (intent == null) {
                failed = true;
                return context.getString(R.string.export_missing, name);
            }
            long now = System.currentTimeMillis();
            String kind = backup ? ConfigContract.KIND_BACKUP : "";
            context.getSharedPreferences(ConfigContract.PREFS, 0).edit()
                    .putLong(ConfigContract.KEY_EXPORT_REQUEST, now)
                    .putString(ConfigContract.KEY_EXPORT_TARGET, target.pkg)
                    .putString(ConfigContract.KEY_EXPORT_KIND, kind).apply();
            // The framework carries it too: the app cannot start this module's provider to ask.
            Remote.publishExportRequest(target, now, kind);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            // From the screen when it is still there, so the app opens next to it (on the
            // same display) rather than wherever the system defaults to.
            ConfigActivity screen = activity.get();
            Context starter = screen != null && !screen.isFinishing() ? screen : context;
            try { starter.startActivity(intent); }
            catch (Exception ignored) {
                failed = true;
                return context.getString(R.string.export_cannot_open, name);
            }
            return context.getString(backup ? R.string.backup_requested
                    : R.string.export_requested, name);
        }
    }

    private void heading(TextView view) {
        if (Build.VERSION.SDK_INT >= 28) view.setAccessibilityHeading(true);
    }
}
