/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.logs;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Crash and engine logs share one retention policy. Engine callbacks only enqueue text. */
public final class SavedLogStore {
    public static final int MAX_FILES = 100;
    private static final Object FILE_LOCK = new Object();
    private static final Set<File> ACTIVE = new HashSet<>();
    private static final ScheduledExecutorService IO = Executors.newSingleThreadScheduledExecutor(work -> {
        Thread thread = new Thread(work, "saved-log-writer"); thread.setDaemon(true); return thread;
    });
    private static final ThreadLocal<SimpleDateFormat> CLOCK = ThreadLocal.withInitial(
            () -> new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT));
    private SavedLogStore() {}

    /** A crash must be written synchronously before the process is terminated. */
    public static File save(File directory, String prefix, String text) throws IOException {
        synchronized (FILE_LOCK) {
            File file = create(directory, prefix);
            try (FileOutputStream output = new FileOutputStream(file)) {
                output.write(text.getBytes(StandardCharsets.UTF_8));
            }
            trim(file.getParentFile());
            return file;
        }
    }

    public static Session start(Supplier<File> directory, String prefix, String header,
                                Consumer<Exception> failure) {
        return new Session(directory, prefix, header, failure);
    }

    /** Also applies the limit to pre-existing files when the log list is opened. */
    public static List<File> files(File directory) throws IOException {
        synchronized (FILE_LOCK) {
            File root = directory.getCanonicalFile();
            trim(root);
            List<File> files = list(root);
            return new ArrayList<>(files.subList(0, Math.min(MAX_FILES, files.size())));
        }
    }

    private static File create(File directory, String prefix) throws IOException {
        File root = directory.getCanonicalFile();
        if (!root.isDirectory() && !root.mkdirs()) throw new IOException("无法创建日志目录：" + root);
        String time = new SimpleDateFormat("yyyy-MM-dd-HH-mm-ss-SSS", Locale.ROOT).format(new Date());
        return File.createTempFile(prefix + "-" + time + "-", ".log", root);
    }

    private static List<File> list(File root) throws IOException {
        List<File> logs = new ArrayList<>();
        if (!root.exists()) return logs;
        File[] files = root.listFiles();
        if (files == null) throw new IOException("无法读取日志目录，请检查文件访问权限");
        for (File file : files) {
            String name = file.getName().toLowerCase(Locale.ROOT);
            if (file.isFile() && (name.endsWith(".log") || name.endsWith(".txt") || name.contains(".log."))
                    && root.equals(file.getCanonicalFile().getParentFile())) logs.add(file);
        }
        logs.sort(Comparator.comparingLong(File::lastModified).reversed().thenComparing(File::getName));
        return logs;
    }

    private static void trim(File root) throws IOException {
        List<File> files = list(root);
        int remaining = files.size();
        for (int i = files.size() - 1; remaining > MAX_FILES && i >= 0; i--) {
            File file = files.get(i);
            if (!ACTIVE.contains(file) && file.delete()) remaining--;
        }
    }

    public static final class Session {
        private final Supplier<File> directory;
        private final String prefix;
        private final Consumer<Exception> failure;
        private final StringBuilder pending = new StringBuilder();
        private ScheduledFuture<?> flush;
        private boolean closed, failed;
        // Only accessed by the single writer thread.
        private File file;
        private FileOutputStream output;
        private boolean completed;

        private Session(Supplier<File> directory, String prefix, String header, Consumer<Exception> failure) {
            this.directory = directory; this.prefix = prefix; this.failure = failure;
            append(header);
            synchronized (this) { schedule(0); }
        }

        public synchronized void append(String text) {
            if (closed || failed || text == null || text.isEmpty()) return;
            pending.append(CLOCK.get().format(new Date())).append(' ').append(text).append('\n');
            if (flush == null) schedule(250);
        }

        public synchronized void finish(String result) {
            if (closed || failed) return;
            append(result); closed = true;
            schedule(0);
        }

        private void schedule(long delay) {
            if (flush != null) flush.cancel(false);
            flush = IO.schedule(this::drain, delay, TimeUnit.MILLISECONDS);
        }

        private void drain() {
            String text; boolean closing;
            synchronized (this) {
                flush = null;
                if (failed || completed) return;
                text = pending.toString(); pending.setLength(0); closing = closed;
            }
            try {
                if (file == null) {
                    synchronized (FILE_LOCK) {
                        file = create(directory.get(), prefix); ACTIVE.add(file);
                        output = new FileOutputStream(file);
                        trim(file.getParentFile());
                    }
                }
                output.write(text.getBytes(StandardCharsets.UTF_8));
                output.flush();
                if (closing) {
                    synchronized (FILE_LOCK) {
                        output.close(); output = null; ACTIVE.remove(file); completed = true;
                        trim(file.getParentFile());
                    }
                }
            } catch (Exception error) {
                synchronized (this) { failed = true; pending.setLength(0); }
                synchronized (FILE_LOCK) {
                    if (output != null) try { output.close(); } catch (IOException ignored) {}
                    output = null; ACTIVE.remove(file);
                }
                try { failure.accept(error); } catch (RuntimeException ignored) {}
            }
        }
    }
}
