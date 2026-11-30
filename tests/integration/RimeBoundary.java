/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.core;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

/** Native/data/storage/status-handler test boundaries. There is no lifecycle logic here. */
final class Boundary {
    static final List<String> events = new CopyOnWriteArrayList<>();
    static final List<RimeMessage<?>> messages = new CopyOnWriteArrayList<>();
    static final Map<Rime, List<RimeMessage<?>>> handled = Collections.synchronizedMap(new HashMap<>());
    static final Queue<Plan> plans = new ConcurrentLinkedQueue<>();
    static final AtomicInteger nativeDepth = new AtomicInteger();
    static final AtomicInteger maxNativeDepth = new AtomicInteger();
    static final AtomicInteger sessions = new AtomicInteger();
    static final Map<String, String> configs = new HashMap<>();
    static final Map<String, Integer> configCloses = new HashMap<>();
    static volatile Plan current;
    static volatile boolean storage = true;
    static volatile SchemaItem[] enabled;
    static volatile String configReadFailure;
    static volatile String configCloseFailure;
    static int configOpens;
    static int dataSyncs;
    static int dictBuilds;
    static volatile Throwable syncFailure;
    static boolean syncResult;
    static int totalExits;
    static volatile int pausedMessageType = -1;
    static volatile CountDownLatch createEntered = new CountDownLatch(0);
    static volatile CountDownLatch createRelease = new CountDownLatch(0);

    static final class Plan {
        final String name;
        final CountDownLatch startEntered = new CountDownLatch(1);
        final CountDownLatch statusEntered = new CountDownLatch(1);
        final CountDownLatch exitEntered = new CountDownLatch(1);
        CountDownLatch startRelease = new CountDownLatch(0);
        CountDownLatch statusRelease = new CountDownLatch(0);
        CountDownLatch exitRelease = new CountDownLatch(0);
        final AtomicInteger starts = new AtomicInteger();
        final AtomicInteger statuses = new AtomicInteger();
        final AtomicInteger exits = new AtomicInteger();
        final AtomicInteger selects = new AtomicInteger();
        volatile boolean fullCheck;
        boolean nullStatus;
        boolean emptyStatus;
        Throwable startFailure;
        Throwable exitFailure;
        RuntimeException statusFailure;
        volatile String schema = "default";
        Plan(String name) { this.name = name; }
        Plan blockStart() { startRelease = new CountDownLatch(1); return this; }
        Plan blockStatus() { statusRelease = new CountDownLatch(1); return this; }
        Plan blockExit() { exitRelease = new CountDownLatch(1); return this; }
        void releaseAll() { startRelease.countDown(); statusRelease.countDown(); exitRelease.countDown(); }
    }

    static void reset() {
        RimeLifecycleIntegrationTest.check(current == null && sessions.get() == 0, "Previous native session leaked");
        RimeLifecycleIntegrationTest.check(plans.isEmpty(), "Unused native start plan leaked");
        events.clear(); messages.clear(); handled.clear(); maxNativeDepth.set(0);
        configs.clear(); configCloses.clear(); configReadFailure = null; configCloseFailure = null;
        configs.put("default", "default"); configs.put("saved", "saved");
        enabled = new SchemaItem[]{new SchemaItem("default"), new SchemaItem("saved")};
        configOpens = 0; dataSyncs = 0; dictBuilds = 0; storage = true;
        syncFailure = null; syncResult = true; totalExits = 0;
        pausedMessageType = -1; createEntered = new CountDownLatch(0); createRelease = new CountDownLatch(0);
    }
    static void enter() {
        RimeLifecycleIntegrationTest.check(Thread.currentThread().getName().equals("rime-main"), "Native boundary escaped engine domain");
        int depth = nativeDepth.incrementAndGet();
        maxNativeDepth.accumulateAndGet(depth, Math::max);
        RimeLifecycleIntegrationTest.check(depth == 1, "Concurrent/reentrant native operation");
    }
    static void start(String shared, String user, String version, boolean fullCheck) {
        enter();
        try {
            RimeLifecycleIntegrationTest.check(shared.equals("/fixture/shared") && user.equals("/fixture/user")
                    && version.equals("fixture-version"), "Actual startRime must pass data paths/version");
            Plan plan = plans.remove();
            RimeLifecycleIntegrationTest.check(current == null && sessions.incrementAndGet() == 1, "New owner started before old exit");
            current = plan; plan.fullCheck = fullCheck; plan.starts.incrementAndGet();
            events.add(plan.name + ":start-enter"); plan.startEntered.countDown();
            RimeLifecycleIntegrationTest.await(plan.startRelease);
            if (plan.startFailure != null) Boundary.<RuntimeException>raise(plan.startFailure);
            events.add(plan.name + ":start-done");
        } finally { nativeDepth.decrementAndGet(); }
    }
    static void exit() {
        enter();
        try {
            totalExits++;
            Plan plan = current;
            if (plan == null) return; // Native exit is idempotent after a native failure cleared its gate.
            plan.exits.incrementAndGet(); events.add(plan.name + ":exit-enter"); plan.exitEntered.countDown();
            RimeLifecycleIntegrationTest.await(plan.exitRelease);
            events.add(plan.name + ":exit-done"); current = null;
            RimeLifecycleIntegrationTest.check(sessions.decrementAndGet() == 0, "Session accounting mismatch");
            if (plan.exitFailure != null) Boundary.<RuntimeException>raise(plan.exitFailure);
        } finally { nativeDepth.decrementAndGet(); }
    }
    @SuppressWarnings("unchecked")
    static <E extends Throwable> void raise(Throwable failure) throws E { throw (E) failure; }
    static boolean sync() {
        enter();
        try {
            if (syncFailure != null) {
                current = null; sessions.decrementAndGet();
                Boundary.<RuntimeException>raise(syncFailure);
            }
            return syncResult;
        } finally { nativeDepth.decrementAndGet(); }
    }
    static RimeProto.Status status() {
        enter();
        try {
            Plan plan = current;
            RimeLifecycleIntegrationTest.check(plan != null, "Status after native exit");
            plan.statuses.incrementAndGet(); events.add(plan.name + ":status-enter"); plan.statusEntered.countDown();
            RimeLifecycleIntegrationTest.await(plan.statusRelease);
            if (plan.statusFailure != null) throw plan.statusFailure;
            events.add(plan.name + ":status-done");
            return plan.nullStatus ? null : new RimeProto.Status(plan.emptyStatus ? "" : plan.schema);
        } finally { nativeDepth.decrementAndGet(); }
    }
    static boolean restore(String id) {
        enter();
        try {
            Plan plan = current;
            RimeLifecycleIntegrationTest.check(plan != null, "Schema selected without session");
            plan.selects.incrementAndGet(); plan.schema = id; events.add(plan.name + ":restore:" + id);
            // Deliberately true for UNKNOWN ids too, matching the reported librime trap.
            return true;
        } finally { nativeDepth.decrementAndGet(); }
    }
    static void cached(Rime owner, RimeMessage<?> message) {
        handled.computeIfAbsent(owner, ignored -> new CopyOnWriteArrayList<>()).add(message);
        events.add("cache:" + message.type);
    }
    static long messagesOfType(int type) { return messages.stream().filter(message -> message.type == type).count(); }
}

final class TrimeApplication { boolean isStorageAvailable() { return Boundary.storage; } }
final class LuaApplication {
    private static final TrimeApplication APP = new TrimeApplication();
    static TrimeApplication getInstance() { return APP; }
}
final class DataManager {
    static void sync() { Boundary.dataSyncs++; }
    static File getSharedDataDir() { return new File("/fixture/shared"); }
    static File getUserDataDir() { return new File("/fixture/user"); }
}
final class OpenCCDictManager { static void buildOpenCCDict() { Boundary.dictBuilds++; } }
final class BuildConfig { static final String BUILD_VERSION_NAME = "fixture-version"; }
final class TextUtils { static boolean isEmpty(CharSequence value) { return value == null || value.length() == 0; } }
final class RimeProto {
    static final class Status {
        final String schemaId;
        Status() { this(""); }
        Status(String schemaId) { this.schemaId = schemaId; }
        String getSchemaId() { return schemaId; }
    }
}
final class RimeMessage<T> {
    final int type;
    final Object[] params;
    RimeMessage(int type, Object[] params) { this.type = type; this.params = params; }
    static RimeMessage<?> nativeCreate(int type, Object[] params) {
        if (type == Boundary.pausedMessageType) {
            Boundary.createEntered.countDown();
            RimeLifecycleIntegrationTest.await(Boundary.createRelease);
        }
        return new RimeMessage<>(type, params);
    }
}
final class SharedFlowImpl<T> {
    SharedFlowImpl(int capacity) {}
    void tryEmit(T message) {
        RimeMessage<?> value = (RimeMessage<?>) message;
        Boundary.events.add("flow:" + value.type); Boundary.messages.add(value);
    }
}
final class RimeConfig implements AutoCloseable {
    final String id;
    private RimeConfig(String id) { this.id = id; }
    static RimeConfig openSchema(String id) {
        Boundary.configOpens++;
        if (!Boundary.configs.containsKey(id)) throw new IllegalArgumentException("Missing config: " + id);
        return new RimeConfig(id);
    }
    String getString(String key) {
        RimeLifecycleIntegrationTest.check(key.equals("schema/schema_id"), "Wrong schema validation key");
        if (id.equals(Boundary.configReadFailure)) throw new IllegalArgumentException("Config read failed");
        return Boundary.configs.get(id);
    }
    public void close() {
        Boundary.configCloses.merge(id, 1, Integer::sum); Boundary.events.add("config-close:" + id);
        if (id.equals(Boundary.configCloseFailure)) throw new IllegalArgumentException("Config close failed");
    }
}

final class Looper {
    static final Thread MAIN_THREAD = Thread.currentThread();
    static final Looper MAIN = new Looper();
    static Looper getMainLooper() { return MAIN; }
    static Looper myLooper() { return Thread.currentThread() == MAIN_THREAD ? MAIN : null; }
}
final class Handler {
    final List<Runnable> queue = new ArrayList<>();
    int posts;
    Handler(Looper looper) {}
    synchronized void post(Runnable task) { queue.add(task); posts++; }
    synchronized void removeCallbacks(Runnable task) { queue.removeIf(candidate -> candidate == task); }
    synchronized void removeCallbacksAndMessages(Object token) { queue.clear(); }
    synchronized int size() { return queue.size(); }
    void drain() {
        while (true) {
            Runnable task;
            synchronized (this) { if (queue.isEmpty()) return; task = queue.remove(0); }
            task.run();
        }
    }
}
final class InputConnection {
    final List<String> commits = new ArrayList<>();
    boolean commitText(CharSequence text, int cursor) { commits.add(text.toString()); return true; }
    String text() { return String.join("", commits); }
}
final class ServiceEngine {
    final TrimeService service;
    ServiceEngine(TrimeService service) { this.service = service; }
    boolean processKey(int key, int mask) { service.enqueue("engine-key"); return false; }
    boolean simulateKeySequence(String text) { service.enqueue("engine:" + text); return true; }
    void clearComposition() {}
    String getComposingText() { return ""; }
}
final class Event { final String token; Event(String token) { this.token = token; } }
final class Log { static void w(String tag, String message) {} }
final class RootInputView {
    final List<String> schemata = new ArrayList<>();
    void setSchema(String schemaId) { schemata.add(schemaId); }
}
