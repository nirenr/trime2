/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Bounded task history, independent of any window or input method session. */
public final class RimeOperationLog {
    public enum Kind { RUNNING, EXECUTED, COMPLETED, FAILED, INFO }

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
