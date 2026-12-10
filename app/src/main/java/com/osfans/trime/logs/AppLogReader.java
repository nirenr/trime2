/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.logs;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Bounded, read-only access to this application's recent logcat output and saved text logs. */
public final class AppLogReader {
    static final int MAX_BYTES = 512 * 1024;
    private static final int MAX_LINES = 2500;
    private static final Pattern THREADTIME = Pattern.compile(
            "^\\d{2}-\\d{2}\\s+\\d{2}:\\d{2}:\\d{2}\\.\\d+\\s+(\\d+)\\s+\\d+\\s+[VDIWEFAS]\\s+.*");
    private static final ScheduledThreadPoolExecutor TIMEOUTS = new ScheduledThreadPoolExecutor(1, work -> {
        Thread thread = new Thread(work, "log-reader-timeout"); thread.setDaemon(true); return thread;
    });
    static { TIMEOUTS.setRemoveOnCancelPolicy(true); }
    private AppLogReader() {}

    public static final class RuntimeLog {
        public final String text, source;
        RuntimeLog(String text, String source) { this.text = text; this.source = source; }
    }

    public static RuntimeLog runtime(int uid, int pid) throws IOException {
        try {
            return new RuntimeLog(capture(new String[]{"/system/bin/logcat", "-d", "-v", "threadtime",
                    "-b", "main", "-b", "system", "-b", "crash", "-t", "2500", "--uid=" + uid}, -1),
                    "本应用最近的运行与引擎日志 · 最多 2500 行；系统缓冲区会覆盖较早记录");
        } catch (IOException unsupported) {
            if (Thread.currentThread().isInterrupted()) throw unsupported;
            // Older Android builds may not implement --uid. Filter their output by our current PID.
            try {
                return new RuntimeLog(capture(new String[]{"/system/bin/logcat", "-d", "-v", "threadtime",
                        "-t", "2500"}, pid), "当前应用进程的最近日志 · 此系统不支持按应用读取历史进程日志");
            } catch (IOException fallback) {
                fallback.addSuppressed(unsupported); throw fallback;
            }
        }
    }

    private static String capture(String[] command, int pid) throws IOException {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        AtomicBoolean timedOut = new AtomicBoolean();
        ScheduledFuture<?> timeout = TIMEOUTS.schedule(() -> {
            timedOut.set(true); process.destroy();
        }, 8, TimeUnit.SECONDS);
        try {
            String output;
            try (BufferedReader input = new BufferedReader(new InputStreamReader(
                    process.getInputStream(), StandardCharsets.UTF_8))) {
                output = collect(input, pid);
            }
            if (Thread.currentThread().isInterrupted()) throw new IOException("日志读取已取消");
            if (timedOut.get()) throw new IOException("读取运行日志超时，请重试");
            if (process.waitFor() != 0) throw new IOException("系统未能读取运行日志："
                    + output.substring(0, Math.min(1000, output.length())));
            return output;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); throw new IOException("日志读取已取消", e);
        } finally { timeout.cancel(false); process.destroy(); }
    }

    static String collect(BufferedReader input, int pid) throws IOException {
        ArrayDeque<String> lines = new ArrayDeque<>();
        int characters = 0;
        boolean own = pid < 0;
        String line;
        while ((line = input.readLine()) != null) {
            if (Thread.currentThread().isInterrupted()) throw new IOException("日志读取已取消");
            if (line.startsWith("--------- beginning of")) continue;
            if (pid >= 0) {
                Matcher match = THREADTIME.matcher(line);
                if (match.matches()) own = match.group(1).equals(Integer.toString(pid));
            }
            if (!own) continue;
            if (line.length() > MAX_BYTES) line = line.substring(line.length() - MAX_BYTES);
            lines.addLast(line); characters += line.length() + 1;
            while (lines.size() > MAX_LINES || (characters > MAX_BYTES && lines.size() > 1))
                characters -= lines.removeFirst().length() + 1;
        }
        return String.join("\n", lines);
    }

    public static List<File> files(File directory) throws IOException {
        File root = directory.getCanonicalFile();
        List<File> logs = new ArrayList<>();
        if (!root.exists()) return logs;
        File[] files = root.listFiles();
        if (files == null) throw new IOException("无法读取日志目录，请检查文件访问权限");
        for (File file : files) {
            String name = file.getName().toLowerCase(java.util.Locale.ROOT);
            if (file.isFile() && (name.endsWith(".log") || name.endsWith(".txt") || name.contains(".log."))
                    && root.equals(file.getCanonicalFile().getParentFile())) logs.add(file);
        }
        logs.sort(Comparator.comparingLong(File::lastModified).reversed());
        return new ArrayList<>(logs.subList(0, Math.min(100, logs.size())));
    }

    public static String read(File directory, File file) throws IOException {
        if (!directory.getCanonicalFile().equals(file.getCanonicalFile().getParentFile()) || !file.isFile())
            throw new IOException("日志文件已移动或删除，请刷新列表");
        try (RandomAccessFile input = new RandomAccessFile(file, "r")) {
            long length = input.length(), start = Math.max(0, length - MAX_BYTES);
            input.seek(start);
            byte[] bytes = new byte[(int) (length - start)]; input.readFully(bytes);
            String text = new String(bytes, StandardCharsets.UTF_8);
            if (start > 0) {
                int newline = text.indexOf('\n');
                text = "… 文件较大，仅显示末尾 512 KB\n" + (newline < 0 ? text : text.substring(newline + 1));
            }
            return text;
        }
    }
}
