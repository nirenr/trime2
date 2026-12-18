/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Bounded task history, independent of any window or input method session. */
public final class RimeOperationLog {
    public enum Kind { RUNNING, EXECUTED, COMPLETED, FAILED, WARNING, ERROR, INFO }

    /** Configuration diagnostics; the native task result still decides deployment success. */
    static String advisoryForEngineError(String message) {
        if (message == null) return null;
        String text = message.trim();
        if ("Missing ascii bindings.".equals(text)) {
            return "配置提示：未找到 ASCII 模式切换键绑定；不影响部署，但相关快捷键可能不可用";
        }
        String patch = "unresolved dependency: Patch(";
        String pending = "unresolved dependency: PendingChild(";
        if (text.startsWith(patch) && text.endsWith(")")) {
            String reference = text.substring(patch.length(), text.length() - 1);
            if (reference.indexOf(':') > 0) {
                return "补丁引用未解析：" + describeConfigReference(reference)
                        + "。相关规则可能未生效，请检查引用节点是否存在、补丁与方案版本是否匹配";
            }
        }
        if (text.startsWith(pending) && text.endsWith(")")) {
            String reference = text.substring(pending.length(), text.length() - 1);
            if (reference.contains(".custom:/patch/") || reference.endsWith(".custom:/patch")) {
                return "补丁节点存在未解析的引用：" + describeConfigReference(reference)
                        + "。请检查该节点引用的配置规则";
            }
        }
        return null;
    }

    private static String describeConfigReference(String reference) {
        String value = reference.replace(" <optional>", "");
        int colon = value.indexOf(':');
        String file = value.substring(0, colon);
        return (file.endsWith(".yaml") ? file : file + ".yaml") + " → " + value.substring(colon + 1);
    }

    /**
     * Initial config lookups in an isolated deployment job probe files that are
     * intentionally absent (compiled outputs, optional resources and user state).
     * Keep these probes in the saved engine log without cluttering the task dialog.
     * Missing source configs must retain their warning severity.
     */
    static boolean isExpectedWorkspaceConfigProbe(String message) {
        if (message == null) return false;
        String text = message.trim();
        String prefix = "nonexistent config file '";
        String suffix = "'.";
        if (!text.startsWith(prefix) || !text.endsWith(suffix)) return false;
        String path = text.substring(prefix.length(), text.length() - suffix.length())
                .replace('\\', '/');
        return path.matches(".*/\\.trime-deploy/job-[0-9a-fA-F-]{36}/user/"
                + "(?:build/[^/]+\\.yaml|installation\\.yaml|user\\.yaml|grammar\\.yaml)");
    }

    public static final class Entry {
        public final long elapsed;
        public final Kind kind;
        public final String text;
        Entry(long elapsed, Kind kind, String text) {
            this.elapsed = elapsed; this.kind = kind; this.text = text;
        }
    }

    public static final class Snapshot {
        public final String id, group, stage, summary, details;
        public final boolean synchronization, active, success;
        public final long startedAt, elapsed, stageElapsed, revision;
        public final int omitted;
        public final List<Entry> entries;
        Snapshot(String id, String group, boolean synchronization, boolean active,
                 boolean success, long startedAt, long elapsed, long stageElapsed,
                 long revision, int omitted, String stage, String summary,
                 String details, List<Entry> entries) {
            this.id = id; this.group = group; this.synchronization = synchronization;
            this.active = active; this.success = success; this.startedAt = startedAt;
            this.elapsed = elapsed; this.stageElapsed = stageElapsed; this.revision = revision;
            this.omitted = omitted; this.stage = stage; this.summary = summary; this.details = details;
            this.entries = Collections.unmodifiableList(new ArrayList<>(entries));
        }
    }

    private static final int MAX_ENTRIES = 300;
    private final String id, group;
    private final boolean synchronization;
    private final long startedAt, startedElapsed;
    private final List<Entry> entries = new ArrayList<>();
    private boolean active = true, success;
    private String stage, summary = "", details = "";
    private long stageStarted, stoppedElapsed, revision;
    private int omitted;

    public RimeOperationLog(String id, String group, boolean synchronization,
                            long startedAt, long startedElapsed) {
        this.id = id; this.group = group; this.synchronization = synchronization;
        this.startedAt = startedAt; this.startedElapsed = startedElapsed;
        stage = synchronization ? "等待同步任务开始" : "等待部署任务开始";
        stageStarted = startedElapsed;
        append(new Entry(0, Kind.RUNNING, stage));
    }

    private RimeOperationLog(Snapshot saved, long now) {
        id = saved.id; group = saved.group; synchronization = saved.synchronization;
        startedAt = saved.startedAt; startedElapsed = now - Math.max(0, saved.elapsed);
        stageStarted = now - Math.max(0, saved.stageElapsed); stoppedElapsed = now;
        active = false; success = saved.success; stage = saved.stage;
        summary = saved.summary; details = saved.details; omitted = saved.omitted;
        revision = saved.revision;
        for (Entry entry : saved.entries) append(entry);
        if (saved.active) {
            endCurrent(); success = false;
            summary = "应用进程已结束，任务状态无法继续跟踪";
            details = "保留了上次执行记录，可确认当前词库状态后重新操作。";
            append(new Entry(saved.elapsed, Kind.INFO, summary));
        }
    }

    public static RimeOperationLog restore(Snapshot snapshot, long now) {
        return new RimeOperationLog(snapshot, now);
    }

    public synchronized void stage(String text, Kind kind, long now) {
        if (!active || text == null || text.isEmpty() || text.equals(stage)) return;
        endCurrent(); stage = text; stageStarted = now;
        append(new Entry(elapsed(now), kind, text));
    }

    /** Append a diagnostic without replacing the current deployment stage. */
    public synchronized void event(String text, Kind kind, long now) {
        if (!active || text == null || text.isEmpty()) return;
        append(new Entry(elapsed(now), kind, text));
    }

    public synchronized void finish(boolean success, String summary, String details, long now) {
        if (!active) return;
        endCurrent(); active = false; this.success = success;
        this.summary = summary; this.details = details == null ? "" : details;
        stoppedElapsed = now;
        append(new Entry(elapsed(now), success ? Kind.COMPLETED : Kind.FAILED, summary));
    }

    public synchronized Snapshot snapshot(long now) {
        long end = active ? now : stoppedElapsed;
        return new Snapshot(id, group, synchronization, active, success, startedAt,
                elapsed(end), Math.max(0, end - stageStarted), revision, omitted,
                stage, summary, details, entries);
    }

    private long elapsed(long now) { return Math.max(0, now - startedElapsed); }

    private void endCurrent() {
        if (entries.isEmpty()) return;
        Entry last = entries.get(entries.size() - 1);
        if (last.kind == Kind.RUNNING) {
            entries.set(entries.size() - 1, new Entry(last.elapsed, Kind.EXECUTED, last.text));
            revision++;
        }
    }

    private void append(Entry entry) {
        if (entries.size() >= MAX_ENTRIES) { entries.remove(0); omitted++; }
        entries.add(entry); revision++;
    }
}
