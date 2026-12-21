package com.jy.notewatermark;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Live state of the one export or backup running inside a notes app process. The
 * settings screen polls it through the app's own bridge provider and can ask the
 * worker to stop between notes; it is deliberately plain state, no Android imports.
 */
final class ExportProgress {
    private static final AtomicBoolean RUNNING = new AtomicBoolean(false);
    private static final AtomicBoolean CANCELLED = new AtomicBoolean(false);
    private static volatile int index, total;
    private static volatile String title = "";

    private ExportProgress() {
    }

    /** Claims the process-wide slot; false when another job is already running. */
    static boolean begin(int count) {
        if (!RUNNING.compareAndSet(false, true)) {
            return false;
        }
        CANCELLED.set(false);
        index = 0;
        total = Math.max(0, count);
        title = "";
        return true;
    }

    static void step(int done, int count, String label) {
        index = Math.max(0, done);
        total = Math.max(0, count);
        title = label == null ? "" : label;
    }

    static void finish() {
        RUNNING.set(false);
        CANCELLED.set(false);
        index = 0;
        total = 0;
        title = "";
    }

    static boolean running() {
        return RUNNING.get();
    }

    static boolean cancelled() {
        return CANCELLED.get();
    }

    static void cancel() {
        if (RUNNING.get()) {
            CANCELLED.set(true);
            title = "正在取消…";
        }
    }

    static int index() {
        return index;
    }

    static int total() {
        return total;
    }

    static String title() {
        return title;
    }

    static Object[] snapshot() {
        return new Object[] {
                RUNNING.get() ? 1 : 0,
                index,
                total,
                title,
                CANCELLED.get() ? 1 : 0,
        };
    }
}
