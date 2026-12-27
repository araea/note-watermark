package com.jy.notewatermark;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.text.TextUtils;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Exports every note of the ColorOS Notes app as one zip in the shared Download
 * folder, with the notes grouped into a directory per category.
 *
 * This runs inside the com.coloros.note process (injected by {@link Main}), which
 * is the only place where the app's own database and attachment files are
 * readable. The archive is streamed straight into MediaStore, so no storage
 * permission and no temporary file are needed.
 *
 * Layout inside the archive:
 *
 *   导出说明.txt
 *   &lt;分类&gt;/001_&lt;标题&gt;.txt         plain text plus a small header
 *   &lt;分类&gt;/001_&lt;标题&gt;.html        the note's own rich text, when it has any
 *   &lt;分类&gt;/001_&lt;标题&gt;_附件/…       pictures and other files of that note
 */
final class NoteExporter {

    /** Notes app database and the columns this exporter depends on. */
    private static final String DB_NAME = "nearme_note.db";
    private static final String TABLE_NOTES = "rich_notes";
    private static final String TABLE_FOLDERS = "folders";

    /** rich_notes.state of a note sitting in the recycle bin. */
    private static final int STATE_RECYCLED = 2;

    private static final String DIR_RECYCLED = "回收站";
    private static final String DIR_UNKNOWN = "其他";
    private static final String UNTITLED = "无标题";
    private static final int TITLE_LIMIT = 30;
    /** Rows fetched per query: one cursor for many notes instead of one query per note. */
    private static final int BODY_BATCH = 64;

    /** A picture in the note body names its attachment by id: {@code <img src="<id>" …>}. */
    private static final Pattern IMAGE_SOURCE = Pattern.compile("(<img\\b[^>]*?\\bsrc=\")([^\"/:]+)(\")");

    private NoteExporter() {
    }

    /** One selectable note shown by the picker. */
    static final class Item {
        final String id, title, folder;
        final long updated;
        final boolean encrypted, recycled;

        Item(String id, String title, String folder, long updated, boolean encrypted, boolean recycled) {
            this.id = id;
            this.title = title;
            this.folder = folder;
            this.updated = updated;
            this.encrypted = encrypted;
            this.recycled = recycled;
        }
    }

    /** Metadata of every note the app can export, newest first. */
    static List<Item> list(Context context) {
        List<Item> result = new ArrayList<Item>();
        if (context == null) return result;
        File dbFile = context.getDatabasePath(DB_NAME);
        if (!dbFile.isFile()) return result;
        SQLiteDatabase db = openDatabase(dbFile);
        try {
            Map<String, String> folders = readFolders(db);
            Cursor cursor = null;
            try {
                cursor = db.rawQuery("SELECT local_id, folder_id, title, state, encrypted,"
                        + " update_time, substr(text, 1, 160) FROM " + TABLE_NOTES
                        + " WHERE deleted = 0 ORDER BY update_time DESC", null);
            } catch (Throwable newerSchema) {
                try {
                    cursor = db.rawQuery("SELECT local_id, folder_id, title, state, 0,"
                            + " update_time, substr(text, 1, 160) FROM " + TABLE_NOTES
                            + " WHERE deleted = 0 ORDER BY update_time DESC", null);
                } catch (Throwable oldSchema) {
                    cursor = db.rawQuery("SELECT local_id, folder_id, title, state, 0,"
                            + " 0, '' FROM " + TABLE_NOTES, null);
                }
            }
            try {
                while (cursor.moveToNext()) {
                    String id = cursor.getString(0);
                    if (TextUtils.isEmpty(id)) continue;
                    int state = cursor.getInt(3);
                    String folder = state == STATE_RECYCLED ? DIR_RECYCLED : folders.get(cursor.getString(1));
                    if (TextUtils.isEmpty(folder)) folder = DIR_UNKNOWN;
                    String title = displayTitle(cursor.getString(2), cursor.getString(6));
                    result.add(new Item(id, title, folder, cursor.getLong(5),
                            cursor.getInt(4) != 0, state == STATE_RECYCLED));
                }
            } finally {
                cursor.close();
            }
        } catch (Throwable t) {
            Main.log("could not list notes: " + t);
        } finally {
            db.close();
        }
        return result;
    }

    static ExportKit.Result export(Context context) {
        return export(context, null);
    }

    /** Exports all notes, or only the ids in {@code selected} when it is non-empty. */
    static ExportKit.Result export(Context context, Set<String> selected) {
        if (context == null) {
            return new ExportKit.Result(false, "导出失败：没有可用的便签上下文", "");
        }
        try {
            return exportOrThrow(context, selected);
        } catch (Throwable t) {
            return new ExportKit.Result(false, "导出失败：" + t, "");
        }
    }

    private static ExportKit.Result exportOrThrow(Context context, Set<String> selected) throws Exception {
        File dbFile = context.getDatabasePath(DB_NAME);
        if (!dbFile.isFile()) {
            return new ExportKit.Result(false, "导出失败：找不到便签数据库", "");
        }

        SQLiteDatabase db = openDatabase(dbFile);
        try {
            Map<String, String> folders = readFolders(db);
            List<Note> notes = readNotes(db, folders, selected);
            int total = 0;
            for (Note note : notes) {
                if (!note.encrypted) total++;
            }
            if (!ExportProgress.begin(total)) {
                return new ExportKit.Result(false, "正在导出，请稍候", "");
            }
            try {
                String name = "便签导出_" + ExportKit.stamp() + ".zip";
                ExportKit.Sink sink = ExportKit.openDownload(context, name);
                Summary summary;
                try {
                    BufferedOutputStream buffered = new BufferedOutputStream(sink.stream, 64 * 1024);
                    summary = writeArchive(context, db, buffered, notes, total);
                    sink.finish();
                } catch (Throwable t) {
                    sink.abort();
                    throw t instanceof Exception ? (Exception) t : new RuntimeException(t);
                }

                String message;
                if (summary.cancelled) {
                    message = "已取消，已导出 " + summary.exported + " 条便签到 " + sink.path;
                } else {
                    message = "已导出 " + summary.exported + " 条便签到 " + sink.path;
                }
                if (summary.encrypted > 0) {
                    message += "（跳过 " + summary.encrypted + " 条加密便签）";
                }
                return new ExportKit.Result(true, message, sink.path);
            } finally {
                ExportProgress.finish();
            }
        } finally {
            db.close();
        }
    }

    /**
     * Read-only is the right intent, but the database is in WAL mode; if that
     * combination is refused, fall back to the writable open the Notes process
     * is entitled to anyway. Only SELECTs are ever issued.
     */
    private static SQLiteDatabase openDatabase(File dbFile) {
        try {
            return SQLiteDatabase.openDatabase(
                    dbFile.getPath(), null, SQLiteDatabase.OPEN_READONLY);
        } catch (Throwable t) {
            return SQLiteDatabase.openDatabase(
                    dbFile.getPath(), null, SQLiteDatabase.OPEN_READWRITE);
        }
    }

    // ---------------------------------------------------------------- reading

    /** guid -> folder name, as shown in the Notes app. */
    private static Map<String, String> readFolders(SQLiteDatabase db) {
        Map<String, String> result = new HashMap<String, String>();
        Cursor cursor = db.rawQuery("SELECT guid, name FROM " + TABLE_FOLDERS, null);
        try {
            while (cursor.moveToNext()) {
                String guid = cursor.getString(0);
                String name = cursor.getString(1);
                if (!TextUtils.isEmpty(guid) && !TextUtils.isEmpty(name)) {
                    result.put(guid, name);
                }
            }
        } finally {
            cursor.close();
        }
        return result;
    }

    /**
     * Reads note metadata only. The bodies are fetched one note at a time later
     * on, so a single very long note can never overflow the cursor window.
     */
    private static List<Note> readNotes(SQLiteDatabase db, Map<String, String> folders,
            Set<String> selected) {
        List<Note> result = new ArrayList<Note>();
        Cursor cursor = queryNotes(db);
        try {
            while (cursor.moveToNext()) {
                String id = cursor.getString(0);
                if (TextUtils.isEmpty(id) || cursor.getInt(5) != 0) {
                    continue;
                }
                if (selected != null && !selected.isEmpty() && !selected.contains(id)) {
                    continue;
                }
                Note note = new Note();
                note.id = id;
                note.title = cursor.getString(2);
                note.encrypted = cursor.getInt(4) != 0;
                note.createTime = cursor.getLong(6);
                note.updateTime = cursor.getLong(7);
                if (cursor.getInt(3) == STATE_RECYCLED) {
                    note.folder = DIR_RECYCLED;
                } else {
                    String name = folders.get(cursor.getString(1));
                    note.folder = TextUtils.isEmpty(name) ? DIR_UNKNOWN : name;
                }
                result.add(note);
            }
        } finally {
            cursor.close();
        }
        return result;
    }

    /**
     * Newer Notes releases have added columns rather than removed them, but a
     * missing one must not cost the whole export, so drop back to the handful
     * of columns the app has always had.
     */
    private static Cursor queryNotes(SQLiteDatabase db) {
        try {
            return db.rawQuery("SELECT local_id, folder_id, title, state, encrypted,"
                    + " deleted, create_time, update_time FROM " + TABLE_NOTES
                    + " ORDER BY update_time DESC", null);
        } catch (Throwable t) {
            return db.rawQuery("SELECT local_id, folder_id, NULL, state, 0,"
                    + " 0, 0, 0 FROM " + TABLE_NOTES, null);
        }
    }

    /** Body columns of one note; {@code html} already holds whichever rich column was non-empty. */
    private static final class Body {
        String text, html;
    }

    private static void readBody(SQLiteDatabase db, Note note) {
        Cursor cursor = null;
        try {
            cursor = db.rawQuery("SELECT text, raw_text, html_text FROM " + TABLE_NOTES
                    + " WHERE local_id = ?", new String[] { note.id });
        } catch (Throwable newerSchema) {
            try {
                cursor = db.rawQuery("SELECT text, raw_text, '' FROM " + TABLE_NOTES
                        + " WHERE local_id = ?", new String[] { note.id });
            } catch (Throwable oldSchema) {
                try {
                    cursor = db.rawQuery("SELECT text, '' , '' FROM " + TABLE_NOTES
                            + " WHERE local_id = ?", new String[] { note.id });
                } catch (Throwable failed) {
                    return;
                }
            }
        }
        try {
            if (cursor.moveToFirst()) {
                note.text = ExportKit.emptyIfNull(cursor.getString(0));
                String raw = ExportKit.emptyIfNull(cursor.getString(1));
                String html = ExportKit.emptyIfNull(cursor.getString(2));
                note.html = raw.trim().length() > 0 ? raw : html;
            }
        } catch (Throwable t) {
            note.text = "（这条便签的正文过大，未能读取）";
            note.html = "";
        } finally {
            cursor.close();
        }
    }

    /**
     * Reads the bodies of a batch of notes with one cursor. A single very large row can
     * abort the cursor window; rows already read stay in the map and the rest fall back
     * to {@link #readBody} one at a time.
     */
    private static void readBodyBatch(SQLiteDatabase db, List<Note> notes, int from, int to,
            Map<String, Body> out) {
        if (from >= to) return;
        StringBuilder placeholders = new StringBuilder();
        String[] args = new String[to - from];
        for (int i = from; i < to; i++) {
            if (i > from) placeholders.append(',');
            placeholders.append('?');
            args[i - from] = notes.get(i).id;
        }
        String[] columns = {
                "SELECT local_id, text, raw_text, html_text FROM " + TABLE_NOTES
                        + " WHERE local_id IN (" + placeholders + ")",
                "SELECT local_id, text, raw_text, '' FROM " + TABLE_NOTES
                        + " WHERE local_id IN (" + placeholders + ")",
                "SELECT local_id, text, '', '' FROM " + TABLE_NOTES
                        + " WHERE local_id IN (" + placeholders + ")",
        };
        for (String sql : columns) {
            Cursor cursor = null;
            try {
                cursor = db.rawQuery(sql, args);
                while (cursor.moveToNext()) {
                    Body body = new Body();
                    String id = cursor.getString(0);
                    body.text = ExportKit.emptyIfNull(cursor.getString(1));
                    String raw = ExportKit.emptyIfNull(cursor.getString(2));
                    String html = ExportKit.emptyIfNull(cursor.getString(3));
                    body.html = raw.trim().length() > 0 ? raw : html;
                    if (id != null) out.put(id, body);
                }
                return;
            } catch (Throwable failedSchemaOrLargeRow) {
                // Try the wider schema, or let the caller's per-note read handle the rest.
            } finally {
                if (cursor != null) cursor.close();
            }
        }
    }

    // ---------------------------------------------------------------- writing

    private static final class Summary {
        int exported, encrypted, attachments;
        boolean cancelled;
    }

    private static Summary writeArchive(Context context, SQLiteDatabase db,
            OutputStream out, List<Note> notes, int total) throws Exception {
        Summary summary = new Summary();
        ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8);
        // Text compresses a little larger at level 1 and several times faster; media is stored.
        zip.setLevel(Deflater.BEST_SPEED);
        List<ExportHtml.IndexEntry> indexEntries = new ArrayList<ExportHtml.IndexEntry>();
        try {
            // Keeps a stable 001, 002, … per category and makes names unique.
            Map<String, Integer> counters = new HashMap<String, Integer>();
            Map<String, Integer> perFolder = new LinkedHashMap<String, Integer>();
            Map<String, Body> bodies = new HashMap<String, Body>();
            int batchStart = -1;
            int batchEnd = -1;

            for (int noteIndex = 0; noteIndex < notes.size(); noteIndex++) {
                Note note = notes.get(noteIndex);
                if (note.encrypted) {
                    summary.encrypted++;
                    continue;
                }
                if (ExportProgress.cancelled()) {
                    summary.cancelled = true;
                    break;
                }
                if (noteIndex < batchStart || noteIndex >= batchEnd) {
                    bodies.clear();
                    batchStart = noteIndex;
                    batchEnd = Math.min(notes.size(), noteIndex + BODY_BATCH);
                    readBodyBatch(db, notes, batchStart, batchEnd, bodies);
                }
                Body body = bodies.get(note.id);
                if (body != null) {
                    note.text = body.text;
                    note.html = body.html;
                } else {
                    readBody(db, note);
                }
                String title = displayTitle(note);
                String folder = ExportKit.sanitize(note.folder);
                Integer seen = perFolder.get(folder);
                perFolder.put(folder, seen == null ? 1 : seen + 1);
                ExportProgress.step(summary.exported, total, title);
                Integer used = counters.get(folder);
                int index = used == null ? 1 : used + 1;
                counters.put(folder, index);

                String name = String.format(Locale.US, "%03d", index) + "_" + fileTitle(note);
                String base = folder + "/" + name;
                ExportKit.writeEntry(zip, base + ".txt", plainText(note, folder).getBytes(StandardCharsets.UTF_8));
                Map<String, String> files = new HashMap<String, String>();
                summary.attachments += writeAttachments(context, zip, base + "_附件/", note, files);
                boolean wroteHtml = false;
                if (note.html.trim().length() > 0) {
                    String html = linkAttachments(note.html, name + "_附件/", files);
                    String document = ExportHtml.noteDocument(meta(note, folder), html,
                            ExportHtml.indexHref(folder));
                    ExportKit.writeEntry(zip, base + ".html", document.getBytes(StandardCharsets.UTF_8));
                    wroteHtml = true;
                }
                indexEntries.add(new ExportHtml.IndexEntry(title, folder,
                        ExportHtml.encodePath(base + (wroteHtml ? ".html" : ".txt")),
                        note.updateTime, ExportKit.time(note.updateTime), ""));
                summary.exported++;
                ExportProgress.step(summary.exported, total, title);
            }

            ExportKit.writeEntry(zip, "index.html", ExportHtml.archiveIndex("便签",
                    ExportKit.time(System.currentTimeMillis()), perFolder, indexEntries,
                    summary.encrypted, 0, summary.attachments, summary.cancelled)
                    .getBytes(StandardCharsets.UTF_8));
            ExportKit.writeEntry(zip, "导出说明.txt",
                    readme(notes.size(), summary, perFolder).getBytes(StandardCharsets.UTF_8));
        } finally {
            zip.finish();
            zip.close();
        }
        return summary;
    }

    /**
     * Copies whatever the Notes app kept for this note under files/&lt;note id&gt;/, and
     * records each file under the attachment id it belongs to (the file name up to
     * "_thumb" or the extension), which is what the note body refers to.
     */
    private static int writeAttachments(Context context, ZipOutputStream zip,
            String prefix, Note note, Map<String, String> byId) throws Exception {
        File dir = new File(context.getFilesDir(), note.id);
        File[] files = dir.listFiles();
        if (files == null) {
            return 0;
        }
        int count = 0;
        byte[] buffer = new byte[64 * 1024];
        for (File file : files) {
            if (!file.isFile() || file.length() == 0) {
                continue;
            }
            String entry = ExportKit.sanitize(file.getName());
            ExportKit.copyEntry(zip, prefix + entry, file, buffer);
            String id = attachmentId(file.getName());
            if (!byId.containsKey(id)) byId.put(id, entry);
            count++;
        }
        return count;
    }

    private static String attachmentId(String fileName) {
        int end = fileName.indexOf("_thumb");
        if (end < 0) end = fileName.lastIndexOf('.');
        return end > 0 ? fileName.substring(0, end) : fileName;
    }

    /** Points each picture at its copy next to the page, so the page opens with its images. */
    private static String linkAttachments(String html, String folder, Map<String, String> files) {
        if (files.isEmpty()) return html;
        Matcher matcher = IMAGE_SOURCE.matcher(html);
        StringBuffer out = new StringBuffer(html.length() + 64);
        while (matcher.find()) {
            String entry = files.get(matcher.group(2));
            String source = entry == null ? matcher.group(2) : Uri.encode(folder + entry, "/");
            matcher.appendReplacement(out, Matcher.quoteReplacement(
                    matcher.group(1) + source + matcher.group(3)));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    private static ExportHtml.Meta meta(Note note, String folder) {
        return new ExportHtml.Meta(displayTitle(note), "分类", folder,
                Collections.<String>emptyList(), ExportKit.time(note.createTime),
                ExportKit.time(note.updateTime));
    }

    private static String plainText(Note note, String folder) {
        String body = ExportKit.normalizeBody(note.text);
        StringBuilder sb = new StringBuilder(body.length() + 160);
        sb.append("标题：").append(displayTitle(note)).append('\n');
        sb.append("分类：").append(folder).append('\n');
        sb.append("创建：").append(ExportKit.time(note.createTime)).append('\n');
        sb.append("修改：").append(ExportKit.time(note.updateTime)).append('\n');
        if (!body.isEmpty()) sb.append('\n').append(body);
        return sb.toString();
    }

    private static String readme(int total, Summary summary, Map<String, Integer> perFolder) {
        StringBuilder sb = new StringBuilder();
        sb.append("素笺 · ColorOS 便签导出\n");
        sb.append("========================================\n\n");
        sb.append("导出时间：").append(ExportKit.time(System.currentTimeMillis())).append('\n');
        sb.append("导出工具：素笺（note-watermark）\n\n");
        sb.append("便签总数：").append(total).append('\n');
        sb.append("已导出：").append(summary.exported).append('\n');
        if (summary.encrypted > 0) {
            sb.append("已跳过：").append(summary.encrypted)
                    .append(" 条加密便签（内容仍留在便签应用中）\n");
        }
        if (summary.cancelled) {
            sb.append("状态：已取消（未写出的便签仍留在便签应用中）\n");
        }
        sb.append("附件文件：").append(summary.attachments).append('\n');
        sb.append("\n浏览：双击 index.html，可按分类筛选并搜索全部已导出便签。\n");
        sb.append("\n分类：\n");
        for (Map.Entry<String, Integer> entry : perFolder.entrySet()) {
            sb.append("  ").append(entry.getKey()).append("  ")
                    .append(entry.getValue()).append(" 条\n");
        }
        sb.append("\n压缩包内容：\n");
        sb.append("  index.html  离线笔记库索引，可搜索、筛选与切换深浅色\n");
        sb.append("  .html       排版精美的阅读页，含图片与返回索引的链接\n");
        sb.append("  .txt        干净的纯文本，开头是标题、分类与时间\n");
        sb.append("  _附件/      这条便签的图片等文件\n");
        return sb.toString();
    }

    // ----------------------------------------------------------------- naming

    private static String displayTitle(Note note) {
        if (!TextUtils.isEmpty(note.title) && note.title.trim().length() > 0) {
            return note.title.trim();
        }
        for (String line : note.text.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.length() > 0) {
                return trimmed;
            }
        }
        return UNTITLED;
    }

    private static String displayTitle(String title, String snippet) {
        if (!TextUtils.isEmpty(title) && title.trim().length() > 0) {
            return title.trim();
        }
        if (snippet != null) {
            for (String line : snippet.split("\n")) {
                String trimmed = line.trim();
                if (trimmed.length() > 0) {
                    return trimmed.length() > 60 ? trimmed.substring(0, 60) : trimmed;
                }
            }
        }
        return UNTITLED;
    }

    private static String fileTitle(Note note) {
        String title = ExportKit.sanitize(displayTitle(note));
        if (title.length() > TITLE_LIMIT) {
            title = title.substring(0, TITLE_LIMIT);
        }
        title = title.trim();
        return title.length() > 0 ? title : UNTITLED;
    }

    private static final class Note {
        String id;
        String folder;
        String title;
        String text = "";
        String html = "";
        boolean encrypted;
        long createTime;
        long updateTime;
    }
}
