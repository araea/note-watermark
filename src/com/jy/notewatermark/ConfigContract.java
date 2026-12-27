package com.jy.notewatermark;

import android.net.Uri;

/** Shared names used by the settings UI, provider and injected hook. */
final class ConfigContract {
    static final String AUTHORITY = "com.jy.notewatermark.settings";
    static final Uri URI = Uri.parse("content://" + AUTHORITY + "/config");

    static final String PREFS = "settings";
    /** The framework-side preference group the settings screen writes and the hooks read. */
    static final String REMOTE_GROUP = "footer";
    static final String KEY_WATERMARK_TEXT = "watermark_text";
    static final String KEY_KEEP_BLANK_SPACE = "keep_blank_space";
    /** UI-only selection: the hook still reads the two existing keys. */
    static final String KEY_SELECTED_MODE = "selected_mode";
    static final String KEY_EXPORT_REQUEST = "export_request";
    /** Package of the app the pending export request is meant for. */
    static final String KEY_EXPORT_TARGET = "export_target";
    /** Empty for the note archive, "backup" for the app data backup. */
    static final String KEY_EXPORT_KIND = "export_kind";
    /** Remembered so switching away from the custom mode does not throw the text away. */
    static final String KEY_LAST_CUSTOM_TEXT = "last_custom_text";
    /** Per-app chosen note ids, newline separated; empty means every note. */
    static final String KEY_SELECTION_PREFIX = "selection_";
    /** Last settled module status per app, so the screen paints its state before the check returns. */
    static final String KEY_STATUS_PREFIX = "status_";

    static final String COLUMN_WATERMARK_TEXT = "watermark_text";
    static final String COLUMN_KEEP_BLANK_SPACE = "keep_blank_space";
    static final String COLUMN_EXPORT_REQUEST = "export_request";
    static final String COLUMN_EXPORT_TARGET = "export_target";
    static final String COLUMN_EXPORT_KIND = "export_kind";
    static final String COLUMN_EXPORT_SELECTION_TARGET = "export_selection_target";
    static final String COLUMN_EXPORT_SELECTION = "export_selection";

    /** Remote preference key prefix carrying each app's chosen ids to its process. */
    static final String KEY_REMOTE_SELECTION_PREFIX = "export_selection_";

    /**
     * Querying this path on an app's exported provider is intercepted by the injected
     * hook, which runs the export inside that app and answers with {@link #EXPORT_COLUMNS}.
     * The path is meaningless to the app itself.
     */
    static final String EXPORT_SEGMENT = "note_watermark_export";

    /**
     * Same trick as the export path, but it only answers the version of this module
     * loaded inside the app, how an enabled module differs from a merely installed one.
     */
    static final String STATUS_SEGMENT = "note_watermark_status";

    /** Lists the notes the app can export, for the selection screen. */
    static final String LIST_SEGMENT = "note_watermark_list";
    /** Reports the live progress of the export or backup running inside the app. */
    static final String PROGRESS_SEGMENT = "note_watermark_progress";
    /** Asks the running export or backup to stop after the current note. */
    static final String CANCEL_SEGMENT = "note_watermark_cancel";

    /**
     * The settings screen appends the current footer settings to the status probe. The
     * hook keeps them inside the app, because ColorOS refuses to start this module's
     * process for it: without the copy, a share made while the module is not running
     * could not read the settings at all.
     */
    static final String PARAM_TEXT = "watermark_text";
    static final String PARAM_KEEP_BLANK = "keep_blank_space";
    /** Export kind: absent for a note archive, "backup" for the app data backup. */
    static final String PARAM_KIND = "kind";
    static final String KIND_BACKUP = "backup";
    static final int WATERMARK_MAX_LENGTH = 80;

    static final String COLUMN_MODULE_VERSION = "module_version";
    static final String[] STATUS_COLUMNS = { COLUMN_MODULE_VERSION };

    static final String COLUMN_EXPORT_OK = "ok";
    static final String COLUMN_EXPORT_MESSAGE = "message";
    static final String COLUMN_EXPORT_PATH = "path";
    static final String[] EXPORT_COLUMNS = {
        COLUMN_EXPORT_OK, COLUMN_EXPORT_MESSAGE, COLUMN_EXPORT_PATH,
    };

    static final String COLUMN_CANCEL_OK = "ok";
    static final String[] CANCEL_COLUMNS = { COLUMN_CANCEL_OK };

    /** One row per exportable note in the picker: id, title, folder, updated, flags. */
    static final String LIST_ID = "id";
    static final String LIST_TITLE = "title";
    static final String LIST_FOLDER = "folder";
    static final String LIST_UPDATED = "updated";
    static final String LIST_ENCRYPTED = "encrypted";
    static final String LIST_RECYCLED = "recycled";
    static final String[] LIST_COLUMNS = {
        LIST_ID, LIST_TITLE, LIST_FOLDER, LIST_UPDATED, LIST_ENCRYPTED, LIST_RECYCLED,
    };

    static final String PROGRESS_RUNNING = "running";
    static final String PROGRESS_INDEX = "index";
    static final String PROGRESS_TOTAL = "total";
    static final String PROGRESS_TITLE = "title";
    static final String PROGRESS_CANCELLED = "cancelled";
    static final String[] PROGRESS_COLUMNS = {
        PROGRESS_RUNNING, PROGRESS_INDEX, PROGRESS_TOTAL, PROGRESS_TITLE, PROGRESS_CANCELLED,
    };

    /** Where the hook remembers, inside each notes app, what it already ran. */
    static final String NOTE_PREFS = "note_watermark";
    static final String KEY_EXPORT_HANDLED = "export_handled";
    /** The copy of the footer settings kept inside the app's own process. */
    static final String KEY_SYNCED = "settings_synced";

    private ConfigContract() {
    }
}
