package com.jy.notewatermark;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Writes one consistent ZIP of an app's private data: databases (snapshotted with
 * VACUUM INTO while the app is live), files, shared_prefs and no_backup. Runs in
 * the notes app process, the only place that can read those directories.
 */
final class AppBackup {
    private static final String[] SECTIONS = {
            "databases", "files", "shared_prefs", "no_backup",
    };
    private static final byte[] BUFFER = new byte[64 * 1024];

    private AppBackup() {
    }

    static ExportKit.Result export(Context context, String appName) {
        if (context == null) {
            return new ExportKit.Result(false, "备份失败：没有可用上下文", "");
        }
        File data = context.getDataDir();
        if (data == null || !data.isDirectory()) {
            return new ExportKit.Result(false, "备份失败：找不到应用数据目录", "");
        }
        List<File> files = new ArrayList<File>();
        for (String section : SECTIONS) {
            collect(new File(data, section), files);
        }
        if (!ExportProgress.begin(files.size() + 1)) {
            return new ExportKit.Result(false, "正在导出，请稍候", "");
        }
        String name = appName + "应用备份_" + ExportKit.stamp() + ".zip";
        ExportKit.Sink sink = null;
        File scratch = null;
        boolean cancelled = false;
        int written = 0;
        try {
            sink = ExportKit.openDownload(context, name);
            ZipOutputStream zip = new ZipOutputStream(sink.stream);
            try {
                int done = 0;
                for (File file : files) {
                    if (ExportProgress.cancelled()) {
                        cancelled = true;
                        break;
                    }
                    String path = relative(data, file);
                    if (path == null) continue;
                    ExportProgress.step(done, files.size() + 1, path);
                    File snapshot = null;
                    if (path.startsWith("databases/") && path.endsWith(".db")) {
                        snapshot = snapshot(context, file);
                        scratch = snapshot;
                        if (snapshot == null) {
                            snapshot = file;
                        }
                    }
                    File source = snapshot != null ? snapshot : file;
                    if (source != null && source.isFile() && source.length() > 0) {
                        copy(zip, path, source);
                        written++;
                    }
                    if (scratch != null && scratch.isFile()) {
                        //noinspection ResultOfMethodCallIgnored
                        scratch.delete();
                        scratch = null;
                    }
                    done++;
                }
                if (!cancelled) {
                    ExportProgress.step(files.size(), files.size() + 1, "备份说明");
                    ExportKit.writeEntry(zip, "备份说明.txt",
                            readme(context, appName, written, totalSize(files)).getBytes("UTF-8"));
                }
            } finally {
                zip.finish();
                zip.close();
            }
            if (cancelled) {
                sink.abort();
                return new ExportKit.Result(true, "已取消备份", "");
            }
            sink.finish();
            return new ExportKit.Result(true,
                    "已备份 " + written + " 个文件（" + size(totalSize(files)) + "）到 " + sink.path,
                    sink.path);
        } catch (Throwable t) {
            if (sink != null) sink.abort();
            return new ExportKit.Result(false, "备份失败：" + t.getMessage(), "");
        } finally {
            if (scratch != null && scratch.isFile()) {
                //noinspection ResultOfMethodCallIgnored
                scratch.delete();
            }
            ExportProgress.finish();
        }
    }

    private static void collect(File file, List<File> out) {
        if (file == null || !file.exists()) return;
        if (file.isFile()) {
            String name = file.getName();
            if (name.endsWith("-wal") || name.endsWith("-shm") || name.endsWith("-journal")) {
                return;
            }
            if (file.length() > 0) out.add(file);
            return;
        }
        File[] children = file.listFiles();
        if (children == null) return;
        for (File child : children) {
            collect(child, out);
        }
    }

    /** The archive name of a file below the app's data directory, or null if outside it. */
    private static String relative(File root, File file) {
        try {
            String base = root.getCanonicalPath() + File.separator;
            String path = file.getCanonicalPath();
            return path.startsWith(base) ? path.substring(base.length()).replace(File.separatorChar, '/') : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** A consistent copy of a live SQLite database; null when SQLite refuses, letting the caller copy the file. */
    private static File snapshot(Context context, File dbFile) {
        File tmp = new File(context.getCacheDir(), "backup-" + System.nanoTime() + ".db");
        SQLiteDatabase db = null;
        try {
            db = SQLiteDatabase.openDatabase(dbFile.getPath(), null, SQLiteDatabase.OPEN_READONLY);
        } catch (Throwable readOnly) {
            try {
                db = SQLiteDatabase.openDatabase(dbFile.getPath(), null, SQLiteDatabase.OPEN_READWRITE);
            } catch (Throwable openFailed) {
                return null;
            }
        }
        try {
            String escaped = tmp.getAbsolutePath().replace("'", "''");
            db.execSQL("VACUUM INTO '" + escaped + "'");
            return tmp.isFile() && tmp.length() > 0 ? tmp : null;
        } catch (Throwable t) {
            Main.log("database snapshot failed for " + dbFile.getName() + ": " + t);
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            return null;
        } finally {
            try { db.close(); } catch (Throwable ignored) { }
        }
    }

    private static void copy(ZipOutputStream zip, String name, File file) throws Exception {
        InputStream in = new FileInputStream(file);
        try {
            ZipEntry entry = new ZipEntry(name);
            if (isMedia(name)) {
                entry.setMethod(ZipEntry.STORED);
                entry.setSize(file.length());
                entry.setCompressedSize(file.length());
                entry.setCrc(crc(file));
            }
            zip.putNextEntry(entry);
            int read;
            while ((read = in.read(BUFFER)) > 0) {
                zip.write(BUFFER, 0, read);
            }
            zip.closeEntry();
        } finally {
            in.close();
        }
    }

    private static boolean isMedia(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png")
                || lower.endsWith(".webp") || lower.endsWith(".gif") || lower.endsWith(".mp4")
                || lower.endsWith(".mp3") || lower.endsWith(".ogg") || lower.endsWith(".m4a")
                || lower.endsWith(".zip") || lower.endsWith(".apk");
    }

    private static long crc(File file) throws Exception {
        java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        InputStream in = new FileInputStream(file);
        try {
            byte[] buffer = new byte[32 * 1024];
            int read;
            while ((read = in.read(buffer)) > 0) {
                crc.update(buffer, 0, read);
            }
        } finally {
            in.close();
        }
        return crc.getValue();
    }

    private static long totalSize(List<File> files) {
        long total = 0;
        for (File file : files) total += file.length();
        return total;
    }

    private static String size(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
    }

    private static String readme(Context context, String appName, int files, long bytes) {
        StringBuilder sb = new StringBuilder();
        sb.append("ColorOS ").append(appName).append(" 应用数据备份\n");
        sb.append("==============================\n\n");
        sb.append("导出时间：").append(ExportKit.time(System.currentTimeMillis())).append('\n');
        sb.append("导出工具：素笺（note-watermark）\n");
        sb.append("应用：").append(context.getPackageName()).append('\n');
        sb.append("文件数：").append(files).append('\n');
        sb.append("备份大小：").append(size(bytes)).append('\n');
        sb.append("\n内容：\n");
        sb.append("  databases/     SQLite 数据库（VACUUM INTO 一致性快照）\n");
        sb.append("  files/         笔记、附件、字体与应用文件\n");
        sb.append("  shared_prefs/  应用设置\n");
        sb.append("  no_backup/     应用保留的其他数据\n");
        sb.append("\n恢复：\n");
        sb.append("  需要 root。先强制停止应用，解压后把每个目录放回 /data/data/")
                .append(context.getPackageName()).append('/');
        sb.append("，再执行 chown -R ").append(context.getApplicationInfo().uid)
                .append(':').append(context.getApplicationInfo().uid)
                .append(" /data/data/").append(context.getPackageName()).append('\n');
        sb.append("  恢复前建议保留当前数据的一份副本。\n");
        return sb.toString();
    }

}
