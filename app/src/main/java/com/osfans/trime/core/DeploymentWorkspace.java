/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.core;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

/** The worker prepares a private job. Only the input process publishes or recovers pending/. */
final class DeploymentWorkspace {
    private static final String FORMAT = "Trime workspace 1";
    private static final String UUID_NAME = "[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}";
    private final File group, root, pending;
    final File job, user;
    private final String token;

    DeploymentWorkspace(File group, String token) throws IOException {
        this.group = group.getCanonicalFile();
        this.token = UUID.fromString(token).toString();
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

    private static void move(File src, File dst) throws IOException {
        if (dst.exists() || !src.renameTo(dst)) throw new IOException("无法移动 " + src + " → " + dst);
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
        // Keep binary-only dictionaries, models and plugin assets. Regenerate compiled YAML.
        if (build.isDirectory()) copyBuildAssets(build, staged);
        return sourceStamp;
    }

    private static void copyBuildAssets(File build, File staged) throws IOException {
        for (File file : children(build)) {
            String name = file.getName();
            if (!source(name) || name.endsWith(".yaml")) continue;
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

    void install() throws IOException {
        List<String> names = outputs(job);
        move(job, pending); // Persist intent before touching any live file.
        for (String name : names) {
            File current = live(name);
            if (current.exists()) move(current, child(child(pending, "old"), name));
            move(child(child(pending, "next"), name), current);
        }
    }

    boolean recover() throws IOException {
        if (!pending.exists()) return false;
        ensureOwned();
        for (String name : outputs(pending)) {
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
