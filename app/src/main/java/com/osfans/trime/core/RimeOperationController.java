/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.core;

import java.util.function.Supplier;

/** Associates native callbacks with one operation, independently of input method listeners. */
final class RimeOperationController<T extends RimeOperationController.Task> {
    interface Task {
        boolean isActive();
        void finished(boolean success, String details);
    }

    static final class Operation<T> {
        final long id;
        final Object owner;
        final boolean synchronization;
        volatile T task;

        Operation(long id, Object owner, boolean synchronization, T task) {
            this.id = id;
            this.owner = owner;
            this.synchronization = synchronization;
            this.task = task;
        }
    }

    private long sequence;
    private Operation<T> current;

    synchronized Operation<T> begin(Object owner, boolean synchronization, T task) {
        if (current != null) finish(current.id, false, "任务已被新的引擎操作替换，已停止跟踪");
        current = new Operation<>(++sequence, owner, synchronization, task);
        return current;
    }

    synchronized Operation<T> current() { return current; }

    synchronized boolean matches(long id) { return current != null && current.id == id; }

    synchronized T task(long id) { return matches(id) ? current.task : null; }

    synchronized T attach(long id, Supplier<T> factory) {
        if (!matches(id)) return null;
        if (current.task == null) current.task = factory.get();
        return current.task;
    }

    synchronized boolean nativeFinished(long id, boolean success) {
        if (!matches(id)) return false;
        // Managed sync still has to restore the input session before reporting completion.
        if (!current.synchronization || current.owner == null) {
            finish(id, success, success ? "引擎任务全部完成" : "引擎任务失败，请检查执行记录");
        }
        return true;
    }

    synchronized void finish(long id, boolean success, String details) {
        if (!matches(id)) return;
        T task = current.task;
        current = null;
        if (task != null) task.finished(success, details);
    }

    synchronized void stop(Object owner, String details) {
        if (current != null && current.owner == owner) finish(current.id, false, details);
    }
}
