/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.core;

import java.util.function.Consumer;

/** Standalone regression runner; execute script/test-rime-operations.ps1 without Android. */
public final class RimeOperationRegression {
    private static int checks;

    private static void check(boolean value, String label) {
        checks++;
        if (!value) throw new AssertionError(label);
    }

    private static final class Task implements RimeOperationController.Task {
        boolean active = true, success;
        int finished;
        String details;
        public boolean isActive() { return active; }
        public void finished(boolean success, String details) {
            check(active, "a task must finish only once");
            active = false; this.success = success; this.details = details; finished++;
        }
    }

    private static void operations() throws Exception {
        RimeOperationController<Task> controller = new RimeOperationController<>();
        Object owner = new Object(), replacementOwner = new Object();
        Task old = new Task(), replacement = new Task();
        long oldId = controller.begin(owner, false, old).id;
        long replacementId = controller.begin(replacementOwner, false, replacement).id;
        check(!old.active && !old.success, "replacing an operation ends its old task");
        check(!controller.nativeFinished(oldId, true) && replacement.active, "late success cannot finish replacement");
        check(controller.attach(oldId, () -> { throw new AssertionError("stale factory called"); }) == null,
                "late start cannot recreate a replaced task");
        controller.stop(owner, "old service stopped");
        check(replacement.active, "destroying an old service preserves the new service's task");
        check(controller.nativeFinished(replacementId, true) && replacement.success, "matching success completes");
        check(!controller.nativeFinished(replacementId, false) && replacement.finished == 1, "duplicate terminal ignored");
        check(controller.current() == null, "completed operation releases ownership");

        Task failed = new Task();
        long failedId = controller.begin(owner, false, failed).id;
        controller.nativeFinished(failedId, false);
        check(!failed.active && !failed.success, "matching failure completes");

        Task stopped = new Task();
        controller.begin(owner, false, stopped);
        controller.stop(owner, "engine stopped");
        check(!stopped.active && stopped.details.equals("engine stopped"), "engine shutdown completes without callback");

        Task sync = new Task();
        long syncId = controller.begin(owner, true, sync).id;
        controller.nativeFinished(syncId, true);
        check(sync.active, "managed sync waits for input session restoration");
        controller.finish(syncId, false, "restore failed");
        check(!sync.success && !sync.active, "restore failure supersedes successful native sync");

        Task directSync = new Task();
        long directId = controller.begin(null, true, directSync).id;
        controller.nativeFinished(directId, true);
        check(directSync.success && !directSync.active, "direct sync has no pending session restoration");

        long automaticId = controller.begin(owner, false, null).id;
        controller.finish(automaticId, true, "no maintenance needed");
        check(controller.current() == null, "no-op startup needs no visible task");
        long deferredId = controller.begin(owner, false, null).id;
        Task deferred = controller.attach(deferredId, Task::new);
        check(controller.attach(deferredId, () -> { throw new AssertionError("duplicate factory"); }) == deferred,
                "native start attaches one task only");
        controller.finish(deferredId, false, "no result after engine stopped");
        check(!deferred.active && !deferred.success, "missing result is never reported as success");

        for (int i = 0; i < 100; i++) {
            Task first = new Task(), second = new Task();
            long firstId = controller.begin(owner, false, first).id;
            Thread callback = new Thread(() -> controller.nativeFinished(firstId, true));
            callback.start();
            long secondId = controller.begin(replacementOwner, false, second).id;
            callback.join();
            check(first.finished == 1 && second.active, "racing completion and replacement preserve new task");
            controller.finish(secondId, true, "done");
        }
    }

    private static final class Backend implements UserDataSync.Backend {
        Consumer<Boolean> listener;
        Boolean callback, fallback;
        boolean started = true, awaited, restored, unregistered, throwAwait;
        public void listen(Consumer<Boolean> value) { listener = value; }
        public void unlisten() { unregistered = true; }
        public boolean start() { if (callback != null) listener.accept(callback); return started; }
        public void await() { awaited = true; if (throwAwait) throw new IllegalStateException("join failed"); }
        public Boolean result() { return fallback; }
        public String directory() { return "/isolated-test/sync"; }
        public void restore() { restored = true; }
    }

    private static void synchronization() {
        Backend success = new Backend(); success.callback = true;
        check(UserDataSync.execute(success).success && success.awaited && success.restored && success.unregistered,
                "sync callback, join and restoration complete");
        Backend fallback = new Backend(); fallback.fallback = true;
        check(UserDataSync.execute(fallback).success, "lost Java callback uses recorded native success");
        Backend failure = new Backend(); failure.fallback = false;
        check(!UserDataSync.execute(failure).success, "recorded native failure survives lost callback");
        Backend authoritative = new Backend(); authoritative.callback = false; authoritative.fallback = true;
        check(!UserDataSync.execute(authoritative).success, "received failure is not replaced with fallback success");
        Backend missing = new Backend();
        UserDataSync.Result missingResult = UserDataSync.execute(missing);
        check(!missingResult.success && missingResult.message.contains("未收到引擎完成结果"), "missing native result is explicit");
        Backend rejected = new Backend(); rejected.started = false;
        check(!UserDataSync.execute(rejected).success && !rejected.awaited && !rejected.restored && rejected.unregistered,
                "rejected sync never waits indefinitely");
        Backend exception = new Backend(); exception.throwAwait = true;
        check(!UserDataSync.execute(exception).success && exception.unregistered && exception.restored,
                "join exception still unregisters and restores");
    }

    private static void notifications() {
        String asciiBindings = RimeOperationLog.advisoryForEngineError("Missing ascii bindings.");
        check(asciiBindings != null && asciiBindings.contains("不影响部署"),
                "missing ASCII bindings is a diagnostic, not a deployment failure");
        check(RimeOperationLog.advisoryForEngineError("Error deploying: invalid config") == null,
                "unknown engine errors are not silently downgraded");
        String workspace = "/storage/emulated/0/Documents/rime/schemas/test/.trime-deploy/"
                + "job-2fecd26d-0309-4dd3-b25f-b29ee69534f6/user/";
        for (String probe : new String[]{"build/default.yaml", "build/test.schema.yaml", "installation.yaml",
                "user.yaml", "grammar.yaml"}) {
            check(RimeOperationLog.isExpectedWorkspaceConfigProbe("nonexistent config file '" + workspace + probe + "'."),
                    "normal workspace probe is kept out of the task dialog: " + probe);
        }
        check(!RimeOperationLog.isExpectedWorkspaceConfigProbe(
                        "nonexistent config file '" + workspace + "missing_rules.yaml'."),
                "missing source dependency in the private workspace keeps its warning severity");
        check(!RimeOperationLog.isExpectedWorkspaceConfigProbe(
                        "Error parsing YAML \"" + workspace + "build/default.yaml\" : invalid map"),
                "invalid generated config is not hidden as a cache probe");
        check(!RimeOperationLog.isExpectedWorkspaceConfigProbe(
                        "nonexistent config file '/storage/emulated/0/Documents/rime/default.yaml'."),
                "missing config outside an isolated deployment workspace keeps its warning severity");
        String unresolvedPatch = RimeOperationLog.advisoryForEngineError(
                "unresolved dependency: Patch(wanxiang_algebra:/mixed/乱序17)");
        check(unresolvedPatch != null && unresolvedPatch.contains("wanxiang_algebra.yaml → /mixed/乱序17")
                        && unresolvedPatch.contains("可能未生效"),
                "unresolved patch describes the missing reference and possible effect");
        String unresolvedNode = RimeOperationLog.advisoryForEngineError(
                "unresolved dependency: PendingChild(wanxiang_mixedcode.custom:/patch/speller/algebra)");
        check(unresolvedNode != null && unresolvedNode.contains("wanxiang_mixedcode.custom.yaml → /patch/speller/algebra"),
                "pending patch child is a configuration advisory");
        check(RimeOperationLog.advisoryForEngineError("unresolved dependency: Include(required:/rules)") == null,
                "required includes retain their error severity");
        check(RimeOperationLog.advisoryForEngineError("error building config: test.schema") == null,
                "actual config build failures retain their error severity");
        RimeOperationLog log = new RimeOperationLog("test", "default", false, 0, 0);
        log.stage("编译方案词典", RimeOperationLog.Kind.RUNNING, 10);
        log.event(asciiBindings, RimeOperationLog.Kind.WARNING, 20);
        RimeOperationLog.Snapshot snapshot = log.snapshot(30);
        check("编译方案词典".equals(snapshot.stage), "warning does not replace current deployment stage");
        check(snapshot.entries.get(snapshot.entries.size() - 1).kind == RimeOperationLog.Kind.WARNING,
                "configuration advisory is recorded as a warning");
        log.stage("引擎错误：测试错误", RimeOperationLog.Kind.ERROR, 40);
        snapshot = log.snapshot(50);
        check(snapshot.entries.get(snapshot.entries.size() - 1).kind == RimeOperationLog.Kind.ERROR,
                "engine errors use a separate severity from terminal task failure");
        RimeOperationNoticeState shortTask = new RimeOperationNoticeState(); shortTask.finish(4999);
        check(shortTask.removeResult(), "short result auto-removes");
        RimeOperationNoticeState background = new RimeOperationNoticeState(); background.finish(5000);
        check(!background.removeResult(), "long background result remains available");
        RimeOperationNoticeState visible = new RimeOperationNoticeState(); visible.visible(new Object(), true);
        visible.finish(10000); check(visible.removeResult(), "visible dialog auto-removes result");
        check(background.visible(new Object(), true), "opening a completed task removes its result notification");
    }

    public static void main(String[] args) throws Exception {
        operations(); synchronization(); notifications();
        System.out.println("PASS " + checks + " operation ownership, callback races, sync and notification checks");
    }
}
