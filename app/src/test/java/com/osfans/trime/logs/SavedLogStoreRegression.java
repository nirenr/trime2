/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.logs;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/** Filesystem regressions for shared retention and asynchronous deployment recording. */
public final class SavedLogStoreRegression {
    private static int checks;
    private static void check(boolean condition, String label) {
        checks++; if (!condition) throw new AssertionError(label);
    }
    private static void await(BooleanSupplier condition, String label) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (System.nanoTime() < deadline) {
            if (condition.getAsBoolean()) return;
            Thread.sleep(10);
        }
        throw new AssertionError(label);
    }
    private static File matching(File root, String prefix) {
        File[] files = root.listFiles((dir, name) -> name.startsWith(prefix) && name.endsWith(".log"));
        return files == null || files.length == 0 ? null : files[0];
    }
    private static String text(File file) {
        try { return file == null ? "" : Files.readString(file.toPath(), StandardCharsets.UTF_8); }
        catch (Exception ignored) { return ""; }
    }
    private static void retention(Path base) throws Exception {
        File root = base.resolve("retention").toFile(); root.mkdirs();
        File unrelated = new File(root, "keep.bin"); Files.writeString(unrelated.toPath(), "keep");
        File nested = new File(root, "nested/old.log"); nested.getParentFile().mkdirs(); Files.writeString(nested.toPath(), "keep nested");
        List<File> seeded = new ArrayList<>();
        for (int i = 0; i < 130; i++) {
            File file = new File(root, (i % 2 == 0 ? "crash-" : "deploy-") + i + ".log");
            Files.writeString(file.toPath(), "record " + i); check(file.setLastModified(1000L + i * 1000), "set historical age"); seeded.add(file);
        }
        List<File> listed = SavedLogStore.files(root);
        check(listed.size() == 100, "opening pre-existing mixed logs applies shared count");
        for (int i = 0; i < 130; i++) check(seeded.get(i).exists() == (i >= 30), "delete exactly the oldest mixed records");
        check(listed.get(0).equals(seeded.get(129).getCanonicalFile()), "list newest first");
        File latest = SavedLogStore.save(root, "crash", "中文崩溃\nstacktrace\n");
        check(text(latest).contains("中文崩溃"), "synchronous UTF-8 crash saved before returning");
        check(!seeded.get(30).exists() && latest.exists(), "new crash evicts oldest deployment");
        check(SavedLogStore.files(root).size() == 100, "new crash keeps shared limit");
        check(unrelated.exists() && nested.exists(), "cleanup preserves other files and nested folders");
        File sameMoment = SavedLogStore.save(root, "crash", "second");
        check(!sameMoment.equals(latest) && text(latest).contains("中文崩溃"), "rapid crashes cannot overwrite one another");
    }
    private static void streaming(Path base) throws Exception {
        File root = base.resolve("stream").toFile();
        List<Exception> failures = Collections.synchronizedList(new ArrayList<>());
        SavedLogStore.Session session = SavedLogStore.start(() -> root, "deploy", "部署开始", failures::add);
        session.append("W compiler.cc:42 正在生成词典");
        await(() -> text(matching(root, "deploy-")).contains("正在生成词典"), "in-progress log not flushed");
        File live = matching(root, "deploy-");
        check(text(live).contains("部署开始"), "header is available before completion");
        for (int i = 0; i < 1200; i++) session.append("I native.cc:" + i + " raw entry " + i);
        session.finish("E 失败原因：无法写入文件\n部署失败"); session.append("AFTER FINISH");
        await(() -> text(live).contains("部署失败"), "terminal result not flushed");
        String saved = text(live);
        check(saved.contains("raw entry 0\n") && saved.contains("raw entry 1199\n"), "raw file retains earlier records beyond the UI's 300 entries");
        check(saved.indexOf("raw entry 0\n") < saved.indexOf("raw entry 1199\n"), "buffered output preserves ordering");
        check(saved.contains("W compiler.cc:42") && saved.contains("无法写入文件"), "severity, source and full failure retained");
        check(!saved.contains("AFTER FINISH"), "late logs cannot modify completed tasks");
        check(failures.isEmpty(), "stream recording has no I/O failures");

        File protectedRoot = base.resolve("active-retention").toFile();
        SavedLogStore.Session active = SavedLogStore.start(() -> protectedRoot, "deploy", "long-running", failures::add);
        await(() -> text(matching(protectedRoot, "deploy-")).contains("long-running"), "active log missing");
        File protectedFile = matching(protectedRoot, "deploy-"); protectedFile.setLastModified(1);
        for (int i = 0; i < 110; i++) SavedLogStore.save(protectedRoot, "crash", "crash " + i);
        check(protectedFile.exists(), "ongoing deployment survives newer crash logs");
        check(SavedLogStore.files(protectedRoot).size() == 100, "protected active file still counts toward total 100");
        active.finish("finished after retention");
        await(() -> text(protectedFile).contains("finished after retention"), "active file lost its final result");
    }
    private static void nonblockingAndFailure(Path base) throws Exception {
        File root = base.resolve("blocked").toFile();
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        SavedLogStore.Session blocked = SavedLogStore.start(() -> {
            entered.countDown(); try { release.await(5, TimeUnit.SECONDS); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            return root;
        }, "deploy", "start", e -> { throw new AssertionError(e); });
        check(entered.await(5, TimeUnit.SECONDS), "writer reached storage");
        ExecutorService callers = Executors.newSingleThreadExecutor();
        try {
            Future<?> callback = callers.submit(() -> { blocked.append("native callback returned"); blocked.finish("done"); });
            callback.get(1, TimeUnit.SECONDS); check(true, "engine callback does not wait for storage");
        } finally { release.countDown(); callers.shutdownNow(); }
        await(() -> text(matching(root, "deploy-")).contains("done"), "unblocked log not finished");

        File obstacle = base.resolve("not-a-directory").toFile(); Files.writeString(obstacle.toPath(), "preserve");
        List<Exception> failures = Collections.synchronizedList(new ArrayList<>());
        SavedLogStore.Session failing = SavedLogStore.start(() -> new File(obstacle, "logs"), "deploy", "start", failures::add);
        await(() -> !failures.isEmpty(), "I/O failure not reported");
        failing.append("must not throw"); failing.finish("still must not throw");
        check(failures.size() == 1 && text(obstacle).equals("preserve"), "storage failure is isolated from deployment and existing files");
    }
    private static void concurrent(Path base) throws Exception {
        File root = base.resolve("concurrent").toFile();
        ExecutorService writers = Executors.newFixedThreadPool(4); List<Future<?>> jobs = new ArrayList<>();
        for (int worker = 0; worker < 4; worker++) jobs.add(writers.submit(() -> {
            for (int i = 0; i < 40; i++) try { SavedLogStore.save(root, i % 2 == 0 ? "crash" : "sync", "concurrent"); }
            catch (Exception error) { throw new RuntimeException(error); }
        }));
        try { for (Future<?> job : jobs) job.get(10, TimeUnit.SECONDS); }
        finally { writers.shutdownNow(); }
        List<File> remaining = SavedLogStore.files(root);
        check(remaining.size() == 100, "concurrent saves obey shared cap");
        check(root.listFiles().length == 100, "old logs actually deleted from disk");
        for (File file : remaining) check(text(file).equals("concurrent"), "concurrent writes produce complete files");
    }
    public static void main(String[] args) throws Exception {
        Path base = Files.createTempDirectory(Path.of(args[0]), "saved-log-regression-");
        try {
            retention(base); streaming(base); nonblockingAndFailure(base); concurrent(base);
            System.out.println("PASS " + checks + " shared retention, continuous persistence, concurrency and storage failure checks");
        } finally {
            try (java.util.stream.Stream<Path> paths = Files.walk(base)) {
                paths.sorted(java.util.Comparator.reverseOrder()).forEach(path -> { try { Files.deleteIfExists(path); } catch (Exception ignored) {} });
            }
        }
    }
}
