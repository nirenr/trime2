/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.share;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import com.osfans.trime.editor.OnlineSchemaSelection;

/** 导入记录保存在应用私有目录，不写入用户资源，也不保存资源内容。 */
public final class ImportHistory {
    public enum State {
        IMPORTED("已导入"), UNDOING("撤销中断（请检查文件）"),
        UNDONE("已撤销"), PARTIAL("部分撤销（保留冲突文件）"),
        RELOCATED("资源管理已封存（不可撤销）");
        public final String label;
        State(String label) { this.label = label; }
    }

    public static final class Entry {
        public final String id, name, sourceName, destination;
        public final ResourceArchive.Type type;
        public final long time;
        private final long sequence;
        public final State state;
        public final List<String> paths;
        public final int skipped, removed, missing, retained;
        public final List<String> notes;
        private final Properties data;

        private Entry(String id, Properties data) throws IOException {
            this.id = id;
            this.data = data;
            try {
                if (!"1".equals(data.getProperty("version"))) throw new IllegalArgumentException();
                name = required(data, "name");
                sourceName = required(data, "source");
                destination = required(data, "destination");
                ResourceArchive.validateName(name);
                type = ResourceArchive.Type.valueOf(required(data, "type"));
                if (type == ResourceArchive.Type.LUA_RESOURCE || type == ResourceArchive.Type.STYLE)
                    throw new IllegalArgumentException();
                time = Long.parseLong(required(data, "time"));
                sequence = Long.parseLong(required(data, "sequence"));
                if (sequence <= 0) throw new IllegalArgumentException();
                state = State.valueOf(required(data, "state"));
                int count = count(data, "count");
                List<String> files = new ArrayList<>();
                Set<String> unique = new HashSet<>();
                for (int i = 0; i < count; i++) {
                    String path = required(data, "file." + i + ".path");
                    ResourceArchive.validatePath(path);
                    if (!required(data, "file." + i + ".sha256").matches("[0-9a-f]{64}"))
                        throw new IllegalArgumentException();
                    Long.parseLong(required(data, "file." + i + ".modified"));
                    if (!unique.add(path)) throw new IllegalArgumentException();
                    files.add(path);
                }
                paths = Collections.unmodifiableList(files);
                int dirs = directoryCount(data);
                for (int i = 0; i < dirs; i++) {
                    String path = required(data, "dir." + i);
                    if (!path.isEmpty()) ResourceArchive.validatePath(path);
                }
                skipped = count(data, "skipped");
                int changes = count(data, "changes");
                for (int i = 0; i < changes; i++) {
                    ResourceArchive.validatePath(required(data, "change." + i + ".path"));
                    if (!required(data, "change." + i + ".after").matches("[0-9a-f]{64}"))
                        throw new IllegalArgumentException();
                    boolean existed = Boolean.parseBoolean(required(data, "change." + i + ".existed"));
                    if (!"true".equals(data.getProperty("change." + i + ".existed"))
                            && !"false".equals(data.getProperty("change." + i + ".existed")))
                        throw new IllegalArgumentException();
                    if (existed) {
                        if (!required(data, "change." + i + ".before").matches("[0-9a-f]{64}"))
                            throw new IllegalArgumentException();
                        Long.parseLong(required(data, "change." + i + ".beforeModified"));
                        if (!required(data, "change." + i + ".backup")
                                .matches(id + "-schema-" + i + "\\.bak")) throw new IllegalArgumentException();
                    }
                }
                removed = count(data, "removed");
                missing = count(data, "missing");
                retained = count(data, "retained");
                List<String> details = new ArrayList<>();
                for (int i = 0; i < count(data, "notes"); i++) details.add(required(data, "note." + i));
                notes = Collections.unmodifiableList(details);
            } catch (IllegalArgumentException error) {
                throw new IOException("导入记录损坏：" + id, error);
            }
        }
    }

    private final File directory;

    public ImportHistory(File directory) { this.directory = directory; }

    private static String required(Properties data, String key) {
        String value = data.getProperty(key);
        if (value == null) throw new IllegalArgumentException(key);
        return value;
    }

    private static int count(Properties data, String key) {
        int count = Integer.parseInt(data.getProperty(key, "0"));
        if (count < 0 || count > 20000) throw new IllegalArgumentException(key);
        return count;
    }

    private static int directoryCount(Properties data) {
        int count = Integer.parseInt(data.getProperty("dirs", "0"));
        if (count < 0 || count > 640001) throw new IllegalArgumentException("dirs");
        return count;
    }

    static final class CreatedFile {
        final File file;
        final String sha256;
        final long modified;

        CreatedFile(File file, String sha256) {
            this.file = file;
            this.sha256 = sha256;
            this.modified = file.lastModified();
        }
    }

    /** 在安装成功返回前写入记录；写入失败由安装器回滚本次新增文件。 */
    String record(ResourceArchive.Type type, String sourceName, File destination,
                List<CreatedFile> files, List<File> directories, int skipped) throws IOException {
        Properties data = new Properties();
        data.setProperty("version", "1");
        data.setProperty("type", type.name());
        data.setProperty("name", destination.getName());
        data.setProperty("source", sourceName);
        data.setProperty("destination", destination.getCanonicalPath());
        data.setProperty("time", Long.toString(System.currentTimeMillis()));
        // 用递增序号判断导入先后，避免系统时间调整或同一毫秒导入导致误判。
        long sequence = 0;
        for (Entry entry : list()) sequence = Math.max(sequence, entry.sequence);
        if (sequence == Long.MAX_VALUE) throw new IOException("导入记录编号已达上限");
        data.setProperty("sequence", Long.toString(sequence + 1));
        data.setProperty("skipped", Integer.toString(skipped));
        data.setProperty("state", State.IMPORTED.name());
        data.setProperty("count", Integer.toString(files.size()));
        for (int i = 0; i < files.size(); i++) {
            CreatedFile created = files.get(i);
            String path = relative(destination, created.file);
            data.setProperty("file." + i + ".path", path);
            data.setProperty("file." + i + ".sha256", created.sha256);
            data.setProperty("file." + i + ".modified", Long.toString(created.modified));
        }
        data.setProperty("dirs", Integer.toString(directories.size()));
        for (int i = 0; i < directories.size(); i++) {
            File created = directories.get(i);
            data.setProperty("dir." + i, created.equals(destination) ? "" : relative(destination, created));
        }
        if (Thread.currentThread().isInterrupted()) throw new IOException("操作已取消");
        String id = UUID.randomUUID().toString();
        new Entry(id, data); // 写入前校验记录格式。
        save(id, data);
        return id;
    }

    /** Journal the enabled-scheme patch so import undo can restore the previous default.custom.yaml. */
    void updateSchemaList(String id, File destination, List<String> schemaIds) throws IOException {
        if (id == null || schemaIds.isEmpty()) throw new IOException("没有可更新的方案导入记录");
        synchronized (ResourceArchive.class) {
            Entry entry = read(id);
            if (entry.state != State.IMPORTED || !entry.destination.equals(destination.getCanonicalPath()))
                throw new IOException("导入记录已变化，无法保存方案选择");
            File target = ResourceArchive.child(destination, "default.custom.yaml");
            boolean existed = target.isFile();
            if (target.exists() && !existed) throw new IOException("default.custom.yaml 不是普通文件");
            if (existed && !target.getCanonicalFile().equals(target.getAbsoluteFile()))
                throw new IOException("default.custom.yaml 路径含有链接");
            byte[] before = existed ? readBytes(target, 1024 * 1024) : new byte[0];
            String updated;
            try {
                updated = OnlineSchemaSelection.apply(new String(before, StandardCharsets.UTF_8), schemaIds);
            } catch (IllegalArgumentException error) {
                throw new IOException("无法更新方案启用列表：" + error.getMessage(), error);
            }
            byte[] after = updated.getBytes(StandardCharsets.UTF_8);
            if (java.util.Arrays.equals(before, after)) return;

            Properties data = entry.data;
            int index = count(data, "changes");
            String prefix = "change." + index + ".";
            String backupName = entry.id + "-schema-" + index + ".bak";
            File backup = ResourceArchive.child(directory, backupName);
            if (existed) {
                writeBytes(backup, before);
                data.setProperty(prefix + "beforeModified", Long.toString(target.lastModified()));
            }
            data.setProperty(prefix + "path", "default.custom.yaml");
            data.setProperty(prefix + "existed", Boolean.toString(existed));
            data.setProperty(prefix + "after", hash(after));
            if (existed) {
                data.setProperty(prefix + "before", hash(before));
                data.setProperty(prefix + "backup", backupName);
            }
            data.setProperty("changes", Integer.toString(index + 1));
            save(entry.id, data);
            try {
                writeAtomic(target, after);
            } catch (IOException error) {
                data.remove(prefix + "path"); data.remove(prefix + "existed"); data.remove(prefix + "after");
                data.remove(prefix + "before"); data.remove(prefix + "backup");
                data.setProperty("changes", Integer.toString(index));
                save(entry.id, data);
                if (backup.exists()) backup.delete();
                throw error;
            }
        }
    }

    private static byte[] readBytes(File file, int limit) throws IOException {
        if (file.length() > limit) throw new IOException("default.custom.yaml 过大，无法安全更新");
        try (FileInputStream input = new FileInputStream(file)) {
            byte[] bytes = new byte[limit + 1];
            int count = 0, read;
            while ((read = input.read(bytes, count, bytes.length - count)) != -1) {
                count += read;
                if (count > limit) throw new IOException("default.custom.yaml 过大，无法安全更新");
            }
            return java.util.Arrays.copyOf(bytes, count);
        }
    }

    private static String hash(byte[] bytes) throws IOException {
        return hex(newDigest().digest(bytes));
    }

    private static void writeBytes(File target, byte[] bytes) throws IOException {
        try (FileOutputStream output = new FileOutputStream(target)) {
            output.write(bytes);
            output.getFD().sync();
        }
    }

    private static void writeAtomic(File target, byte[] bytes) throws IOException {
        File temporary = File.createTempFile("schema-list-", ".tmp", target.getParentFile());
        try {
            writeBytes(temporary, bytes);
            android.system.Os.rename(temporary.getAbsolutePath(), target.getAbsolutePath());
        } catch (android.system.ErrnoException error) {
            throw new IOException("无法原子更新 default.custom.yaml", error);
        } finally {
            if (temporary.exists()) temporary.delete();
        }
    }

    private static String relative(File root, File file) throws IOException {
        String base = root.getCanonicalPath() + File.separator;
        String path = file.getCanonicalPath();
        if (!path.startsWith(base) || !path.equals(file.getAbsolutePath()))
            throw new IOException("资源路径已变化：" + file);
        return ResourceArchive.validatePath(path.substring(base.length()).replace(File.separatorChar, '/'));
    }

    static MessageDigest newDigest() throws IOException {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IOException(impossible);
        }
    }

    static String hex(byte[] bytes) {
        StringBuilder hex = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            int value = b & 255;
            hex.append(Character.forDigit(value >>> 4, 16)).append(Character.forDigit(value & 15, 16));
        }
        return hex.toString();
    }

    private static String fingerprint(File file) throws IOException {
        if (!file.isFile() || !file.getCanonicalFile().equals(file.getAbsoluteFile()))
            throw new IOException("不是普通资源文件：" + file);
        MessageDigest digest = newDigest();
        try (BufferedInputStream input = new BufferedInputStream(new FileInputStream(file))) {
            byte[] buffer = new byte[64 * 1024];
            int n;
            while ((n = input.read(buffer)) != -1) {
                if (Thread.currentThread().isInterrupted()) throw new IOException("操作已取消");
                digest.update(buffer, 0, n);
            }
        }
        return hex(digest.digest());
    }

    private File recordFile(String id) throws IOException {
        if (!id.matches("[0-9a-f-]{36}")) throw new IOException("无效的记录编号");
        return ResourceArchive.child(directory, id + ".properties");
    }

    private Entry read(String id) throws IOException {
        Properties data = new Properties();
        try (FileInputStream input = new FileInputStream(recordFile(id))) {
            data.load(input);
        } catch (IllegalArgumentException error) {
            throw new IOException("导入记录损坏：" + id, error);
        }
        return new Entry(id, data);
    }

    private void save(String id, Properties data) throws IOException {
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("无法创建导入记录目录");
        File target = recordFile(id);
        File temporary = File.createTempFile("record-", ".tmp", directory);
        try {
            try (FileOutputStream output = new FileOutputStream(temporary)) {
                data.store(output, "Chinese Rabbit import history");
                output.getFD().sync();
            }
            // 同目录替换，避免读取到只写了一半的记录。
            if (!temporary.renameTo(target)) throw new IOException("无法保存导入记录");
        } finally {
            if (temporary.exists()) temporary.delete();
        }
    }

    public List<Entry> list() throws IOException {
        synchronized (ResourceArchive.class) {
            List<Entry> entries = new ArrayList<>();
            if (!directory.exists()) return entries;
            File[] files = directory.listFiles();
            if (files == null) throw new IOException("无法读取导入记录");
            for (File file : files) {
                if (Thread.currentThread().isInterrupted()) throw new IOException("操作已取消");
                String name = file.getName();
                if (name.endsWith(".properties")) entries.add(read(name.substring(0, name.length() - 11)));
            }
            Collections.sort(entries, (a, b) -> Long.compare(b.sequence, a.sequence));
            return entries;
        }
    }

    /**
     * 资源管理移动目录或方案前，封存受影响的记录。
     * 不修改旧记录中的路径：新建同名资源后，旧撤销任务也不能删除它。
     * 若移动失败，记录仍保守地保持封存；实际资源文件没有被记录操作修改。
     */
    void retire(File destination, Set<String> affectedPaths) throws IOException {
        retire(destination, affectedPaths, null);
    }

    /** 主题内的配色被移动时，仅封存包含该目录文件的导入批次。 */
    void retireSubtree(File destination, String relativeDirectory) throws IOException {
        ResourceArchive.validatePath(relativeDirectory);
        retire(destination, null, relativeDirectory + "/");
    }

    private void retire(File destination, Set<String> affectedPaths, String prefix) throws IOException {
        synchronized (ResourceArchive.class) {
            String path = destination.getCanonicalPath();
            for (Entry entry : list()) {
                if (entry.state != State.IMPORTED || !entry.destination.equals(path)) continue;
                boolean affected = affectedPaths == null && prefix == null;
                for (String imported : entry.paths) {
                    if (affectedPaths != null && affectedPaths.contains(imported)
                            || prefix != null && imported.startsWith(prefix)) affected = true;
                }
                for (int i = 0; i < count(entry.data, "changes"); i++) {
                    String changed = required(entry.data, "change." + i + ".path");
                    if (affectedPaths != null && affectedPaths.contains(changed)
                            || prefix != null && changed.startsWith(prefix)) affected = true;
                }
                if (!affected) continue;
                Properties data = entry.data;
                data.setProperty("state", State.RELOCATED.name());
                data.setProperty("notes", "1");
                data.setProperty("note.0", "资源管理已移动、移除或尝试移动该资源；为保护同名资源，旧记录不再支持撤销。");
                save(entry.id, data);
            }
        }
    }

    /** 仅撤销这次实际创建且未改变的文件；不递归删除任何资源目录。 */
    public Entry undo(Entry requested, File resourceRoot) throws IOException {
        synchronized (ResourceArchive.class) {
            Entry entry = read(requested.id);
            if (entry.state != State.IMPORTED) throw new IOException("此记录已撤销、中断或封存，不能再次撤销");
            File destination = ResourceArchive.child(resourceRoot, entry.name);
            if (!destination.getAbsolutePath().equals(entry.destination))
                throw new IOException("资源根目录已变化，不能撤销旧路径");
            // 同名文件后来又被导入，即使字节相同也不能由旧记录删除。
            Set<String> newerPaths = new HashSet<>();
            for (Entry other : list()) {
                if (!other.id.equals(entry.id) && other.destination.equals(entry.destination)
                        && other.sequence > entry.sequence) {
                    newerPaths.addAll(other.paths);
                    for (int i = 0; i < count(other.data, "changes"); i++)
                        newerPaths.add(required(other.data, "change." + i + ".path"));
                }
            }
            Properties data = entry.data;
            data.setProperty("state", State.UNDOING.name());
            save(entry.id, data);
            int removed = 0, missing = 0, retained = 0;
            List<String> notes = new ArrayList<>();
            for (int i = count(data, "changes") - 1; i >= 0; i--) {
                String prefix = "change." + i + ".";
                String path = required(data, prefix + "path");
                try {
                    if (newerPaths.contains(path)) throw new IOException("文件属于后续导入");
                    File file = ResourceArchive.child(destination, path);
                    boolean existed = Boolean.parseBoolean(required(data, prefix + "existed"));
                    if (!file.exists() && !existed) continue;
                    if (existed && file.isFile() && fingerprint(file).equals(required(data, prefix + "before"))) continue;
                    if (!file.isFile() || !fingerprint(file).equals(required(data, prefix + "after")))
                        throw new IOException("文件已修改");
                    if (existed) {
                        File backup = ResourceArchive.child(directory, required(data, prefix + "backup"));
                        if (!fingerprint(backup).equals(required(data, prefix + "before")))
                            throw new IOException("原配置备份已损坏");
                        writeAtomic(file, readBytes(backup, 1024 * 1024));
                        long modified = Long.parseLong(required(data, prefix + "beforeModified"));
                        file.setLastModified(modified);
                        long restoredTime = file.lastModified();
                        for (int j = 0; j < count(data, "count"); j++) {
                            if (path.equals(required(data, "file." + j + ".path")))
                                data.setProperty("file." + j + ".modified", Long.toString(restoredTime));
                        }
                    } else if (!file.delete()) {
                        throw new IOException("无法删除新建配置");
                    }
                } catch (IOException | SecurityException error) {
                    retained++;
                    notes.add(path + "：" + error.getMessage());
                }
            }
            // 入口文件原本最后安装，撤销时反向删除，避免半成品入口继续被识别。
            for (int i = entry.paths.size() - 1; i >= 0; i--) {
                String path = entry.paths.get(i);
                try {
                    if (Thread.currentThread().isInterrupted()) throw new IOException("操作已取消");
                    if (!destination.getCanonicalFile().equals(destination.getAbsoluteFile()))
                        throw new IOException("目标目录已变化");
                    File file = ResourceArchive.child(destination, path);
                    if (!file.exists()) { missing++; continue; }
                    long modified = Long.parseLong(required(data, "file." + i + ".modified"));
                    if (newerPaths.contains(path) || file.lastModified() != modified
                            || !fingerprint(file).equals(required(data, "file." + i + ".sha256"))
                            || file.lastModified() != modified
                            || !file.getCanonicalFile().equals(file.getAbsoluteFile())) {
                        throw new IOException("文件已修改或属于后续导入");
                    }
                    if (!file.delete()) throw new IOException("无法删除文件");
                    removed++;
                } catch (IOException | SecurityException error) {
                    retained++;
                    notes.add(path + "：" + error.getMessage());
                }
            }
            // 只清理本次新建且现在为空的目录，保留后来新增的文件及既有目录。
            if (!Thread.currentThread().isInterrupted()) {
                for (int i = directoryCount(data) - 1; i >= 0; i--) {
                    try {
                        if (!destination.getCanonicalFile().equals(destination.getAbsoluteFile())) break;
                        String path = required(data, "dir." + i);
                        File folder = path.isEmpty() ? destination : ResourceArchive.child(destination, path);
                        String[] children = folder.list();
                        if (children != null && children.length == 0) folder.delete();
                    } catch (IOException | SecurityException ignored) { }
                }
            }
            data.setProperty("state", (retained == 0 ? State.UNDONE : State.PARTIAL).name());
            data.setProperty("removed", Integer.toString(removed));
            data.setProperty("missing", Integer.toString(missing));
            data.setProperty("retained", Integer.toString(retained));
            data.setProperty("notes", Integer.toString(notes.size()));
            for (int i = 0; i < notes.size(); i++) data.setProperty("note." + i, notes.get(i));
            save(entry.id, data);
            for (int i = 0; i < count(data, "changes"); i++) {
                String backup = data.getProperty("change." + i + ".backup");
                if (backup != null) {
                    File file = ResourceArchive.child(directory, backup);
                    if (file.exists()) file.delete();
                }
            }
            return new Entry(entry.id, data);
        }
    }
}
