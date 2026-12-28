/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.core;

import java.io.*;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.function.Consumer;

/** The worker prepares a private job. Only the input process publishes or recovers pending/. */
final class DeploymentWorkspace {
    private static final String FORMAT = "Trime workspace 1";
    private static final String UUID_NAME = "[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}";
    private final File group, root, pending;
    final File job, user;
    private final String token;
    private final Consumer<String> progress;
    private final FileOperations files;

    interface FileOperations {
        void rename(File src, File dst) throws IOException;
        default void checkpoint(String phase, File file) throws IOException {}
    }

    DeploymentWorkspace(File group, String token) throws IOException {
        this(group, token, message -> {});
    }

    DeploymentWorkspace(File group, String token, Consumer<String> progress) throws IOException {
        this(group, token, progress, DeploymentWorkspace::rename);
    }

    DeploymentWorkspace(File group, String token, Consumer<String> progress, FileOperations files) throws IOException {
        this.group = group.getCanonicalFile();
        this.token = UUID.fromString(token).toString();
        this.progress = progress;
        this.files = files;
        root = child(this.group, ".trime-deploy");
        pending = child(root, "pending");
        job = child(root, "job-" + this.token);
        user = new File(job, "user");
    }

    private static File child(File parent, String name) throws IOException {
        File file = new File(parent, name);
        if (!file.equals(file.getCanonicalFile())) throw new IOException("部署路径含有链接：" + file);
        return file;
    }

    private static File[] children(File dir) throws IOException {
        File[] entries = dir.listFiles();
        if (entries == null) throw new IOException("无法读取目录：" + dir);
        Arrays.sort(entries);
        return entries;
    }

    private static void mkdir(File dir) throws IOException {
        if (!dir.mkdir() && !dir.isDirectory()) throw new IOException("无法创建目录：" + dir);
    }

    private static String state(File file) {
        if (file == null) return "不存在";
        return file.getAbsolutePath() + " {存在=" + file.exists()
                + ", 目录=" + file.isDirectory() + ", 可写=" + file.canWrite() + "}";
    }

    private static IOException moveFailure(File src, File dst, String reason, Throwable cause) {
        File parent = dst == null ? null : dst.getParentFile();
        String detail = "无法移动 " + src + " → " + dst + "：" + reason
                + "；源状态：" + state(src)
                + "；目标状态：" + state(dst)
                + "；目标父目录状态：" + state(parent);
        return cause == null ? new IOException(detail) : new IOException(detail, cause);
    }

    private void move(File src, File dst) throws IOException {
        if (dst.exists()) throw moveFailure(src, dst, "目标已存在", null);
        if (!src.exists()) throw moveFailure(src, dst, "源文件不存在", null);
        File parent = dst.getParentFile();
        if (parent == null || !parent.isDirectory())
            throw moveFailure(src, dst, "目标目录不存在", null);
        files.rename(src, dst);
    }

    private static void rename(File src, File dst) throws IOException {
        try {
            // File.renameTo() hides the OS error on Android, which makes storage failures
            // indistinguishable from collisions. Os.rename preserves the same atomic move
            // semantics while exposing errno (for example EACCES, EBUSY or EXDEV).
            Class<?> os = Class.forName("android.system.Os");
            Method rename = os.getMethod("rename", String.class, String.class);
            rename.invoke(null, src.getAbsolutePath(), dst.getAbsolutePath());
        } catch (ClassNotFoundException | NoSuchMethodException | IllegalAccessException unavailable) {
            if (!src.renameTo(dst))
                throw moveFailure(src, dst,
                        "系统拒绝重命名（可能是目录权限或文件系统限制）", unavailable);
        } catch (InvocationTargetException failure) {
            Throwable cause = failure.getCause() == null ? failure : failure.getCause();
            String reason = cause.getClass().getSimpleName() + ": " + cause.getMessage();
            throw moveFailure(src, dst, reason, cause);
        } catch (SecurityException failure) {
            throw moveFailure(src, dst,
                    failure.getClass().getSimpleName() + ": " + failure.getMessage(), failure);
        }
    }

    private static void remove(File file) throws IOException {
        if (file.equals(file.getCanonicalFile()) && file.isDirectory()) {
            for (File entry : children(file)) remove(entry);
        }
        if (!file.delete() && file.exists()) throw new IOException("无法清理：" + file);
    }

    private static void write(File file, String value) throws IOException {
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(value.getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        }
    }

    private void ensureOwned() throws IOException {
        File marker = child(root, "format-1");
        if (!marker.isFile()) {
            mkdir(root);
            if (children(root).length != 0) throw new IOException("部署缓存目录已被占用：" + root);
            write(marker, FORMAT);
        }
    }

    /** Only the input process sweeps retired transactions, on one background queue. */
    static void cleanRetired(File group) throws IOException {
        File root = child(group.getCanonicalFile(), ".trime-deploy");
        File marker = child(root, "format-1");
        if (!marker.isFile() || marker.length() != FORMAT.length()) return;
        try (BufferedReader in = new BufferedReader(new InputStreamReader(new FileInputStream(marker), StandardCharsets.UTF_8))) {
            if (!FORMAT.equals(in.readLine())) return;
        }
        IOException failure = null;
        for (File entry : children(root)) {
            if (!entry.getName().matches("retired-" + UUID_NAME) || !entry.isDirectory()) continue;
            try {
                remove(child(root, entry.getName()));
            } catch (IOException e) {
                if (failure == null) failure = e;
                else failure.addSuppressed(e);
            }
        }
        if (failure != null) throw failure;
    }

    private static boolean source(String name) {
        return !name.startsWith(".") && !name.equals("build") && !name.equals("sync")
                && !name.equals("trash") && !name.equals("logs") && !name.equals("installation.yaml")
                && !name.equals("user.yaml") && !name.contains(".userdb") && !name.endsWith(".log")
                && !name.endsWith(".tmp") && !name.endsWith("~");
    }

    private static void copy(File src, File dst) throws IOException {
        byte[] buffer = new byte[128 * 1024];
        try (InputStream in = new FileInputStream(src); OutputStream out = new FileOutputStream(dst)) {
            int n;
            while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
        }
        // Native config dependency tracking uses source mtimes.
        dst.setLastModified(src.lastModified());
    }

    private static void walk(File dir, String prefix, File dest, MessageDigest hash) throws IOException {
        for (File file : children(dir)) {
            String name = file.getName();
            if (!source(name)) continue;
            child(dir, name);
            String path = prefix + name;
            File output = dest == null ? null : new File(dest, name);
            hash.update(path.getBytes(StandardCharsets.UTF_8));
            hash.update((byte) 0);
            if (file.isDirectory()) {
                hash.update((byte) 'D');
                if (output != null) mkdir(output);
                walk(file, path + "/", output, hash);
            } else if (file.isFile()) {
                hash.update((file.length() + "/" + file.lastModified() + "\n").getBytes(StandardCharsets.UTF_8));
                if (output != null) copy(file, output);
            } else throw new IOException("无法读取部署源文件：" + file);
        }
    }

    private String stamp(File dest) throws IOException {
        try {
            MessageDigest hash = MessageDigest.getInstance("SHA-256");
            walk(group, "", dest, hash);
            StringBuilder text = new StringBuilder();
            for (byte b : hash.digest()) text.append(String.format(Locale.ROOT, "%02x", b & 255));
            return text.toString();
        } catch (NoSuchAlgorithmException e) { throw new AssertionError(e); }
    }

    String prepare() throws IOException {
        ensureOwned();
        if (pending.exists()) throw new IOException("上次切换尚未恢复");
        // Requests in the deployment process are serialized, including stale jobs after a disconnect.
        for (File old : children(root)) {
            if (old.getName().matches("job-" + UUID_NAME)) remove(old);
        }
        mkdir(job);
        mkdir(user);
        String sourceStamp = stamp(user);
        File build = child(group, "build"), staged = new File(user, "build");
        mkdir(staged);
        // Reuse compiled configs and binary assets. Rime checks source dependency
        // timestamps to rebuild changed configs; the live build remains isolated.
        if (build.isDirectory()) copyBuildAssets(build, staged);
        return sourceStamp;
    }

    private static void copyBuildAssets(File build, File staged) throws IOException {
        for (File file : children(build)) {
            String name = file.getName();
            if (!source(name)) continue;
            child(build, name);
            File target = new File(staged, name);
            if (file.isDirectory()) { mkdir(target); copyBuildAssets(file, target); }
            else if (file.isFile()) copy(file, target);
        }
    }

    boolean unchanged(String expected) throws IOException { return expected.equals(stamp(null)); }

    void seal(List<String> dictionaries) throws IOException {
        File next = new File(job, "next");
        mkdir(next);
        mkdir(new File(job, "old"));
        move(child(user, "build"), new File(next, "build"));
        StringBuilder manifest = new StringBuilder("build\n");
        for (String name : dictionaries) {
            checkOutput(name);
            move(child(child(user, "opencc"), name), new File(next, name));
            manifest.append(name).append('\n');
        }
        write(new File(job, "files"), manifest.toString());
        remove(user);
    }

    private static void checkOutput(String name) throws IOException {
        if (!name.endsWith(".ocd2") || name.startsWith(".") || name.contains("/") || name.contains("\\")
                || name.contains("\n") || name.contains("\r")) throw new IOException("无效的 OpenCC 文件名：" + name);
    }

    private List<String> outputs(File transaction) throws IOException {
        List<String> names = new ArrayList<>();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(new FileInputStream(child(transaction, "files")), StandardCharsets.UTF_8))) {
            if (!"build".equals(in.readLine())) throw new IOException("工作区切换记录损坏");
            names.add("build");
            String name;
            while ((name = in.readLine()) != null) { checkOutput(name); names.add(name); }
        }
        return names;
    }

    private File live(String name) throws IOException {
        return name.equals("build") ? child(group, "build") : child(child(group, "opencc"), name);
    }

    // Copy publication has its own journal: next/build remains present while the
    // live directory is overwritten, so the original rename-only recovery rule
    // must not infer the publication state from next/build's existence.
    private void recordCopy(String name, String value) throws IOException {
        File temporary = child(pending, name + ".tmp");
        write(temporary, value);
        move(temporary, child(pending, name));
        files.checkpoint("record-" + name, new File(pending, name));
    }

    private String readCopy(String name) throws IOException {
        try (BufferedReader in = new BufferedReader(new InputStreamReader(
                new FileInputStream(child(pending, name)), StandardCharsets.UTF_8))) {
            String value = in.readLine();
            if (value == null || in.readLine() != null) throw new IOException("兼容发布记录损坏：" + name);
            return value;
        }
    }

    private void copyTree(File src, File dst) throws IOException {
        if (!src.equals(src.getCanonicalFile()) || !dst.equals(dst.getCanonicalFile()))
            throw new IOException("兼容发布路径含有链接：" + src + " → " + dst);
        if (src.isDirectory()) {
            mkdir(dst);
            files.checkpoint("copy-directory", dst);
            for (File entry : children(src)) copyTree(child(src, entry.getName()), child(dst, entry.getName()));
        } else if (src.isFile()) {
            long expected = src.length(), count = 0;
            byte[] buffer = new byte[128 * 1024];
            try (InputStream in = new FileInputStream(src); FileOutputStream out = new FileOutputStream(dst)) {
                int n;
                while ((n = in.read(buffer)) != -1) {
                    out.write(buffer, 0, n); count += n;
                    files.checkpoint("copy-chunk", dst);
                }
                out.getFD().sync();
            }
            if (count != expected || src.length() != expected || dst.length() != expected)
                throw new IOException("兼容发布文件复制不完整：" + src + " → " + dst);
            dst.setLastModified(src.lastModified());
            files.checkpoint("copy-file", dst);
        } else throw new IOException("无法读取兼容发布文件：" + src);
    }

    private void clearBuild(File current) throws IOException {
        if (!current.exists()) return;
        if (!current.isDirectory()) throw new IOException("工作区 build 不是目录：" + current);
        // Some storage providers permit changing contents but reject moving or
        // deleting the existing directory itself. Keep that directory in place.
        for (File entry : children(current)) {
            remove(child(current, entry.getName()));
            files.checkpoint("clear-build-entry", entry);
        }
    }

    private boolean canCopyAfterMoveFailure(File src, File dst) {
        return src.isDirectory() && !dst.exists() && dst.getParentFile().isDirectory();
    }

    private void publishBuildByCopy(File current, File old, File next, String mode, IOException renameFailure)
            throws IOException {
        try {
            // live: backup is not valid until build-copy-ready is published.
            // old: an earlier atomic move has already completed the backup.
            // empty: the destination had no build before this transaction.
            recordCopy("build-copy", mode);
            progress.accept("目录移动受限，正在兼容发布新工作区");
            if (mode.equals("live")) {
                progress.accept("兼容发布：备份原工作区");
                copyTree(current, old);
                recordCopy("build-copy-ready", "ready");
            }
            progress.accept("兼容发布：复制新编译文件");
            clearBuild(current);
            copyTree(next, current);
            files.checkpoint("copy-published", current);
        } catch (IOException failure) {
            throw new IOException("重命名失败后兼容发布也未完成：" + failure.getMessage()
                    + "；原移动错误：" + renameFailure.getMessage(), failure);
        }
    }

    private void installBuild() throws IOException {
        File current = live("build"), old = child(child(pending, "old"), "build"),
                next = child(child(pending, "next"), "build");
        if (current.exists()) {
            try { move(current, old); }
            catch (IOException failure) {
                if (!canCopyAfterMoveFailure(current, old)) throw failure;
                publishBuildByCopy(current, old, next, "live", failure);
                return;
            }
        }
        try { move(next, current); }
        catch (IOException failure) {
            if (!canCopyAfterMoveFailure(next, current)) throw failure;
            publishBuildByCopy(current, old, next, old.exists() ? "old" : "empty", failure);
        }
    }

    private void recoverCopiedBuild() throws IOException {
        String mode = readCopy("build-copy");
        if (!mode.equals("live") && !mode.equals("old") && !mode.equals("empty"))
            throw new IOException("未知的兼容发布记录：" + mode);
        if (mode.equals("live")) {
            if (!child(pending, "build-copy-ready").exists()) return; // Live build was never changed.
            if (!"ready".equals(readCopy("build-copy-ready")))
                throw new IOException("兼容发布备份记录损坏");
        }
        File current = live("build"), old = child(child(pending, "old"), "build");
        if (!mode.equals("empty") && !old.isDirectory())
            throw new IOException("兼容发布的原工作区备份丢失：" + old);
        progress.accept("兼容发布失败，正在恢复原工作区");
        clearBuild(current);
        if (mode.equals("empty")) {
            if (current.exists()) remove(current);
        } else copyTree(old, current); // Keep the backup intact until the whole recovery commits.
        files.checkpoint("copy-recovered", current);
    }

    private void recoverBuild() throws IOException {
        if (child(pending, "build-copy").exists()) { recoverCopiedBuild(); return; }
        File current = live("build"), old = child(child(pending, "old"), "build"),
                next = child(child(pending, "next"), "build");
        if (!next.exists()) {
            try { move(current, next); }
            catch (IOException failure) {
                if (!canCopyAfterMoveFailure(current, next)) throw failure;
                recordCopy("build-copy", old.exists() ? "old" : "empty");
                recoverCopiedBuild();
                return;
            }
        }
        if (old.exists()) {
            try { move(old, current); }
            catch (IOException failure) {
                if (!canCopyAfterMoveFailure(old, current)) throw failure;
                recordCopy("build-copy", "old");
                recoverCopiedBuild();
            }
        }
    }

    void install() throws IOException {
        List<String> names = outputs(job);
        move(job, pending); // Persist intent before touching any live file.
        for (String name : names) {
            if (name.equals("build")) { installBuild(); continue; }
            File current = live(name);
            if (current.exists()) move(current, child(child(pending, "old"), name));
            move(child(child(pending, "next"), name), current);
        }
    }

    boolean recover() throws IOException {
        if (!pending.exists()) return false;
        ensureOwned();
        for (String name : outputs(pending)) {
            if (name.equals("build")) { recoverBuild(); continue; }
            File old = child(child(pending, "old"), name), next = child(child(pending, "next"), name), current = live(name);
            if (!next.exists()) move(current, next);
            if (old.exists()) move(old, current);
        }
        retire();
        return true;
    }

    void publishInactive() throws IOException {
        try {
            install();
            retire();
        } catch (IOException failure) {
            try { recover(); } catch (IOException rollback) { failure.addSuppressed(rollback); }
            throw failure;
        }
    }

    void retire() throws IOException { move(pending, child(root, "retired-" + token)); }
    void discard() throws IOException { if (job.exists()) remove(job); }
}
