/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.core;

import java.io.IOException;
import java.io.File;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** Interrupt a publication at every rename, including first-time creation of a generated dictionary. */
public final class DeploymentWorkspaceRegression {
    private static int checks;
    private static final byte[] OLD_PAYLOAD = payload(270001, 7), NEW_PAYLOAD = payload(330001, 13);
    private static byte[] payload(int length, int seed) {
        byte[] value = new byte[length];
        for (int i = 0; i < length; i++) value[i] = (byte) (i * seed);
        return value;
    }
    private static void check(boolean value, String message) {
        ++checks;
        if (!value) throw new AssertionError(message);
    }
    private static void put(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }
    private static DeploymentWorkspace workspace(Path path) throws IOException {
        return new DeploymentWorkspace(path.toFile(), UUID.randomUUID().toString());
    }
    private static DeploymentWorkspace prepare(Path path) throws IOException {
        put(path.resolve("build/default.yaml"), "old");
        put(path.resolve("build/test.schema.yaml"), "old compiled schema");
        put(path.resolve("build/en.prism.bin"), "binary-only");
        put(path.resolve("test.schema.yaml"), "old source");
        put(path.resolve("test.userdb/00001.ldb"), "old words");
        put(path.resolve("user.yaml"), "current schema");
        put(path.resolve("installation.yaml"), "real id");
        put(path.resolve("sync/device/snapshot"), "sync");
        put(path.resolve("opencc/first.ocd2"), "old dictionary");
        DeploymentWorkspace ws = workspace(path);
        String stamp = ws.prepare();
        Path candidate = ws.user.toPath();
        for (String excluded : Arrays.asList("test.userdb", "user.yaml", "installation.yaml", "sync"))
            check(!Files.exists(candidate.resolve(excluded)), "private snapshot contains " + excluded);
        for (String config : Arrays.asList("build/default.yaml", "build/test.schema.yaml", "test.schema.yaml")) {
            check(Files.readString(candidate.resolve(config)).equals(Files.readString(path.resolve(config))),
                    "lost existing config " + config);
            check(Files.getLastModifiedTime(candidate.resolve(config)).toMillis()
                            == Files.getLastModifiedTime(path.resolve(config)).toMillis(),
                    "config timestamp changed " + config);
        }
        put(candidate.resolve("build/default.yaml"), "new compiled default");
        check(Files.readString(path.resolve("build/default.yaml")).equals("old"),
                "compiler modified live config");
        check(Files.readString(candidate.resolve("build/en.prism.bin")).equals("binary-only"), "lost binary-only dictionary");
        put(candidate.resolve("build/en.prism.bin"), "new binary");
        check(Files.readString(path.resolve("build/en.prism.bin")).equals("binary-only"), "compiler modified live binary");
        put(path.resolve("test.userdb/00001.ldb"), "newly learned");
        check(ws.unchanged(stamp), "learning invalidated deployment");
        put(path.resolve("test.schema.yaml"), "edited while compiling");
        check(!ws.unchanged(stamp), "source change was not detected");
        put(candidate.resolve("build/default.yaml"), "new");
        put(candidate.resolve("opencc/first.ocd2"), "new dictionary");
        put(candidate.resolve("opencc/second.ocd2"), "new second");
        ws.seal(Arrays.asList("first.ocd2", "second.ocd2"));
        return ws;
    }
    private static void interrupted(Path dir, int count) throws IOException {
        DeploymentWorkspace ws = prepare(dir);
        Path job = ws.job.toPath(), pending = job.getParent().resolve("pending");
        Path[][] moves = {
            {job, pending},
            {dir.resolve("build"), pending.resolve("old/build")},
            {pending.resolve("next/build"), dir.resolve("build")},
            {dir.resolve("opencc/first.ocd2"), pending.resolve("old/first.ocd2")},
            {pending.resolve("next/first.ocd2"), dir.resolve("opencc/first.ocd2")},
            {pending.resolve("next/second.ocd2"), dir.resolve("opencc/second.ocd2")}
        };
        for (int n = 0; n < count; n++) Files.move(moves[n][0], moves[n][1]);
        DeploymentWorkspace.cleanRetired(dir.toFile());
        check(Files.isDirectory(count == 0 ? job : pending), "cleanup removed an unfinished transaction");
        DeploymentWorkspace restarted = workspace(dir);
        check(restarted.recover() == (count > 0), "journal detection " + count);
        DeploymentWorkspace.cleanRetired(dir.toFile());
        check(!restarted.recover(), "recovery not idempotent");
        check(Files.readString(dir.resolve("build/default.yaml")).equals("old"), "old build missing");
        check(Files.readString(dir.resolve("opencc/first.ocd2")).equals("old dictionary"), "old OpenCC missing");
        check(!Files.exists(dir.resolve("opencc/second.ocd2")), "partial new dictionary");
        check(Files.readString(dir.resolve("test.userdb/00001.ldb")).equals("newly learned"), "rollback erased learning");
        check(Files.readString(dir.resolve("installation.yaml")).equals("real id"), "installation identity replaced");
    }
    private static void deploymentEntryRecoversPending(Path dir) throws IOException {
        DeploymentWorkspace interrupted = prepare(dir);
        Path pending = interrupted.job.toPath().getParent().resolve("pending");
        Files.move(interrupted.job.toPath(), pending);
        Files.move(dir.resolve("build"), pending.resolve("old/build"));
        Files.move(pending.resolve("next/build"), dir.resolve("build"));
        DeploymentWorkspace next = workspace(dir);
        check(next.recover(), "deployment entry did not detect an interrupted publication");
        next.prepare();
        check(!Files.exists(pending), "next deployment left an interrupted workspace pending");
        check(Files.readString(dir.resolve("build/default.yaml")).equals("old"),
                "next deployment did not restore the previous live workspace");
        next.discard();
    }
    private static void queuedInput() throws Exception {
        RimeDispatcher queue = new RimeDispatcher(new RimeDispatcher.RimeController() {
            public void nativeStartup() {}
            public void nativeFinalize() {}
        });
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch timeout = new CountDownLatch(1);
        queue.start();
        try {
            queue.dispatch(() -> {
                try { release.await(5, TimeUnit.SECONDS); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            });
            CompletableFuture<String> key = CompletableFuture.supplyAsync(() ->
                    queue.submit(() -> "typed", () -> { timeout.countDown(); return true; }));
            check(timeout.await(4, TimeUnit.SECONDS), "dispatcher timeout not exercised");
            check(!key.isDone(), "key discarded during long activation");
            release.countDown();
            check("typed".equals(key.get(1, TimeUnit.SECONDS)), "key not delivered after activation");
        } finally { release.countDown(); queue.stop(); }
    }

    private static final class SimulatedCrash extends Error {}

    private static final class RestrictedStorage implements DeploymentWorkspace.FileOperations {
        final Path dir;
        final List<String> messages = new ArrayList<>();
        boolean denyBackup, denyInstall, denyRestore, failCopy, failBackup, persistentFailure;
        boolean failed;
        int steps, crashAfter;
        RestrictedStorage(Path dir) throws IOException { this.dir = dir.toFile().getCanonicalFile().toPath(); }
        @Override public void rename(File src, File dst) throws IOException {
            Path from = src.toPath(), to = dst.toPath(), live = dir.resolve("build");
            if (src.isDirectory() && (denyBackup && from.equals(live)
                    || denyInstall && to.equals(live) && from.getParent().endsWith("next")
                    || denyRestore && to.equals(live) && from.getParent().endsWith("old")))
                throw new IOException("rename failed: EPERM (simulated directory restriction)");
            Files.move(from, to);
        }
        @Override public void checkpoint(String phase, File file) throws IOException {
            steps++;
            if (crashAfter > 0 && steps == crashAfter) throw new SimulatedCrash();
            boolean liveFile = file.toPath().startsWith(dir.resolve("build"));
            if (phase.equals("copy-file") && (failCopy && liveFile || failBackup && !liveFile)
                    && (!failed || persistentFailure)) {
                failed = true;
                throw new IOException("simulated copy write failure");
            }
        }
    }

    private static DeploymentWorkspace withStorage(Path dir, DeploymentWorkspace ws, RestrictedStorage storage)
            throws IOException {
        return new DeploymentWorkspace(dir.toFile(), ws.job.getName().substring(4), storage.messages::add, storage);
    }

    private static DeploymentWorkspace copyFixture(Path dir, RestrictedStorage storage) throws IOException {
        DeploymentWorkspace ws = prepare(dir);
        put(dir.resolve("build/nested/original.txt"), "original nested");
        put(dir.resolve("build/old-only.txt"), "old only");
        put(dir.resolve("build/.hidden"), "old hidden");
        Files.write(dir.resolve("build/nested/payload.bin"), OLD_PAYLOAD);
        put(ws.job.toPath().resolve("next/build/nested/new.txt"), "new nested");
        put(ws.job.toPath().resolve("next/build/.hidden"), "new hidden");
        Files.write(ws.job.toPath().resolve("next/build/nested/payload.bin"), NEW_PAYLOAD);
        Files.createDirectories(ws.job.toPath().resolve("next/build/empty"));
        return withStorage(dir, ws, storage);
    }

    private static void originalBuild(Path dir) throws IOException {
        check(Files.readString(dir.resolve("build/default.yaml")).equals("old"), "copy rollback lost old default");
        check(Files.readString(dir.resolve("build/en.prism.bin")).equals("binary-only"), "copy rollback lost old binary");
        check(Files.readString(dir.resolve("build/nested/original.txt")).equals("original nested"), "copy rollback lost nested file");
        check(Files.readString(dir.resolve("build/.hidden")).equals("old hidden"), "copy rollback lost hidden file");
        check(Arrays.equals(Files.readAllBytes(dir.resolve("build/nested/payload.bin")), OLD_PAYLOAD),
                "copy rollback did not restore the entire binary file");
        check(Files.exists(dir.resolve("build/old-only.txt")) && !Files.exists(dir.resolve("build/nested/new.txt")),
                "copy rollback mixed old and new builds");
        check(Files.readString(dir.resolve("opencc/first.ocd2")).equals("old dictionary"), "copy rollback lost OpenCC");
        check(!Files.exists(dir.resolve("opencc/second.ocd2")), "copy rollback kept a newly generated dictionary");
        preservedUserData(dir);
    }

    private static void preservedUserData(Path dir) throws IOException {
        check(Files.readString(dir.resolve("test.userdb/00001.ldb")).equals("newly learned"), "compatibility publication erased learning");
        check(Files.readString(dir.resolve("user.yaml")).equals("current schema"), "compatibility publication replaced user configuration");
        check(Files.readString(dir.resolve("installation.yaml")).equals("real id"), "compatibility publication replaced installation id");
    }

    private static void copyPublication(Path dir, boolean denyBackup) throws IOException {
        RestrictedStorage storage = new RestrictedStorage(dir);
        storage.denyBackup = denyBackup; storage.denyInstall = !denyBackup;
        DeploymentWorkspace ws = copyFixture(dir, storage);
        ws.publishInactive();
        check(Files.readString(dir.resolve("build/default.yaml")).equals("new"), "EPERM fallback did not activate new default");
        check(Files.readString(dir.resolve("build/en.prism.bin")).equals("new binary"), "EPERM fallback did not activate new binary");
        check(Files.readString(dir.resolve("build/nested/new.txt")).equals("new nested"), "fallback lost nested compiled file");
        check(Files.readString(dir.resolve("build/.hidden")).equals("new hidden"), "fallback skipped hidden compiled file");
        check(Arrays.equals(Files.readAllBytes(dir.resolve("build/nested/payload.bin")), NEW_PAYLOAD),
                "fallback did not publish the entire binary file");
        check(Files.isDirectory(dir.resolve("build/empty")), "fallback skipped empty directory");
        check(!Files.exists(dir.resolve("build/old-only.txt")), "fallback left stale compiled output");
        check(Files.readString(dir.resolve("opencc/first.ocd2")).equals("new dictionary")
                && Files.readString(dir.resolve("opencc/second.ocd2")).equals("new second"), "fallback did not publish OpenCC outputs");
        check(storage.messages.stream().anyMatch(s -> s.contains("复制新编译文件")), "fallback progress is missing");
        preservedUserData(dir);
        check(!ws.recover(), "committed copy publication was rolled back");
        DeploymentWorkspace.cleanRetired(dir.toFile());
        check(Files.isDirectory(dir.resolve("build")), "copy cleanup removed the active build");
    }

    private static void copyCrashMatrix(Path suite, boolean denyBackup) throws IOException {
        Path baseline = suite.resolve("baseline-" + denyBackup);
        RestrictedStorage baselineStorage = new RestrictedStorage(baseline);
        baselineStorage.denyBackup = denyBackup; baselineStorage.denyInstall = !denyBackup;
        DeploymentWorkspace complete = copyFixture(baseline, baselineStorage);
        complete.install();
        int checkpoints = baselineStorage.steps;
        complete.recover(); originalBuild(baseline);
        for (int step = 1; step <= checkpoints; step++) {
            Path dir = suite.resolve("自然码-" + denyBackup + "-" + step);
            RestrictedStorage storage = new RestrictedStorage(dir);
            storage.denyBackup = denyBackup; storage.denyInstall = !denyBackup;
            storage.crashAfter = step;
            DeploymentWorkspace ws = copyFixture(dir, storage);
            try { ws.install(); throw new AssertionError("copy crash checkpoint not reached: " + step); }
            catch (SimulatedCrash expected) {}
            DeploymentWorkspace.cleanRetired(dir.toFile());
            check(Files.isDirectory(dir.resolve(".trime-deploy/pending")), "cleanup removed an interrupted copy publication");
            storage.crashAfter = 0;
            DeploymentWorkspace restarted = withStorage(dir, ws, storage);
            check(restarted.recover(), "copy journal not detected after interruption");
            originalBuild(dir);
            check(!restarted.recover(), "copy recovery is not idempotent");
            DeploymentWorkspace.cleanRetired(dir.toFile());
        }
    }

    private static void copyFailures(Path dir, boolean backup, boolean persistent) throws IOException {
        RestrictedStorage storage = new RestrictedStorage(dir);
        storage.denyBackup = true; storage.failBackup = backup; storage.failCopy = !backup;
        storage.persistentFailure = persistent;
        DeploymentWorkspace ws = copyFixture(dir, storage);
        try { ws.publishInactive(); throw new AssertionError("copy failure reported as success"); }
        catch (IOException expected) {
            check(expected.getMessage().contains("simulated copy write failure")
                    && expected.getMessage().contains("EPERM"), "fallback failure lost the original and copy errors");
            if (persistent) check(expected.getSuppressed().length > 0, "rollback failure was hidden");
        }
        if (persistent) {
            Path pending = dir.resolve(".trime-deploy/pending");
            DeploymentWorkspace.cleanRetired(dir.toFile());
            check(Files.readString(pending.resolve("old/build/default.yaml")).equals("old"), "failed recovery destroyed the backup");
            storage.failCopy = false; storage.failBackup = false;
            check(withStorage(dir, ws, storage).recover(), "later recovery could not resume");
        }
        originalBuild(dir);
    }

    private static void interruptedRecovery(Path suite) throws IOException {
        Path baseline = suite.resolve("recovery-baseline");
        RestrictedStorage base = new RestrictedStorage(baseline); base.denyBackup = true;
        DeploymentWorkspace complete = copyFixture(baseline, base); complete.install();
        base.steps = 0; complete.recover(); int checkpoints = base.steps;
        for (int step = 1; step <= checkpoints; step++) {
            Path dir = suite.resolve("recovery-" + step);
            RestrictedStorage storage = new RestrictedStorage(dir); storage.denyBackup = true;
            DeploymentWorkspace ws = copyFixture(dir, storage); ws.install();
            storage.steps = 0; storage.crashAfter = step;
            try { ws.recover(); throw new AssertionError("recovery checkpoint not reached"); }
            catch (SimulatedCrash expected) {}
            storage.crashAfter = 0;
            check(withStorage(dir, ws, storage).recover(), "interrupted copy recovery did not resume");
            originalBuild(dir);
        }
    }

    private static void renameOnlyRecoveryFallback(Path dir, boolean alreadyInstalled) throws IOException {
        RestrictedStorage storage = new RestrictedStorage(dir);
        DeploymentWorkspace ws = copyFixture(dir, storage);
        if (alreadyInstalled) ws.install();
        else {
            Path pending = ws.job.toPath().getParent().resolve("pending");
            Files.move(ws.job.toPath(), pending);
            Files.move(dir.resolve("build"), pending.resolve("old/build"));
        }
        storage.denyBackup = true; storage.denyRestore = true;
        check(ws.recover(), "rename-only transaction could not use copy recovery");
        originalBuild(dir);
    }

    private static void removeTree(Path root) throws IOException {
        try (java.util.stream.Stream<Path> paths = Files.walk(root)) {
            for (Path file : paths.sorted(Comparator.reverseOrder()).toArray(Path[]::new)) Files.delete(file);
        }
    }

    private static void firstBuildCopy(Path suite) throws IOException {
        for (boolean rollback : new boolean[]{false, true}) {
            Path dir = suite.resolve("first-" + rollback);
            RestrictedStorage storage = new RestrictedStorage(dir); storage.denyInstall = true;
            DeploymentWorkspace ws = copyFixture(dir, storage);
            removeTree(dir.resolve("build"));
            if (rollback) {
                ws.install();
                check(ws.recover(), "first-build copy recovery was not detected");
                check(!Files.exists(dir.resolve("build")), "first-build rollback did not restore build absence");
                check(!Files.exists(dir.resolve("opencc/second.ocd2")), "first-build rollback kept new OpenCC output");
            } else {
                ws.publishInactive();
                check(Files.readString(dir.resolve("build/default.yaml")).equals("new"),
                        "first-build copy fallback did not activate new files");
            }
            preservedUserData(dir);
        }
        Path dir = suite.resolve("first-interrupted");
        RestrictedStorage storage = new RestrictedStorage(dir); storage.denyInstall = true;
        DeploymentWorkspace ws = copyFixture(dir, storage); removeTree(dir.resolve("build"));
        storage.crashAfter = 3;
        try { ws.install(); throw new AssertionError("first-build interruption did not occur"); }
        catch (SimulatedCrash expected) {}
        storage.crashAfter = 0;
        check(ws.recover() && !Files.exists(dir.resolve("build")), "partial first-build copy could not be removed");
        preservedUserData(dir);
    }

    private static void collisionDoesNotCopy(Path dir) throws IOException {
        RestrictedStorage storage = new RestrictedStorage(dir); storage.denyBackup = true;
        DeploymentWorkspace ws = copyFixture(dir, storage);
        put(ws.job.toPath().resolve("old/build/foreign.txt"), "unrelated backup");
        try { ws.install(); throw new AssertionError("backup collision was accepted"); }
        catch (IOException expected) { check(expected.getMessage().contains("目标已存在"), "collision lost its diagnostic"); }
        Path pending = ws.job.toPath().getParent().resolve("pending");
        check(!Files.exists(pending.resolve("build-copy")), "collision incorrectly enabled copy replacement");
        check(Files.readString(pending.resolve("old/build/foreign.txt")).equals("unrelated backup"),
                "collision overwrote an unexpected target");
        originalBuild(dir);
    }

    public static void main(String[] args) throws Exception {
        checks = 0;
        queuedInput();
        Path suite = args.length == 0 ? Files.createTempDirectory("trime-workspace-test-")
                : Files.createTempDirectory(Paths.get(args[0]), "trime-workspace-test-");
        try {
            copyPublication(suite.resolve("copy-after-backup-denied"), true);
            copyPublication(suite.resolve("copy-after-install-denied"), false);
            copyCrashMatrix(suite.resolve("copy-crashes"), true);
            copyCrashMatrix(suite.resolve("copy-crashes"), false);
            copyFailures(suite.resolve("backup-write-failure"), true, false);
            copyFailures(suite.resolve("publication-write-failure"), false, false);
            copyFailures(suite.resolve("persistent-write-failure"), false, true);
            interruptedRecovery(suite.resolve("recovery-crashes"));
            renameOnlyRecoveryFallback(suite.resolve("legacy-installed"), true);
            renameOnlyRecoveryFallback(suite.resolve("legacy-backup-only"), false);
            firstBuildCopy(suite.resolve("first-build"));
            collisionDoesNotCopy(suite.resolve("collision-no-copy"));
            for (int count = 0; count <= 6; count++) interrupted(suite.resolve("crash-" + count), count);
            deploymentEntryRecoversPending(suite.resolve("implicit-recovery"));
            Path dir = suite.resolve("commit");
            DeploymentWorkspace ws = prepare(dir);
            ws.publishInactive();
            Path cache = ws.job.toPath().getParent();
            Path retired = cache.resolve(ws.job.getName().replace("job-", "retired-"));
            check(Files.isDirectory(retired.resolve("old/build")), "missing committed backup before cleanup");
            Path partial = cache.resolve("retired-" + UUID.randomUUID());
            put(partial.resolve("old/leftover.bin"), "interrupted cleanup");
            Path unrelated = cache.resolve("retired-notes/notes");
            put(unrelated, "user file");
            DeploymentWorkspace.cleanRetired(dir.toFile());
            DeploymentWorkspace.cleanRetired(dir.toFile());
            check(!Files.exists(retired), "old build or OpenCC backup left after cleanup");
            check(!Files.exists(partial), "partial cleanup not retried");
            check(Files.isRegularFile(unrelated), "unrelated directory removed");
            check(Files.isRegularFile(cache.resolve("format-1")), "workspace marker removed");
            check(Files.readString(dir.resolve("test.userdb/00001.ldb")).equals("newly learned"), "cleanup erased learning");
            check(!workspace(dir).recover(), "committed activation rolled back");
            check(Files.readString(dir.resolve("build/default.yaml")).equals("new"), "new build was not published");
            check(Files.readString(dir.resolve("opencc/second.ocd2")).equals("new second"), "missing generated dictionary");
            DeploymentWorkspace retry = workspace(dir);
            retry.prepare(); retry.discard();
            check(Files.readString(dir.resolve("build/default.yaml")).equals("new"), "retry disturbed active build");
            Path foreign = suite.resolve("collision");
            put(foreign.resolve(".trime-deploy/notes"), "do not remove");
            Path unowned = foreign.resolve(".trime-deploy/retired-" + UUID.randomUUID() + "/private");
            put(unowned, "user file");
            DeploymentWorkspace.cleanRetired(foreign.toFile());
            check(Files.isRegularFile(unowned), "cleanup touched an unowned directory");
            try { workspace(foreign).prepare(); throw new AssertionError("unowned directory accepted"); }
            catch (IOException expected) { check(Files.exists(foreign.resolve(".trime-deploy/notes")), "user file removed"); }
        } finally {
            try (java.util.stream.Stream<Path> files = Files.walk(suite)) {
                for (Path file : files.sorted(Comparator.reverseOrder()).toArray(Path[]::new)) Files.delete(file);
            }
        }
        System.out.println("PASS " + checks + " workspace isolation, publication and crash recovery checks");
    }
}
