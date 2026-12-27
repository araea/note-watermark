package com.jy.notewatermark;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** What both exporters share: where the archive goes, how names are cleaned, how entries are written. */
final class ExportKit {
    static final String UNTITLED = "无标题";
    static final int TITLE_LIMIT = 30;

    /** The outcome the settings screen shows, and the path the archive landed on. */
    static final class Result {
        final boolean ok;
        final String message;
        final String path;

        Result(boolean ok, String message, String path) {
            this.ok = ok;
            this.message = message;
            this.path = path;
        }
    }

    private ExportKit() {
    }

    static String stamp() {
        return new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
    }

    // ------------------------------------------------------------ destination

    /** The zip in the shared Download folder, plus how to finish or drop it. */
    static final class Sink {
        OutputStream stream;
        String path;
        ContentResolver resolver;
        Uri uri;
        File file;

        void finish() throws Exception {
            stream.close();
            if (uri != null) {
                ContentValues values = new ContentValues();
                values.put(MediaStore.Downloads.IS_PENDING, 0);
                resolver.update(uri, values, null, null);
            }
        }

        void abort() {
            try {
                stream.close();
            } catch (Throwable ignored) {
                // the archive is being discarded anyway
            }
            if (uri != null) {
                try {
                    resolver.delete(uri, null, null);
                } catch (Throwable ignored) {
                    // a leftover pending entry is cleaned up by the system
                }
            } else if (file != null) {
                file.delete();
            }
        }
    }

    static Sink openDownload(Context context, String name) throws Exception {
        Sink sink = new Sink();
        if (Build.VERSION.SDK_INT >= 29) {
            // MediaStore lets an app drop its own file into Download with no
            // storage permission at all, which the notes apps do not hold.
            ContentValues values = new ContentValues();
            values.put(MediaStore.Downloads.DISPLAY_NAME, name);
            values.put(MediaStore.Downloads.MIME_TYPE, "application/zip");
            values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
            values.put(MediaStore.Downloads.IS_PENDING, 1);
            ContentResolver resolver = context.getContentResolver();
            Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            if (uri != null) {
                OutputStream stream = resolver.openOutputStream(uri);
                if (stream != null) {
                    sink.resolver = resolver;
                    sink.uri = uri;
                    sink.stream = stream;
                    sink.path = Environment.DIRECTORY_DOWNLOADS + "/" + name;
                    return sink;
                }
                resolver.delete(uri, null, null);
            }
        }

        File dir = Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_DOWNLOADS);
        dir.mkdirs();
        File file = new File(dir, name);
        sink.file = file;
        sink.stream = new FileOutputStream(file);
        sink.path = file.getPath();
        return sink;
    }

    // ----------------------------------------------------------------- writing

    static void writeEntry(ZipOutputStream zip, String name, byte[] body) throws Exception {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(body);
        zip.closeEntry();
    }

    /**
     * Copies a file into the archive. Pictures and other already-compressed media are
     * stored as-is: deflating them burns CPU for no size gain, and a note archive with
     * many images finishes far sooner.
     */
    static void copyEntry(ZipOutputStream zip, String name, File file, byte[] buffer)
            throws Exception {
        boolean stored = isMedia(name);
        ZipEntry entry = new ZipEntry(name);
        if (stored) {
            entry.setMethod(ZipEntry.STORED);
            entry.setSize(file.length());
            entry.setCompressedSize(file.length());
            entry.setCrc(crc(file, buffer));
        }
        try (InputStream in = new FileInputStream(file)) {
            zip.putNextEntry(entry);
            int read;
            while ((read = in.read(buffer)) > 0) {
                zip.write(buffer, 0, read);
            }
            zip.closeEntry();
        }
    }

    static boolean isMedia(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png")
                || lower.endsWith(".webp") || lower.endsWith(".gif") || lower.endsWith(".bmp")
                || lower.endsWith(".heic") || lower.endsWith(".avif")
                || lower.endsWith(".mp4") || lower.endsWith(".mov") || lower.endsWith(".mkv")
                || lower.endsWith(".mp3") || lower.endsWith(".ogg") || lower.endsWith(".m4a")
                || lower.endsWith(".opus")
                || lower.endsWith(".zip") || lower.endsWith(".gz") || lower.endsWith(".apk")
                || lower.endsWith(".pdf");
    }

    private static long crc(File file, byte[] buffer) throws Exception {
        java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        try (InputStream in = new FileInputStream(file)) {
            int read;
            while ((read = in.read(buffer)) > 0) crc.update(buffer, 0, read);
        }
        return crc.getValue();
    }

    // ------------------------------------------------------------------ naming

    /** Keeps names usable on Windows, Linux and macOS alike. */
    static String sanitize(String value) {
        if (value == null) return UNTITLED;
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < 0x20 || c == 0x7f || "/\\:*?\"<>|".indexOf(c) >= 0) {
                sb.append(' ');
            } else {
                sb.append(c);
            }
        }
        String result = sb.toString().replaceAll("\\s+", " ").trim();
        // A trailing dot and Windows device names would break the archive on Windows.
        while (result.endsWith(".")) {
            result = result.substring(0, result.length() - 1).trim();
        }
        String upper = result.toUpperCase(Locale.ROOT);
        if (upper.matches("CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9]")) result = "_" + result;
        return result.length() > 0 ? result : UNTITLED;
    }

    /** Normalises line endings and drops trailing blank space from exported bodies. */
    static String normalizeBody(String value) {
        if (value == null) return "";
        String text = value.replace("\r\n", "\n").replace('\r', '\n');
        int end = text.length();
        while (end > 0) {
            char c = text.charAt(end - 1);
            if (c == '\n' || c == ' ' || c == '\t') end--;
            else break;
        }
        return text.substring(0, end);
    }

    static String fileTitle(String title) {
        String clean = sanitize(title);
        if (clean.length() > TITLE_LIMIT) {
            clean = clean.substring(0, TITLE_LIMIT);
        }
        clean = clean.trim();
        return clean.length() > 0 ? clean : UNTITLED;
    }

    static String escape(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    static String time(long millis) {
        if (millis <= 0) {
            return "-";
        }
        return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date(millis));
    }

    static String emptyIfNull(String value) {
        return value == null ? "" : value;
    }
}
