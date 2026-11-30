/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.core;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Assertions invoke extracted production bodies, not a hand-written lifecycle model. */
public final class RimeLifecycleIntegrationTest {
    private static final List<Rime> owners = new ArrayList<>();
    private static final List<Boundary.Plan> plans = new ArrayList<>();
    private static int tests;
    static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    static void await(CountDownLatch latch) {
        try { check(latch.await(5, TimeUnit.SECONDS), "Latch timed out"); }
        catch (InterruptedException error) { Thread.currentThread().interrupt(); throw new AssertionError(error); }
    }
    static Object get(Object target, String name) {
        try {
            Field field = (target instanceof Class<?> ? (Class<?>) target : target.getClass()).getDeclaredField(name);
            field.setAccessible(true); return field.get(target instanceof Class<?> ? null : target);
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }
    static void put(Object target, String name, Object value) {
        try {
            Field field = (target instanceof Class<?> ? (Class<?>) target : target.getClass()).getDeclaredField(name);
            field.setAccessible(true); field.set(target instanceof Class<?> ? null : target, value);
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }
    static Object invoke(Object target, String name, Class<?>[] types, Object... args) {
        try {
            Method method = target.getClass().getDeclaredMethod(name, types); method.setAccessible(true);
            return method.invoke(target, args);
        } catch (InvocationTargetException error) {
            Throwable cause = error.getCause();
            if (cause instanceof Error) throw (Error) cause;
            if (cause instanceof RuntimeException) throw (RuntimeException) cause;
            throw new AssertionError(cause);
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }
    @SuppressWarnings("unchecked")
    static <T> T context(Rime rime, Callable<T> action) {
        return (T) invoke(rime, "withRimeContext", new Class<?>[]{Callable.class}, action);
    }
    static RimeDispatcher dispatcher(Rime rime) { return (RimeDispatcher) get(rime, "dispatcher"); }
    static void flush(Rime rime) { check(Boolean.TRUE.equals(context(rime, () -> true)), "Engine barrier was rejected"); }
    static <T> FutureTask<T> async(Callable<T> action) {
        FutureTask<T> future = new FutureTask<>(action);
        Thread thread = new Thread(future, "integration-client"); thread.setDaemon(true); thread.start(); return future;
    }
    static <T> T result(FutureTask<T> future) {
        try { return future.get(5, TimeUnit.SECONDS); } catch (Exception error) { throw new AssertionError(error); }
    }
    static void prompt(Runnable action) {
        FutureTask<Boolean> future = async(() -> { action.run(); return true; });
        try { check(future.get(1, TimeUnit.SECONDS), "Call did not return"); }
        catch (Exception error) { throw new AssertionError("Call waited for a deliberately blocked engine", error); }
    }
    static Boundary.Plan plan(String name) { Boundary.Plan plan = new Boundary.Plan(name); plans.add(plan); return plan; }
    static Rime owner(Runnable restore) { Rime rime = new Rime(restore); owners.add(rime); return rime; }
    static void queue(Boundary.Plan plan) { Boundary.plans.add(plan); }
    static final class Watch {
        final Rime rime;
        final String label;
        final List<RimeLifecycle.State> states = new CopyOnWriteArrayList<>();
        final List<String> readySchemas = new CopyOnWriteArrayList<>();
        final CountDownLatch ready = new CountDownLatch(1);
        final CountDownLatch stopped = new CountDownLatch(1);
        volatile boolean started;
        Watch(Rime rime, String label) {
            this.rime = rime; this.label = label;
            rime.getLifecycle().addObserver(state -> {
                states.add(state); Boundary.events.add(label + ":" + state);
                if (state == RimeLifecycle.State.STARTING) started = true;
                if (state == RimeLifecycle.State.READY) { readySchemas.add(rime.getStatusCached().getSchemaId()); ready.countDown(); }
                if (state == RimeLifecycle.State.STOPPED && started) stopped.countDown();
            });
        }
        long readyCount() { return states.stream().filter(state -> state == RimeLifecycle.State.READY).count(); }
        void stopped() { await(stopped); dispatcher(rime).stop(); }
    }
    static Watch start(Boundary.Plan plan, Runnable restore) {
        Rime rime = owner(restore); Watch watch = new Watch(rime, plan.name); queue(plan); rime.startup(); return watch;
    }
    static Watch ready(Boundary.Plan plan) {
        Watch watch = start(plan, () -> check(Rime.restoreSchemaIfAvailable("saved"), "Saved schema must restore"));
        await(watch.ready); flush(watch.rime); return watch;
    }
    static void before(String first, String second) {
        int a = Boundary.events.indexOf(first), b = Boundary.events.indexOf(second);
        check(a >= 0 && b > a, "Wrong order: " + first + " -> " + second + " in " + Boundary.events);
    }
    static void run(String name, Runnable test) {
        Boundary.reset(); owners.clear(); plans.clear();
        try { test.run(); tests++; System.out.println("PASS JVM " + name); }
        finally {
            Boundary.createRelease.countDown();
            for (Boundary.Plan plan : plans) plan.releaseAll();
            for (Rime rime : owners) rime.finalize();
            for (Rime rime : owners) dispatcher(rime).stop();
        }
        check(get(Rime.class, "activeInstance") == null, "Finalization leaked activeInstance");
        check(((List<?>) get(Rime.class, "rimeMessageHandlers")).isEmpty(), "Finalization leaked a message handler");
        check(Boundary.nativeDepth.get() == 0 && Boundary.maxNativeDepth.get() <= 1, "Native boundaries overlapped");
    }

    static void readyOrdering() {
        Boundary.Plan plan = plan("boot").blockStart().blockStatus();
        Watch watch = start(plan, () -> check(Rime.restoreSchemaIfAvailable("saved"), "Restore failed"));
        await(plan.startEntered);
        check(!watch.rime.isReady() && plan.selects.get() == 0 && plan.statuses.get() == 0, "Startup published too early");
        plan.startRelease.countDown(); await(plan.statusEntered);
        check(plan.selects.get() == 1 && !watch.rime.isReady(), "Restoration must precede status, not READY");
        check(watch.rime.getStatusCached().getSchemaId().isEmpty(), "Blocked first status must not be cached");
        plan.statusRelease.countDown(); await(watch.ready); flush(watch.rime);
        check(watch.readySchemas.equals(List.of("saved")), "READY observer saw a stale/empty first snapshot");
        before("boot:start-done", "boot:restore:saved"); before("config-close:saved", "boot:restore:saved");
        before("boot:restore:saved", "boot:status-done"); before("boot:status-done", "cache:7");
        before("cache:7", "flow:7"); before("flow:7", "boot:READY");
        check(Boundary.dataSyncs == 1 && Boundary.dictBuilds == 1, "Actual data preparation was not executed");
    }
    static void closeStarting() {
        Boundary.Plan plan = plan("closing").blockStart().blockExit(); AtomicInteger restores = new AtomicInteger();
        Watch watch = start(plan, restores::incrementAndGet); await(plan.startEntered);
        prompt(watch.rime::finalize);
        check(plan.startRelease.getCount() == 1 && plan.exits.get() == 0, "Finalize waited or ran exit over startup");
        check(watch.rime.getState() == RimeLifecycle.State.STOPPING && !watch.rime.isReady(), "STARTING close did not revoke readiness");
        check(((ScheduledExecutorService) get(watch.rime, "scheduler")).isShutdown(), "Scheduler survives close");
        AtomicInteger requests = new AtomicInteger();
        check(context(watch.rime, requests::incrementAndGet) == null && requests.get() == 0, "Closed owner accepted context work");
        prompt(watch.rime::finalize); plan.startRelease.countDown(); await(plan.exitEntered);
        check(watch.rime.getState() == RimeLifecycle.State.STOPPING, "STOPPED was emitted before native exit finished");
        prompt(watch.rime::finalize); plan.exitRelease.countDown(); watch.stopped();
        check(restores.get() == 0 && plan.statuses.get() == 0 && watch.readyCount() == 0, "Closed startup restored/published READY");
        check(plan.exits.get() == 1, "Repeated close did not finalize exactly once");
    }
    static void rapidRebuild() {
        Boundary.Plan old = plan("old").blockStart().blockExit(); AtomicInteger oldRestores = new AtomicInteger();
        Watch a = start(old, oldRestores::incrementAndGet); await(old.startEntered); a.rime.finalize();
        AtomicInteger middleRestores = new AtomicInteger(); Rime middle = owner(middleRestores::incrementAndGet);
        Watch b = new Watch(middle, "middle"); middle.startup(); middle.finalize();
        Boundary.Plan next = plan("next"); Watch c = start(next, () -> {});
        check(next.starts.get() == 0 && !c.rime.isReady(), "Successor overlapped slow predecessor startup");
        old.startRelease.countDown(); await(old.exitEntered);
        check(next.starts.get() == 0, "Successor overlapped slow predecessor finalization");
        old.exitRelease.countDown(); a.stopped(); b.stopped(); await(c.ready); flush(c.rime);
        before("old:exit-done", "next:start-enter");
        check(oldRestores.get() == 0 && middleRestores.get() == 0 && a.readyCount() == 0 && b.readyCount() == 0, "Canceled generations became READY");
        check(old.exits.get() == 1 && next.starts.get() == 1, "Wrong native start/finalize pairing");
        a.rime.finalize(); middle.finalize();
        check(get(Rime.class, "activeInstance") == c.rime && c.rime.isReady(), "Old close cleared new owner");
    }
    static void ownerNotification() {
        Watch watch = ready(plan("owner-notify")); Object[] params = {"original"};
        context(watch.rime, () -> {
            Rime.handleRimeNotification(90, params);
            check(Boundary.messagesOfType(90) == 0, "Owner native notification ran inline");
            params[0] = "mutated"; return true;
        });
        flush(watch.rime);
        RimeMessage<?> message = Boundary.messages.stream().filter(value -> value.type == 90).findFirst().orElseThrow();
        check(message.params != params && message.params[0].equals("original"), "Notification params were not cloned before enqueue");
    }
    static void externalNotification() {
        Watch watch = ready(plan("external-notify")); CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        dispatcher(watch.rime).dispatch(() -> { entered.countDown(); await(release); }); await(entered);
        Object[] params = {"external-original"};
        try {
            prompt(() -> Rime.handleRimeNotification(91, params)); params[0] = "external-mutated";
            check(Boundary.messagesOfType(91) == 0, "Notification did not remain queued behind blocked engine");
        } finally { release.countDown(); }
        flush(watch.rime);
        check(Boundary.messages.stream().filter(value -> value.type == 91).findFirst().orElseThrow().params[0].equals("external-original"),
                "External notification payload changed after return");
    }
    static void capturedNotificationGuard() {
        Watch watch = ready(plan("captured")); CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        dispatcher(watch.rime).dispatch(() -> { entered.countDown(); await(release); }); await(entered);
        try {
            Rime.handleRimeNotification(92, new Object[]{"old"});
            Runnable captured;
            synchronized (get(RimeDispatcher.class, "ENGINE_LOCK")) {
                Set<?> pending = (Set<?>) get(dispatcher(watch.rime), "pending");
                check(pending.size() == 1, "Expected only the notification pending");
                captured = (Runnable) get(pending.iterator().next(), "runnable");
            }
            // Exercise the REAL captured lambda, independently of dispatcher cancellation.
            Rime replacementToken = owner(() -> {}); put(Rime.class, "activeInstance", replacementToken);
            try { captured.run(); } finally { put(Rime.class, "activeInstance", watch.rime); }
            check(Boundary.messagesOfType(92) == 0, "Captured callback ignored changed ownership");
            watch.rime.finalize(); captured.run();
            check(Boundary.messagesOfType(92) == 0, "Already-dequeued callback ignored closing");
        } finally { release.countDown(); }
        watch.stopped();
        Rime.handleRimeNotification(92, new Object[]{"after-stop"});
        check(Boundary.messagesOfType(92) == 0, "No-owner callback was delivered");
    }
    static void conversionOwnerWindow(int type) {
        Watch a = ready(plan("convert-old"));
        Object payload = type == 7 ? new RimeProto.Status("OLD") : "old-commit";
        Boundary.pausedMessageType = type; Boundary.createEntered = new CountDownLatch(1); Boundary.createRelease = new CountDownLatch(1);
        dispatcher(a.rime).dispatch(() -> Rime.handleRimeMessage(type, new Object[]{payload}));
        await(Boundary.createEntered); a.rime.finalize();
        List<RimeMessage<?>> receivedByNext = new CopyOnWriteArrayList<>();
        Rime.Consumer<RimeMessage<?>> consumer = receivedByNext::add; Rime.registerRimeMessageHandler(consumer);
        try {
            Boundary.Plan next = plan("convert-next"); Watch b = start(next, () -> {});
            check(next.starts.get() == 0, "Next owner bypassed old in-flight nativeCreate");
            Boundary.createRelease.countDown(); a.stopped(); await(b.ready); flush(b.rime);
            check(receivedByNext.stream().noneMatch(message -> message.params[0] == payload), "Next handler received previous generation message");
            check(Boundary.messages.stream().noneMatch(message -> message.params[0] == payload), "Old message escaped into shared flow");
        } finally { Rime.unregisterRimeMessageHandler(consumer); }
    }
    static void failure(String mode) {
        Boundary.Plan plan = plan(mode); AtomicInteger restores = new AtomicInteger();
        if (mode.equals("startup")) plan.startFailure = new IllegalStateException("injected native startup failure");
        if (mode.equals("startup-checked")) plan.startFailure = new Exception("injected JNI checked startup failure");
        if (mode.equals("null-status")) plan.nullStatus = true;
        if (mode.equals("empty-status")) plan.emptyStatus = true;
        if (mode.equals("status-error")) plan.statusFailure = new IllegalStateException("injected status failure");
        Watch watch = start(plan, () -> {
            restores.incrementAndGet();
            if (mode.equals("restore")) throw new IllegalStateException("injected restore failure");
        });
        watch.stopped();
        check(watch.readyCount() == 0 && !watch.rime.isReady() && plan.exits.get() == 1, "Failed startup became READY or skipped teardown");
        check(Boundary.messagesOfType(7) == 0, "Failed status was published");
        check(restores.get() == (mode.startsWith("startup") ? 0 : 1), "Failure crossed restoration boundary");
        check(context(watch.rime, () -> true) == null, "Failed owner still accepts work");
    }
    static void unavailableStorage() {
        Boundary.storage = false; AtomicInteger restores = new AtomicInteger(); Rime rime = owner(restores::incrementAndGet);
        Watch watch = new Watch(rime, "storage"); rime.startup();
        check(rime.getState() == RimeLifecycle.State.STOPPED && !rime.isReady(), "Unavailable storage started lifecycle");
        prompt(rime::finalize); rime.finalize(); dispatcher(rime).stop(); Boundary.storage = true; rime.startup();
        check(restores.get() == 0 && Boundary.dataSyncs == 0 && watch.readyCount() == 0, "Closed unstarted owner reopened");
        check(((ScheduledExecutorService) get(rime, "scheduler")).isShutdown(), "Unstarted close leaked scheduler");
    }
    static void redeploy(boolean fullCheck) {
        Boundary.Plan initial = plan("initial"); Watch watch = ready(initial);
        Boundary.Plan again = plan("again").blockStart().blockStatus(); queue(again);
        FutureTask<Boolean> caller = async(() -> { if (fullCheck) watch.rime.deploy(); else watch.rime.restart(); return true; });
        await(again.startEntered);
        check(watch.rime.getState() == RimeLifecycle.State.STARTING && !watch.rime.isReady(), "Redeploy kept stale READY");
        check(again.fullCheck == fullCheck && initial.exits.get() == 1, "Wrong restart/deploy native order");
        again.startRelease.countDown(); await(again.statusEntered);
        check(!watch.rime.isReady() && watch.readyCount() == 1, "Redeploy READY preceded fresh snapshot");
        again.statusRelease.countDown(); result(caller); flush(watch.rime);
        check(watch.readyCount() == 2 && watch.rime.isReady() && watch.readySchemas.equals(List.of("saved", "default")), "Redeploy did not publish fresh READY snapshot");
        before("initial:exit-done", "again:start-enter");
    }
    static void closeRedeploy() {
        Watch watch = ready(plan("deploy-initial")); Boundary.Plan again = plan("deploy-closing").blockStart(); queue(again);
        FutureTask<Boolean> caller = async(() -> { watch.rime.deploy(); return true; }); await(again.startEntered);
        prompt(watch.rime::finalize); check(!watch.rime.isReady(), "Close did not revoke deploy readiness");
        again.startRelease.countDown(); result(caller); watch.stopped();
        check(watch.readyCount() == 1 && again.statuses.get() == 0 && again.exits.get() == 1, "Closing redeploy published READY or missed finalization");
    }
    static void failedRestart() {
        Watch watch = ready(plan("restart-initial")); Boundary.Plan failure = plan("restart-failure");
        failure.startFailure = new IllegalStateException("injected restart failure"); queue(failure); watch.rime.restart(); watch.stopped();
        check(watch.readyCount() == 1 && !watch.rime.isReady() && failure.exits.get() == 1, "Failed restart retained READY");
    }
    static void checkedRestart(boolean deploy, boolean exitFailure) {
        Boundary.Plan initial = plan("checked-initial"); Watch watch = ready(initial);
        Boundary.Plan failedStart = null;
        if (exitFailure) {
            initial.exitFailure = new Exception("injected JNI checked exit failure");
        } else {
            failedStart = plan("checked-start");
            failedStart.startFailure = new Exception("injected JNI checked restart/deploy failure"); queue(failedStart);
        }
        if (deploy) watch.rime.deploy(); else watch.rime.restart();
        watch.stopped();
        check(watch.readyCount() == 1 && !watch.rime.isReady(), "JNI checked exception stranded owner STARTING/READY");
        check(Boundary.totalExits == 2, "Checked restart/deploy failure did not run queued finalization");
        if (failedStart != null) check(failedStart.statuses.get() == 0 && failedStart.exits.get() == 1, "Failed native startup published status or leaked");
        Watch successor = ready(plan("checked-successor"));
        check(successor.rime.isReady() && get(Rime.class, "activeInstance") == successor.rime, "Checked failure prevented subsequent owner startup");
    }
    static void syncBoundary(String mode) {
        Watch watch = ready(plan("sync-initial")); Boundary.syncResult = !mode.equals("false");
        if (mode.equals("checked")) Boundary.syncFailure = new Exception("injected JNI checked sync join failure");
        boolean success = watch.rime.syncUserData();
        if (mode.equals("checked")) {
            check(!success, "Checked sync failure reported success"); watch.stopped();
            check(watch.readyCount() == 1 && !watch.rime.isReady() && Boundary.totalExits == 1, "Sync failure retained Java READY or skipped cleanup");
            Boundary.syncFailure = null;
            check(ready(plan("sync-successor")).rime.isReady(), "Sync failure blocked successor startup");
        } else {
            check(success == Boundary.syncResult && watch.rime.isReady() && watch.readyCount() == 1, "Normal sync result closed or restarted engine");
            check(Boundary.totalExits == 0, "Normal sync unexpectedly finalized native");
        }
    }
    static void schema(String mode) {
        Boundary.Plan plan = plan("schema"); Watch watch = start(plan, () -> {}); await(watch.ready); flush(watch.rime);
        String id = "saved"; boolean valid = mode.equals("valid");
        if (mode.equals("empty")) id = "";
        if (mode.equals("unlisted")) id = "unknown";
        if (mode.equals("null-list")) Boundary.enabled = null;
        if (mode.equals("stale")) Boundary.configs.remove("saved");
        if (mode.equals("mismatch")) Boundary.configs.put("saved", "different-id");
        if (mode.equals("read-error")) Boundary.configReadFailure = "saved";
        if (mode.equals("close-error")) Boundary.configCloseFailure = "saved";
        if (valid) Boundary.enabled = new SchemaItem[]{null, new SchemaItem("saved")};
        String requested = id;
        Boolean restored = context(watch.rime, () -> Rime.restoreSchemaIfAvailable(requested));
        check(Boolean.valueOf(valid).equals(restored), "Wrong schema restore result: " + mode);
        check(plan.selects.get() == (valid ? 1 : 0) && plan.schema.equals(valid ? "saved" : "default"), "Invalid schema replaced engine default: " + mode);
        if (mode.equals("empty") || mode.equals("unlisted") || mode.equals("null-list")) {
            check(Boundary.configOpens == 0, "Rejected id reached configuration/native selection");
            if (mode.equals("empty")) check(Boolean.FALSE.equals(context(watch.rime, () -> Rime.restoreSchemaIfAvailable(null))), "Null id was not rejected");
        } else if (!mode.equals("stale")) {
            check(Boundary.configCloses.getOrDefault("saved", 0) == 1, "Config was not closed on success/failure: " + mode);
        }
    }

    static TrimeService service() { TrimeService service = new TrimeService(); put(TrimeService.class, "sInstance", service); return service; }
    static Handler handler(TrimeService service) { return (Handler) get(service, "mHandler"); }
    static void drain(TrimeService service) { invoke(service, "drainRimeMessages", new Class<?>[0]); }
    static void serviceFifo() {
        TrimeService service = service(); service.enqueue("A"); service.enqueue("B"); service.enqueue("C");
        check(handler(service).posts == 1 && handler(service).size() == 1 && service.connection.commits.isEmpty(), "Queue was not async/coalesced");
        drain(service);
        check(service.handled.equals(List.of("A", "B", "C")) && service.connection.text().equals("ABC"), "Service queue lost FIFO");
        check(handler(service).size() == 0, "Synchronous drain failed original Runnable removal");
        service.enqueue("D"); handler(service).drain();
        check(handler(service).posts == 2 && service.connection.text().equals("ABCD"), "Post flag prevented subsequent drain");
    }
    static void serviceKeyOrder() {
        TrimeService service = service();
        boolean handled = (Boolean) invoke(service, "onRimeKey", new Class<?>[]{int[].class}, new int[]{65, 0});
        check(!handled && service.connection.text().equals("engine-key"), "Unhandled key returned before native commit applied");
        service.commitText("fallback");
        check(service.connection.commits.equals(List.of("engine-key", "fallback")), "Fallback overtook native commit");
    }
    static void serviceTextOrder() {
        TrimeService service = service(); service.onText("ab{Return}中文");
        check(service.eventReads.equals(List.of("engine:ab")), "Event read editor before preceding engine commit");
        check(service.connection.commits.equals(List.of("engine:ab", "event:{Return}", "中文")), "Multisegment direct commit reordered");
        service.onText("x");
        check(service.connection.commits.get(3).equals("engine:x") && handler(service).size() == 0, "Single-character text left commit pending");
    }
    static void serviceReentrancy() {
        TrimeService service = service(); service.enqueue("A"); service.enqueue("B");
        service.duringHandle = () -> {
            check(!Thread.holdsLock(handler(service)), "Handler invoked while queue lock held");
            service.enqueue("C"); drain(service);
        };
        drain(service);
        check(service.handled.equals(List.of("A", "B", "C")) && service.connection.text().equals("ABC"), "Reentrant commit/drain reordered or recursed");
        check(!((Boolean) get(service, "mDrainingRimeMessages")), "Draining guard was not reset");
    }
    static void serviceBackground() {
        TrimeService service = service(); service.enqueue("A"); prompt(() -> drain(service));
        check(service.handled.isEmpty() && handler(service).size() == 1, "Background caller drained UI work");
        handler(service).drain(); check(service.connection.text().equals("A"), "Main drain lost background-rejected work");
    }
    static void serviceClosing() {
        TrimeService service = service(); service.enqueue("old"); Runnable captured = (Runnable) get(service, "mRimeMessagesRunnable");
        put(service, "mClosing", true); captured.run(); service.enqueue("late"); service.commitText("direct-late");
        check(service.handled.isEmpty() && service.connection.commits.isEmpty() && handler(service).size() == 0, "Closing service applied queued/direct text");
        check(((java.util.Deque<?>) get(service, "mPendingRimeMessages")).isEmpty(), "Closing drain retained stale payload");
    }
    static void serviceReplacement() {
        TrimeService old = service(); old.enqueue("old"); TrimeService next = service();
        handler(old).drain(); old.enqueue("late-old"); old.commitText("direct-old");
        next.enqueue("next"); handler(next).drain();
        check(old.handled.isEmpty() && old.connection.commits.isEmpty() && next.connection.text().equals("next"), "Service ownership did not isolate old queue");
    }
    static void serviceSchemaRendering() {
        TrimeService service = service(); Class<?>[] types = {String.class, boolean.class};
        invoke(service, "applySchemaToView", types, "default", false);
        invoke(service, "applySchemaToView", types, "default", false);
        invoke(service, "applySchemaToView", types, "saved", false);
        invoke(service, "applySchemaToView", types, "saved", true);
        invoke(service, "applySchemaToView", types, "", true);
        put(service, "mClosing", true); invoke(service, "applySchemaToView", types, "late", true);
        check(service.mRootInputView.schemata.equals(List.of("default", "saved", "saved")), "First/default status rendering or dedup/force/close changed");
    }

    public static void main(String[] args) {
        run("ready-after-restore-status-cache-and-flow", RimeLifecycleIntegrationTest::readyOrdering);
        run("starting-close-nonblocking-idempotent-and-slow-finalize", RimeLifecycleIntegrationTest::closeStarting);
        run("rapid-rebuild-cancels-middle-and-serializes-finalization", RimeLifecycleIntegrationTest::rapidRebuild);
        run("owner-native-notification-always-queued-and-cloned", RimeLifecycleIntegrationTest::ownerNotification);
        run("external-native-notification-never-waits-and-clones", RimeLifecycleIntegrationTest::externalNotification);
        run("captured-notification-execution-owner-and-closing-guards", RimeLifecycleIntegrationTest::capturedNotificationGuard);
        run("commit-nativeCreate-close-and-successor-handler-window", () -> conversionOwnerWindow(4));
        run("status-nativeCreate-close-and-successor-handler-window", () -> conversionOwnerWindow(7));
        for (String mode : List.of("startup", "startup-checked", "restore", "null-status", "empty-status", "status-error"))
            run("failed-" + mode + "-never-ready-and-finalizes", () -> failure(mode));
        run("storage-unavailable-unstarted-close-is-terminal", RimeLifecycleIntegrationTest::unavailableStorage);
        run("deploy-withdraws-ready-through-fresh-status", () -> redeploy(true));
        run("restart-withdraws-ready-through-fresh-status", () -> redeploy(false));
        run("close-during-deploy-startup-never-republishes-ready", RimeLifecycleIntegrationTest::closeRedeploy);
        run("failed-restart-does-not-retain-ready", RimeLifecycleIntegrationTest::failedRestart);
        for (boolean deploy : List.of(false, true)) {
            for (boolean exitFailure : List.of(false, true)) {
                run((deploy ? "deploy" : "restart") + "-checked-" + (exitFailure ? "exit" : "startup") + "-failure-closes-and-allows-successor",
                        () -> checkedRestart(deploy, exitFailure));
            }
        }
        for (String mode : List.of("checked", "false", "true"))
            run("sync-" + mode + "-result-has-correct-lifecycle", () -> syncBoundary(mode));
        for (String mode : List.of("empty", "valid", "unlisted", "null-list", "stale", "mismatch", "read-error", "close-error"))
            run("saved-schema-" + mode + "-validates-before-select", () -> schema(mode));
        run("service-fifo-coalesces-and-removes-original-runnable", RimeLifecycleIntegrationTest::serviceFifo);
        run("service-key-engine-commit-before-fallback", RimeLifecycleIntegrationTest::serviceKeyOrder);
        run("service-onText-commit-before-event-read-and-local-commit", RimeLifecycleIntegrationTest::serviceTextOrder);
        run("service-commit-drain-reentrancy-and-lock-boundary", RimeLifecycleIntegrationTest::serviceReentrancy);
        run("service-background-drain-is-rejected", RimeLifecycleIntegrationTest::serviceBackground);
        run("service-closing-discards-queued-dequeued-and-direct-work", RimeLifecycleIntegrationTest::serviceClosing);
        run("service-replacement-isolates-old-pending-messages", RimeLifecycleIntegrationTest::serviceReplacement);
        run("service-first-status-schema-dedup-force-and-close", RimeLifecycleIntegrationTest::serviceSchemaRendering);
        System.out.println("JVM TESTS " + tests + " passed");
        System.out.println("NOTE expected injected-failure stack traces above exercise production failure cleanup");
    }
}
