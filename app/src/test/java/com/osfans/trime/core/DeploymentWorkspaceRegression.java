/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.core;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** Interrupt a publication at every rename, including first-time creation of a generated dictionary. */
public final class DeploymentWorkspaceRegression {
    private static int checks;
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

    public static void main(String[] args) throws Exception {
        queuedInput();
        Path suite = Files.createTempDirectory("trime-workspace-test-");
        try {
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
