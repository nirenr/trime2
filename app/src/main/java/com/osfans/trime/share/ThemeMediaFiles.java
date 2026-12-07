package com.osfans.trime.share;

import com.osfans.trime.theme.MediaResourcePaths;

import java.io.*;
import java.util.*;

/** 主题媒体的路径规则与文件操作。与运行时 Style/KeyStyle 的查找顺序一致。 */
public final class ThemeMediaFiles {
    public enum Kind {
        IMAGE("images", "图片", "image/*", "png", "jpg", "jpeg", "webp", "gif", "bmp", "svg"),
        SOUND("sounds", "音效", "audio/*", "ogg", "wav", "mp3", "m4a", "aac", "flac", "opus");
        public final String folder, label, mime;
        private final Set<String> extensions;
        Kind(String folder, String label, String mime, String... extensions) {
            this.folder = folder; this.label = label; this.mime = mime;
            this.extensions = new HashSet<>(Arrays.asList(extensions));
        }
        public boolean accepts(String name) {
            int dot = name.lastIndexOf('.');
            return dot > 0 && extensions.contains(name.substring(dot + 1).toLowerCase(Locale.ROOT));
        }
    }
    public static final long MAX_BYTES = 32L * 1024 * 1024;
    private ThemeMediaFiles() { }

    public static final class Scope {
        final File root;
        public final String theme, style;
        public Scope(File root, String theme, String style) {
            this.root = root; this.theme = theme; this.style = style;
        }
        File themeDirectory() throws IOException { return ResourceArchive.resourceDirectory(root, theme); }
        File styleDirectory() throws IOException {
            if (style == null) throw new IOException("未指定配色");
            return ResourceArchive.resourceDirectory(ResourceArchive.child(themeDirectory(), "styles"), style);
        }
        File directory(Kind kind, boolean local) throws IOException {
            return local ? styleDirectory() : ResourceArchive.child(themeDirectory(), kind.folder);
        }
    }

    public static final class Entry {
        public final File file;
        public final String reference;
        // 引用名可省略媒体目录，但删除和恢复必须使用真实相对路径。
        final String relativePath;
        public final boolean local, shadowed;
        final long size, modified;
        Entry(File file, String reference, String relativePath, boolean local, boolean shadowed) {
            this.file = file; this.reference = reference; this.relativePath = relativePath;
            this.local = local; this.shadowed = shadowed;
            size = file.length(); modified = file.lastModified();
        }
        public String label() {
            return reference + "\n" + (local ? "配色目录" : "主题共享目录")
                    + (shadowed ? " · 被配色同名文件覆盖" : "");
        }
    }

    /** 仅列出实际可用的媒体；配色同名文件优先，隐藏/备份及链接由 collect 过滤。 */
    public static List<Entry> list(Scope scope, Kind kind, boolean includeShadowed) throws IOException {
        synchronized (ResourceArchive.class) {
            List<Entry> result = new ArrayList<>();
            File style = scope.style == null ? null : scope.styleDirectory();
            if (style != null) append(result, style, kind, true, null, includeShadowed);
            append(result, scope.directory(kind, false), kind, false, style, includeShadowed);
            return result;
        }
    }

    private static void append(List<Entry> result, File directory, Kind kind, boolean local,
                               File style, boolean includeShadowed) throws IOException {
        for (Map.Entry<String, File> pair : ResourceArchive.collect(directory).entrySet()) {
            String path = pair.getKey();
            if (!kind.accepts(path)) continue;
            String reference = path;
            // 新目录中的文件优先使用不带 images/、sounds/ 的引用。
            // 若旧版直接路径存在同名文件，保留显式路径以准确选中此文件。
            if (local && path.startsWith(kind.folder + "/")) {
                String shortName = path.substring(kind.folder.length() + 1);
                if (pair.getValue().equals(findLocal(directory, kind, shortName))) {
                    reference = shortName;
                }
            }
            boolean shadowed = !local && style != null && findLocal(style, kind, reference) != null;
            if (!shadowed || includeShadowed) {
                result.add(new Entry(pair.getValue(), reference, path, local, shadowed));
            }
        }
    }

    private static File findLocal(File style, Kind kind, String reference) throws IOException {
        for (String path : MediaResourcePaths.styleReferences(kind.folder, reference)) {
            File file = ResourceArchive.child(style, path);
            if (file.isFile()) return file;
        }
        return null;
    }

    public static File resolve(Scope scope, Kind kind, String reference) throws IOException {
        if (reference == null || reference.isEmpty()) return null;
        if (scope.style != null) {
            File local = findLocal(scope.styleDirectory(), kind, reference);
            if (local != null) return local;
        }
        File shared = ResourceArchive.child(scope.directory(kind, false), reference);
        return shared.isFile() ? shared : null;
    }

    public interface Validator { void validate(File file) throws Exception; }

    /** 先完整写入临时文件并验证，再以新名称安装；绝不覆盖既有资源。 */
    public static Entry add(Scope scope, Kind kind, boolean local, String name,
                            InputStream input, Validator validator) throws Exception {
        synchronized (ResourceArchive.class) {
            ResourceArchive.validateName(name);
            if (!kind.accepts(name)) throw new IOException("不支持的" + kind.label + "文件格式：" + name);
            File owner = scope.directory(kind, local);
            File directory = local ? ResourceArchive.child(owner, kind.folder) : owner;
            if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("无法创建媒体目录");
            File temp = File.createTempFile(".media-", name.substring(name.lastIndexOf('.')), directory);
            try {
                try (FileOutputStream output = new FileOutputStream(temp)) {
                    ResourceArchive.copy(input, output, MAX_BYTES, null);
                    output.getFD().sync();
                }
                if (temp.length() == 0) throw new IOException("文件为空");
                validator.validate(temp);
                String reference;
                File target;
                int dot = name.lastIndexOf('.');
                for (int n = 0; ; n++) {
                    if (n > 10000) throw new IOException("同名文件过多");
                    String candidate = n == 0 ? name : name.substring(0, dot) + "-" + n + name.substring(dot);
                    target = ResourceArchive.child(directory, candidate);
                    reference = candidate;
                    if (!existsIgnoringCase(directory, candidate)
                            && !referenceExists(scope, kind, reference)
                            && (!local || !referenceExists(scope, kind, kind.folder + "/" + reference))) break;
                }
                if (Thread.currentThread().isInterrupted()) throw new IOException("操作已取消");
                if (!temp.renameTo(target)) throw new IOException("无法安装媒体文件");
                return new Entry(target, reference, local ? kind.folder + "/" + reference : reference, local, false);
            } finally {
                if (temp.exists()) temp.delete();
            }
        }
    }

    private static boolean referenceExists(Scope scope, Kind kind, String reference) throws IOException {
        if (scope.style != null) {
            File style = scope.styleDirectory();
            for (String path : MediaResourcePaths.styleReferences(kind.folder, reference)) {
                if (ResourceArchive.child(style, path).exists()) return true;
            }
        }
        return ResourceArchive.child(scope.directory(kind, false), reference).exists();
    }

    private static boolean existsIgnoringCase(File directory, String name) throws IOException {
        String[] children = directory.list();
        if (children == null) throw new IOException("无法读取目录：" + directory);
        for (String child : children) if (name.equalsIgnoreCase(child)) return true;
        return false;
    }

    // 媒体单文件备份独立于整主题备份，放在资源根之外，不进入导出包。
    private static File trashRoot(Scope scope, Kind kind) throws IOException {
        File root = scope.root.getCanonicalFile();
        File parent = root.getParentFile();
        if (parent == null) throw new IOException("无效的主题根目录");
        String path = ".theme-media-backups/" + ResourceArchive.validateName(scope.theme)
                + (scope.style == null ? "/theme/" : "/styles/" + ResourceArchive.validateName(scope.style) + "/")
                + kind.folder;
        return ResourceArchive.child(parent, path);
    }

    public static final class Backup {
        public final String reference;
        public final File file;
        final File slot;
        final long size, modified;
        Backup(String reference, File file, File slot) {
            this.reference = reference; this.file = file; this.slot = slot;
            size = file.length(); modified = file.lastModified();
        }
    }

    /** 删除仅移动当前列表所属目录中的文件，不允许配色管理误删主题共用文件。 */
    public static void remove(Scope scope, Kind kind, Entry entry, ImportHistory history) throws IOException {
        synchronized (ResourceArchive.class) {
            boolean local = scope.style != null;
            if (entry.local != local) throw new IOException("主题共用文件请在主题媒体管理中操作");
            File source = ResourceArchive.child(scope.directory(kind, local), entry.relativePath);
            if (!kind.accepts(entry.reference) || !source.equals(entry.file) || !source.isFile()
                    || source.length() != entry.size || source.lastModified() != entry.modified) {
                throw new IOException("文件已变化，请刷新列表");
            }
            File slot = ResourceArchive.child(trashRoot(scope, kind), UUID.randomUUID().toString());
            File payload = ResourceArchive.child(slot, "payload/" + entry.relativePath);
            if (!payload.getParentFile().mkdirs()) throw new IOException("无法创建媒体备份");
            String relative = local ? "styles/" + scope.style + "/" + entry.relativePath : kind.folder + "/" + entry.relativePath;
            try {
                history.retire(scope.themeDirectory(), Collections.singleton(relative));
                if (!source.renameTo(payload)) throw new IOException("无法移动媒体文件");
            } catch (IOException error) {
                ResourceArchive.deleteTree(slot);
                throw error;
            }
        }
    }

    public static List<Backup> backups(Scope scope, Kind kind) throws IOException {
        synchronized (ResourceArchive.class) {
            List<Backup> result = new ArrayList<>();
            File root = trashRoot(scope, kind);
            File[] slots = root.listFiles();
            if (slots == null) return result;
            for (File slot : slots) {
                if (!slot.getName().matches("[0-9a-f-]{36}") || !slot.isDirectory()) continue;
                File payload = ResourceArchive.child(ResourceArchive.child(root, slot.getName()), "payload");
                for (Map.Entry<String, File> pair : ResourceArchive.collect(payload).entrySet()) {
                    if (kind.accepts(pair.getKey())) result.add(new Backup(pair.getKey(), pair.getValue(), slot));
                }
            }
            return result;
        }
    }

    public static void restore(Scope scope, Kind kind, Backup backup, ImportHistory history) throws IOException {
        synchronized (ResourceArchive.class) {
            File source = checkedBackup(scope, kind, backup);
            boolean local = scope.style != null;
            File target = ResourceArchive.child(scope.directory(kind, local), backup.reference);
            File parent = target.getParentFile();
            if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("无法创建媒体目录");
            if (existsIgnoringCase(parent, target.getName())) throw new IOException("同名文件已存在，不覆盖");
            String relative = local ? "styles/" + scope.style + "/" + backup.reference : kind.folder + "/" + backup.reference;
            history.retire(scope.themeDirectory(), Collections.singleton(relative));
            if (!source.renameTo(target)) throw new IOException("无法恢复媒体文件");
            pruneBackup(source, backup.slot);
        }
    }

    private static File checkedBackup(Scope scope, Kind kind, Backup backup) throws IOException {
        String id = backup.slot.getName();
        if (!id.matches("[0-9a-f-]{36}")) throw new IOException("无效的媒体备份");
        File slot = ResourceArchive.child(trashRoot(scope, kind), id);
        File source = ResourceArchive.child(slot, "payload/" + backup.reference);
        if (!source.equals(backup.file) || !source.isFile() || !kind.accepts(backup.reference)
                || source.length() != backup.size || source.lastModified() != backup.modified) {
            throw new IOException("备份已变化，请刷新列表");
        }
        return source;
    }

    public static void purge(Scope scope, Kind kind, Backup backup) throws IOException {
        synchronized (ResourceArchive.class) {
            File source = checkedBackup(scope, kind, backup);
            if (!source.delete()) throw new IOException("无法永久删除媒体备份");
            pruneBackup(source, backup.slot);
        }
    }

    private static void pruneBackup(File source, File slot) {
        // 只清理空目录，不删除备份中可能存在的其他文件。
        for (File dir = source.getParentFile(); dir != null && !dir.equals(slot.getParentFile()); dir = dir.getParentFile()) {
            if (!dir.delete()) break;
        }
    }
}
