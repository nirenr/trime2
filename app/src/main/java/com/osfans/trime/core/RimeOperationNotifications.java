/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.core;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import com.osfans.trime.R;
import com.osfans.trime.BuildConfig;
import com.osfans.trime.Config;
import com.osfans.trime.dialog.RimeOperationActivity;
import com.osfans.trime.logs.SavedLogStore;
import com.google.gson.Gson;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Shows the current librime task and stage in one ongoing notification. */
public final class RimeOperationNotifications implements RimeOperationController.Task {
    private static final int DEPLOY_ID = 1001;
    private static final int SYNC_ID = 1002;
    private static final String DEPLOY_CHANNEL = "rime_deploy_channel";
    private static final String SYNC_CHANNEL = "rime_user_data_sync";
    private static final Pattern TASK_COUNTS = Pattern.compile(
            "^(\\d+) tasks ran: (\\d+) success, (\\d+) failure\\.$");
    private static final Map<String, RimeOperationNotifications> RECENT = new LinkedHashMap<>();
    private static final ExecutorService HISTORY_IO = Executors.newSingleThreadExecutor();
    private static final Gson JSON = new Gson();
    // Accessed only on the main thread. Old windows must not cancel a newer task's notification.
    private static final RimeOperationNotifications[] NOTIFICATION_OWNERS = new RimeOperationNotifications[2];

    private final Context context;
    private final boolean synchronization;
    private final String group;
    private final long startedAt = System.currentTimeMillis();
    private final long startedElapsed = SystemClock.elapsedRealtime();
    private final RimeOperationLog log;
    private final String id;
    private final CopyOnWriteArrayList<Runnable> observers = new CopyOnWriteArrayList<>();
    private final RimeOperationNoticeState notice = new RimeOperationNoticeState();
    private long savedRevision = -1;
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean active = true;
    private boolean started;
    private SavedLogStore.Session fileLog;
    private boolean success;
    private volatile String stage;
    private volatile long stageStarted = startedElapsed;
    private int[] taskCounts;
    private final ArrayList<String> failures = new ArrayList<>();
    private boolean refreshScheduled;
    private volatile long lastPublished;
    private final Runnable refresh = () -> {
        synchronized (this) { refreshScheduled = false; }
        if (active) publishOnMain(true, "");
    };
    private final Runnable heartbeat = new Runnable() {
        @Override public void run() {
            if (!active) return;
            if (NOTIFICATION_OWNERS[synchronization ? 1 : 0] != RimeOperationNotifications.this) {
                finished(false, "任务已被新的通知替换，已停止跟踪");
                return;
            }
            publishOnMain(true, "");
            if (active) main.postDelayed(this, 5000);
        }
    };

    private RimeOperationNotifications(Context context, boolean synchronization, String group) {
        this.context = context.getApplicationContext();
        this.synchronization = synchronization;
        this.group = group == null ? "" : group;
        this.stage = synchronization ? "等待同步任务开始" : "等待部署任务开始";
        id = UUID.randomUUID().toString();
        log = new RimeOperationLog(id, this.group, synchronization, startedAt, startedElapsed);
    }

    private RimeOperationNotifications(Context context, RimeOperationLog.Snapshot saved) {
        this.context = context.getApplicationContext(); synchronization = saved.synchronization;
        group = saved.group; id = saved.id;
        log = RimeOperationLog.restore(saved, SystemClock.elapsedRealtime());
        RimeOperationLog.Snapshot restored = log.snapshot(SystemClock.elapsedRealtime());
        active = false; success = restored.success; stage = restored.stage;
        notice.finish(restored.elapsed);
    }

    public static RimeOperationNotifications deployment(Context context, String group) {
        return new RimeOperationNotifications(context, false, group);
    }

    public static RimeOperationNotifications synchronization(Context context, String group) {
        return new RimeOperationNotifications(context, true, group);
    }

    public boolean isActive() { return active; }
    public boolean isSynchronization() { return synchronization; }
    public String getId() { return id; }
    public RimeOperationLog.Snapshot snapshot() { return log.snapshot(SystemClock.elapsedRealtime()); }
    public void addObserver(Runnable observer) { observers.addIfAbsent(observer); }
    public void removeObserver(Runnable observer) { observers.remove(observer); }

    public void setProgressVisible(Object window, boolean visible) {
        Runnable work = () -> {
            if (notice.visible(window, visible)) cancelNotification();
        };
        if (Looper.myLooper() == Looper.getMainLooper()) work.run(); else main.post(work);
    }

    private static RimeOperationLog.Snapshot readHistory(File file, String id) {
        if (!file.isFile() || file.length() > 1024 * 1024) return null;
        try (InputStreamReader input = new InputStreamReader(new FileInputStream(file), "UTF-8")) {
            RimeOperationLog.Snapshot saved = JSON.fromJson(input, RimeOperationLog.Snapshot.class);
            if (saved != null && id.equals(saved.id) && saved.entries != null
                    && saved.entries.size() <= 300 && saved.group != null && saved.stage != null
                    && saved.summary != null && saved.details != null
                    && saved.entries.stream().allMatch(entry -> entry != null
                            && entry.kind != null && entry.text != null)) return saved;
        } catch (Exception e) { Log.w("RimeOperation", "Unable to read task history", e); }
        return null;
    }

    /** Saved results remain accessible even after their notification has been removed. */
    public static void listHistory(Context context, Consumer<List<RimeOperationLog.Snapshot>> result) {
        Context application = context.getApplicationContext();
        Handler main = new Handler(Looper.getMainLooper());
        HISTORY_IO.execute(() -> {
            Map<String, RimeOperationLog.Snapshot> history = new LinkedHashMap<>();
            File[] files = historyDirectory(application).listFiles((dir, name) -> name.matches("[a-f0-9-]{36}\\.json"));
            if (files != null) {
                Arrays.sort(files, Comparator.comparingLong(File::lastModified).reversed());
                for (int i = 0; i < Math.min(8, files.length); i++) {
                    String id = files[i].getName().replace(".json", "");
                    RimeOperationLog.Snapshot saved = readHistory(files[i], id);
                    if (saved != null) history.put(id, RimeOperationLog.restore(saved,
                            SystemClock.elapsedRealtime()).snapshot(SystemClock.elapsedRealtime()));
                }
            }
            main.post(() -> {
                synchronized (RECENT) {
                    for (RimeOperationNotifications operation : RECENT.values())
                        history.put(operation.id, operation.snapshot());
                }
                List<RimeOperationLog.Snapshot> snapshots = new ArrayList<>(history.values());
                snapshots.sort(Comparator.comparingLong((RimeOperationLog.Snapshot item) -> item.startedAt).reversed());
                result.accept(snapshots);
            });
        });
    }

    public static void find(Context context, String id, Consumer<RimeOperationNotifications> result) {
        Handler main = new Handler(Looper.getMainLooper());
        if (id == null || !id.matches("[a-f0-9-]{36}")) { main.post(() -> result.accept(null)); return; }
        synchronized (RECENT) {
            RimeOperationNotifications found = RECENT.get(id);
            if (found != null) { main.post(() -> result.accept(found)); return; }
        }
        Context application = context.getApplicationContext();
        HISTORY_IO.execute(() -> {
            RimeOperationNotifications restored = null;
            File file = new File(historyDirectory(application), id + ".json");
            RimeOperationLog.Snapshot saved = readHistory(file, id);
            if (saved != null) restored = new RimeOperationNotifications(application, saved);
            final RimeOperationNotifications loaded = restored;
            main.post(() -> {
                RimeOperationNotifications selected;
                synchronized (RECENT) {
                    selected = RECENT.get(id);
                    if (selected == null && loaded != null) { selected = loaded; remember(loaded); }
                }
                result.accept(selected);
            });
        });
    }

    private static void remember(RimeOperationNotifications operation) {
        synchronized (RECENT) {
            RECENT.put(operation.id, operation);
            for (String key : new ArrayList<>(RECENT.keySet())) {
                if (RECENT.size() <= 8) break;
                if (!RECENT.get(key).active) RECENT.remove(key);
            }
        }
    }

    private static File historyDirectory(Context context) {
        return new File(context.getFilesDir(), "rime-operation-history");
    }

    private void changed() {
        RimeOperationLog.Snapshot current = snapshot();
        for (Runnable observer : observers) {
            try { observer.run(); }
            catch (RuntimeException e) { Log.w("RimeOperation", "Unable to update task window", e); }
        }
        if (savedRevision == current.revision) return;
        savedRevision = current.revision;
        HISTORY_IO.execute(() -> {
            File directory = historyDirectory(context);
            if (!directory.isDirectory() && !directory.mkdirs()) return;
            File temporary = new File(directory, id + ".tmp"), target = new File(directory, id + ".json");
            try (OutputStreamWriter output = new OutputStreamWriter(new FileOutputStream(temporary), "UTF-8")) {
                JSON.toJson(current, output);
            } catch (Exception e) { Log.w("RimeOperation", "Unable to save task history", e); return; }
            if (!temporary.renameTo(target)) { temporary.delete(); return; }
            File[] files = directory.listFiles((dir, name) -> name.endsWith(".json"));
            if (files == null || files.length <= 8) return;
            Arrays.sort(files, Comparator.comparingLong(File::lastModified).reversed());
            for (int i = 8; i < files.length; i++) {
                String key = files[i].getName().replace(".json", "");
                synchronized (RECENT) {
                    RimeOperationNotifications pending = RECENT.get(key);
                    if (pending == null || !pending.active) files[i].delete();
                }
            }
        });
    }

    /** Remove only unfinished notifications left by an earlier application process. */
    public static void clearStaleNotifications(Context context) {
        if (Build.VERSION.SDK_INT < 23) return;
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
                if (manager == null) return;
                for (android.service.notification.StatusBarNotification posted : manager.getActiveNotifications()) {
                    int slot = posted.getId() == DEPLOY_ID ? 0 : posted.getId() == SYNC_ID ? 1 : -1;
                    if (slot >= 0 && NOTIFICATION_OWNERS[slot] == null
                            && (posted.getNotification().flags & Notification.FLAG_ONGOING_EVENT) != 0) {
                        manager.cancel(posted.getTag(), posted.getId());
                    }
                }
            } catch (RuntimeException e) { Log.w("RimeOperation", "Unable to clear interrupted notification", e); }
        });
    }

    public synchronized void started() {
        if (started || !active) return;
        started = true;
        startFileLog();
        remember(this);
        Runnable work = () -> {
            int slot = synchronization ? 1 : 0;
            RimeOperationNotifications previous = NOTIFICATION_OWNERS[slot];
            NOTIFICATION_OWNERS[slot] = this;
            if (previous != null && previous != this) {
                previous.finished(false, "任务已被新的通知替换，已停止跟踪");
            }
            publishOnMain(true, "");
            if (active) main.postDelayed(heartbeat, 5000);
        };
        if (Looper.myLooper() == Looper.getMainLooper()) work.run(); else main.post(work);
    }

    private void startFileLog() {
        if (fileLog != null) return;
        fileLog = SavedLogStore.start(() -> new File(Config.getDataDir(), "logs"),
                synchronization ? "sync" : "deploy",
                (synchronization ? "Rime 用户词库同步日志" : "Rime 部署日志")
                        + "\n软件版本：" + BuildConfig.VERSION_NAME + "\n方案组：" + group + "\n任务 ID：" + id,
                error -> Log.w("RimeOperation", "Unable to save engine log", error));
    }

    public synchronized void stage(String next) {
        stage(next, RimeOperationLog.Kind.RUNNING);
    }

    private synchronized void stage(String next, RimeOperationLog.Kind kind) {
        if (next == null || next.isEmpty() || !active || next.equals(stage)) return;
        stage = next;
        stageStarted = SystemClock.elapsedRealtime();
        log.stage(next, kind, stageStarted);
        if (fileLog != null) {
            String level = kind == RimeOperationLog.Kind.ERROR || kind == RimeOperationLog.Kind.FAILED ? "E"
                    : kind == RimeOperationLog.Kind.WARNING ? "W" : "I";
            fileLog.append(level + " [阶段] " + next);
        }
        if (!refreshScheduled) {
            refreshScheduled = true;
            main.postDelayed(refresh, Math.max(0, 500 - (SystemClock.elapsedRealtime() - lastPublished)));
        }
    }

    private synchronized void event(String message, RimeOperationLog.Kind kind) {
        if (message == null || message.isEmpty() || !active) return;
        log.event(message, kind, SystemClock.elapsedRealtime());
        changed();
    }

    /** Also accepts stage-only events from older native libraries. */
    public synchronized void onEngineLog(String message) {
        onEngineLog(message, false);
    }

    /** Keep native errors even when they are not recognized progress stages. */
    public synchronized void onEngineLog(String message, boolean error) {
        onEngineLog(message, error, error ? "E" : "I", true);
    }

    public synchronized void onEngineLog(String message, boolean error, String source, boolean progress) {
        if (!active) return;
        if (message == null || message.trim().isEmpty()) return;
        if (fileLog != null) fileLog.append(source + " " + message);
        if (!progress) return;
        message = message.trim();
        int[] counts = taskCounts(message);
        if (counts != null) taskCounts = counts;
        String advisory = RimeOperationLog.advisoryForEngineError(message);
        if (advisory != null) {
            event(advisory, RimeOperationLog.Kind.WARNING);
            return;
        }
        if (RimeOperationLog.isExpectedWorkspaceConfigProbe(message)) return;
        if (source != null && (source.equals("W") || source.startsWith("W "))) {
            event("引擎警告：" + message, RimeOperationLog.Kind.WARNING);
            return;
        }
        String failure = failureForLog(message);
        if (failure == null && error && counts == null) failure = "引擎错误：" + message;
        if (failure != null) {
            if (failure.length() > 1600) failure = failure.substring(0, 1600) + "…";
            if (!failures.contains(failure) && failures.size() < 8) failures.add(failure);
            stage(failure, RimeOperationLog.Kind.ERROR);
            return;
        }
        String next = stageForLog(message);
        if (next != null) {
            stage(next, recordKind(message));
        }
    }

    static String failureForLog(String message) {
        if (message.startsWith("unit '") && message.endsWith("' failed to compile."))
            return "方案词典编译失败：" + quoted(message) + "。\n" + message;
        if (message.startsWith("Error opening db '")) {
            return "无法打开用户词典「" + quoted(message) + "」"
                    + (message.contains("read-only") ? "进行只读备份" : "") + "。\n" + message;
        }
        if (message.startsWith("error backing up user dict '"))
            return "用户词典「" + quoted(message) + "」备份失败。\n" + message;
        if (message.startsWith("failed to merge snapshot file:"))
            return "合并词库快照失败：" + tail(message, "failed to merge snapshot file:");
        if (message.startsWith("error creating directory '"))
            return "无法创建目录：" + message;
        if (message.startsWith("failed to create snapshot file '"))
            return "无法写入词库快照：" + message;
        if (message.startsWith("Error deploying:") || message.startsWith("failed to ")
                || message.startsWith("error backing up")) return "引擎错误：" + message;
        return null;
    }

    static RimeOperationLog.Kind recordKind(String message) {
        int[] counts = taskCounts(message);
        if (counts != null) return counts[1] > 0 ? RimeOperationLog.Kind.FAILED : RimeOperationLog.Kind.COMPLETED;
        if (message.startsWith("finished updating schemas:")) {
            return message.matches("finished updating schemas: \\d+ success, 0 failure\\.")
                    ? RimeOperationLog.Kind.COMPLETED : RimeOperationLog.Kind.FAILED;
        }
        if (message.startsWith("backed up ") && message.contains(" failed,")) {
            return message.contains(", 0 failed,") ? RimeOperationLog.Kind.COMPLETED : RimeOperationLog.Kind.FAILED;
        }
        if (message.contains("failed") || message.contains("Error deploying:") || message.contains("error backing up")) {
            return RimeOperationLog.Kind.FAILED;
        }
        return message.contains("' is ready") ? RimeOperationLog.Kind.COMPLETED : RimeOperationLog.Kind.RUNNING;
    }

    public synchronized void finished(boolean success, String details) {
        if (!active) return;
        this.success = success;
        active = false;
        main.removeCallbacks(refresh);
        main.removeCallbacks(heartbeat);
        String title = synchronization
                ? (success ? "用户词库同步完成" : "用户词库同步失败")
                : (success ? "Rime 部署完成" : "Rime 部署失败");
        long seconds = Math.max(0, (SystemClock.elapsedRealtime() - startedElapsed) / 1000);
        String resultDetails = details == null ? "" : details;
        if (!success && !failures.isEmpty()) {
            resultDetails = "失败原因：\n" + String.join("\n\n", failures)
                    + (resultDetails.isEmpty() ? "" : "\n\n" + resultDetails);
        }
        long finishedElapsed = SystemClock.elapsedRealtime();
        notice.finish(finishedElapsed - startedElapsed);
        log.finish(success, resultSummary(taskCounts, success), resultDetails, finishedElapsed);
        startFileLog();
        fileLog.finish((success ? "I" : "E") + " [结果] " + title + "\n" + resultSummary(taskCounts, success)
                + "\n总耗时：" + seconds + " 秒\n" + resultDetails);
        publish(false, title + "\n" + resultSummary(taskCounts, success) + "\n总耗时：" + seconds + " 秒");
    }

    /** librime reports real task totals before sending its terminal deployment event. */
    static int[] taskCounts(String message) {
        if (message == null) return null;
        Matcher matcher = TASK_COUNTS.matcher(message.trim());
        if (!matcher.matches()) return null;
        try {
            int total = Integer.parseInt(matcher.group(1));
            int succeeded = Integer.parseInt(matcher.group(2));
            int failed = Integer.parseInt(matcher.group(3));
            return (long) succeeded + failed == total ? new int[]{succeeded, failed} : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    static String resultSummary(int[] counts, boolean success) {
        if (counts != null && success == (counts[1] == 0)) {
            return "引擎任务：成功 " + counts[0] + " 项，失败 " + counts[1] + " 项";
        }
        // No engine totals, or a later session restore failed: report the whole operation.
        return "本次操作：成功 " + (success ? 1 : 0) + " 次，失败 " + (success ? 0 : 1) + " 次";
    }

    static String stageForLog(String message) {
        if (message == null || message.isEmpty()) return null;
        String text = message.trim();
        if (text.contains("updating rime installation info")) return "更新引擎安装信息";
        if (text.contains("creating installation info")) return "创建引擎安装信息";
        if (text.contains("changes detected; starting maintenance")) return "检测到配置变化，准备维护引擎";
        if (text.contains("running deployment tasks")) return "开始执行引擎任务";
        if (text.contains("starting work thread for ")) return "启动引擎后台任务";
        if (text.contains("updating workspace.")) return "读取配置并更新方案";
        if (text.contains("updating schemas.")) return "加载并编译方案列表";
        if (text.startsWith("schema: ")) return "正在处理方案：" + tail(text, "schema: ");
        if (text.startsWith("compiling unit '")) return "正在编译方案词典：" + quoted(text);
        if (text.startsWith("unit '") && text.endsWith("' is ready.")) return "方案词典编译完成：" + quoted(text);
        if (text.contains("preparing dictionary '")) return "正在编译词典：" + quoted(text);
        if (text.startsWith("compiling dictionary for ")) return "编译方案词典：" + fileName(tail(text, "compiling dictionary for "));
        if (text.startsWith("building table: ")) return "构建词典索引：" + fileName(tail(text, "building table: "));
        if (text.startsWith("collecting entries from ")) return "读取词库：" + fileName(tail(text, "collecting entries from "));
        if (text.startsWith("loading preset vocabulary: ")) return "读取预设词汇：" + fileName(tail(text, "loading preset vocabulary: "));
        if (text.startsWith("Pass ") && text.contains(" entries collected.")) return "收集词条：已读取 " + digitsAfter(text, "total ") + " 条";
        if (text.startsWith("num of entries to encode: ")) return "编码词条：" + tail(text, "num of entries to encode: ") + " 条";
        if (text.startsWith("building prism")) return "生成拼写索引";
        if (text.startsWith("rebuilding pack '")) return "构建词库分包：" + quoted(text);
        if (text.contains("dictionary '") && text.contains("' is ready")) return "词典已就绪：" + quoted(text);
        if (text.startsWith("finished updating schemas:")) return "方案处理结束：" + summary(tail(text, "finished updating schemas:"));
        if (text.contains("upgrading user dict '")) return "正在升级用户词典：" + quoted(text);
        if (text.contains("skip backing up config files because it's disabled.")) return "配置已关闭备份，跳过此步骤";
        if (text.contains("backing up config files.")) return "备份用户配置";
        if (text.startsWith("backed up ") && text.contains(" config files")) return "用户配置备份结束：写入 " + digitsAfter(text, "backed up ") + " 个文件";
        if (text.startsWith("backing up userdb '") || text.startsWith("backing up db '")) return "生成本机词库快照：" + quoted(text);
        if (text.startsWith("restoring userdb '")) return "读取设备词库快照";
        if (text.startsWith("synchronizing ") && text.contains(" user dicts.")) return "准备同步" + tail(text, "synchronizing ").replace(" user dicts.", " 个用户词典");
        if (text.contains("synchronize user dict '")) return "正在同步用户词典：" + quoted(text);
        if (text.contains("merging snapshot file:")) return "正在合并其他设备的词库快照";
        if (text.contains("merging '") && text.contains(" into userdb '")) return "正在将设备词库合并到：" + after(text, "into userdb '");
        if (text.startsWith("failed synchronizing ")) return "部分用户词典同步失败：" + tail(text, "failed synchronizing ").replace(" user dicts.", " 个词典");
        if (text.contains("clean up trash.")) return "清理旧数据";
        if (text.startsWith("moved ") && text.contains(" files to ")) return "已清理 " + digitsAfter(text, "moved ") + " 个旧文件";
        if (text.contains("tasks ran:")) return "引擎任务结束：" + summary(tail(text, "tasks ran:"));
        if (text.contains("Error deploying:") || text.startsWith("failed to ") || text.startsWith("error backing up") || text.contains("failed to compile")) return "引擎遇到问题，正在收尾";
        return null;
    }

    private static String fileName(String path) {
        String cleaned = path.replace('\\', '/').replace("\"", "");
        return cleaned.substring(cleaned.lastIndexOf('/') + 1);
    }

    private static String digitsAfter(String text, String marker) {
        String value = tail(text, marker);
        int end = 0;
        while (end < value.length() && Character.isDigit(value.charAt(end))) end++;
        return end == 0 ? "0" : value.substring(0, end);
    }

    private static String summary(String text) {
        return text.replace("success", "成功").replace("failure", "失败").replace(".", "");
    }

    private static String quoted(String text) {
        int start = text.indexOf('\'');
        if (start < 0) return text;
        int end = text.indexOf('\'', start + 1);
        return end < 0 ? text.substring(start + 1) : text.substring(start + 1, end);
    }

    private static String after(String text, String marker) {
        int start = text.indexOf(marker);
        if (start < 0) return text;
        int end = text.indexOf('\'', start + marker.length());
        return end < 0 ? text.substring(start + marker.length()) : text.substring(start + marker.length(), end);
    }

    private static String tail(String text, String marker) {
        int start = text.indexOf(marker);
        return start < 0 ? text : text.substring(start + marker.length()).trim();
    }

    private void publish(boolean ongoing, String terminalDetails) {
        Runnable work = () -> publishOnMain(ongoing, terminalDetails);
        if (Looper.myLooper() == Looper.getMainLooper()) work.run();
        else main.post(work);
    }

    private void publishOnMain(boolean ongoing, String terminalDetails) {
        if (ongoing != active) return;
        changed();
        lastPublished = SystemClock.elapsedRealtime();
        if (NOTIFICATION_OWNERS[synchronization ? 1 : 0] != this) return;
        if (!ongoing && notice.removeResult()) { cancelNotification(); return; }
        try {
            NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager == null) return;
            String channel = synchronization ? SYNC_CHANNEL : DEPLOY_CHANNEL;
            int id = synchronization ? SYNC_ID : DEPLOY_ID;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel notificationChannel = new NotificationChannel(channel,
                        synchronization ? "用户词库同步" : "Rime 引擎任务", NotificationManager.IMPORTANCE_LOW);
                notificationChannel.setDescription("显示 Rime 引擎当前处理阶段及任务结果");
                notificationChannel.setSound(null, null);
                notificationChannel.enableVibration(false);
                notificationChannel.setShowBadge(false);
                manager.createNotificationChannel(notificationChannel);
            }
            if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) return;
            if (Build.VERSION.SDK_INT >= 24 && !manager.areNotificationsEnabled()) return;

            int titleEnd = terminalDetails.indexOf('\n');
            String title = ongoing ? (synchronization ? "正在同步用户词库" : "Rime 正在部署")
                    : terminalDetails.substring(0, titleEnd >= 0 ? titleEnd : terminalDetails.length());
            String resultDetails = ongoing ? "" : (titleEnd < 0 ? "" : terminalDetails.substring(titleEnd + 1));
            String stageText = "当前步骤：" + stage;
            String groupText = group.isEmpty() ? "" : "方案组：" + group + "\n";
            String body = ongoing ? groupText + stageText + "\n本步骤已用："
                    + Math.max(0, (SystemClock.elapsedRealtime() - stageStarted) / 1000) + " 秒"
                    : groupText + resultDetails;
            Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? new Notification.Builder(context, channel) : new Notification.Builder(context);
            builder.setSmallIcon(ongoing ? R.drawable.ic_baseline_sync_24
                            : (success ? R.drawable.ic_baseline_check_circle_24 : R.drawable.ic_baseline_warning_24))
                    .setContentTitle(title)
                    .setContentText(ongoing ? stageText : resultDetails.replace('\n', ' '))
                    .setStyle(new Notification.BigTextStyle().bigText(body))
                    .setCategory(ongoing ? Notification.CATEGORY_PROGRESS : Notification.CATEGORY_STATUS)
                    .setPriority(Notification.PRIORITY_LOW)
                    .setVisibility(Notification.VISIBILITY_PRIVATE)
                    .setOngoing(ongoing)
                    .setAutoCancel(!ongoing)
                    .setOnlyAlertOnce(true)
                    .setProgress(0, 0, ongoing)
                    .setUsesChronometer(ongoing)
                    .setWhen(ongoing ? startedAt : System.currentTimeMillis());
            Intent launch = new Intent(context, RimeOperationActivity.class)
                    .setData(Uri.parse("rime-operation:" + this.id))
                    .putExtra(RimeOperationActivity.EXTRA_OPERATION_ID, this.id)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
            builder.setContentIntent(PendingIntent.getActivity(context, id, launch, flags));
            manager.notify(id, builder.build());
        } catch (RuntimeException e) {
            Log.w("RimeOperation", "Unable to publish engine progress notification", e);
        }
    }

    private void cancelNotification() {
        if (NOTIFICATION_OWNERS[synchronization ? 1 : 0] != this) return;
        try {
            NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager != null) manager.cancel(synchronization ? SYNC_ID : DEPLOY_ID);
        } catch (RuntimeException e) {
            Log.w("RimeOperation", "Unable to remove engine progress notification", e);
        }
    }
}
