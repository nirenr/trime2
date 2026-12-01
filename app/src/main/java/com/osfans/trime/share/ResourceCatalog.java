/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.share;

import com.osfans.trime.share.ResourceArchive.Type;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.HashSet;
import java.util.Set;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.UUID;

/** 资源目录浏览与移动操作，不加载 Lua，也不访问正在运行的 Rime 引擎。 */
public final class ResourceCatalog {
    private static final String SCHEMA_SUFFIX = ".schema.yaml";
    private static final String CUSTOM_SUFFIX = ".custom.yaml";
    private static final String METADATA = "resource.properties";
    private static final String PAYLOAD = "payload";
    private static final int MAX_METADATA_BYTES = 16 * 1024;

    private ResourceCatalog() { }

    public static final class Item {
        public final Type type;
        public final String name;
        public final String group;
        public final boolean shared;
        public final boolean incomplete;
        private final File root;

        private Item(Type type, String name, String group, boolean shared,
                     boolean incomplete, File root) {
            this.type = type;
            this.name = name;
            this.group = group;
            this.shared = shared;
            this.incomplete = incomplete;
            this.root = root;
        }

        public String label() {
            return name + (shared ? " · 共享目录" : group == null ? "" : " · " + group);
        }

        public File location() throws IOException {
            if (type == Type.SCHEMA) {
                return ResourceArchive.child(schemaDirectory(), name + SCHEMA_SUFFIX);
            }
            if (type == Type.STYLE) {
                return ResourceArchive.resourceDirectory(styleDirectory(root, group), name);
            }
            return ResourceArchive.resourceDirectory(root, name);
        }

        private File schemaDirectory() throws IOException {
            return shared ? root.getCanonicalFile() : ResourceArchive.resourceDirectory(root, group);
        }
    }

    public static final class Backup {
        public final Type type;
        public final String name, group;
        public final long time;
        public final File directory;
        private final File root;
        private final boolean extendedSchema;

        private Backup(Type type, String name, String group, long time, File directory, File root,
                       boolean extendedSchema) {
            this.type = type;
            this.name = name;
            this.group = group;
            this.time = time;
            this.directory = directory;
            this.root = root;
            this.extendedSchema = extendedSchema;
        }
    }

    public static List<Item> list(Type type, File root, File shared) throws IOException {
        List<Item> result = new ArrayList<>();
        if (type == Type.SCHEMA) {
            for (File group : directories(root)) {
                collectSchemas(result, root, group, group.getName(), false);
            }
            if (shared != null && shared.isDirectory()) {
                collectSchemas(result, shared, shared.getCanonicalFile(), null, true);
            }
        } else if (type == Type.THEME || type == Type.TOOL || type == Type.GROUP) {
            for (File directory : directories(root)) {
                File main = new File(directory, "main.lua");
                boolean incomplete = type != Type.GROUP && (!main.isFile() || !isDirect(main));
                result.add(new Item(type, directory.getName(), null, false, incomplete, root));
            }
        } else {
            throw new IOException("不支持的资源类型");
        }
        result.sort(Comparator.comparing(Item::label, String.CASE_INSENSITIVE_ORDER));
        return result;
    }

    /** 配色属于主题，按主题 ID 定位，绝不使用当前主题的全局路径代替。 */
    private static File styleDirectory(File themesRoot, String theme) throws IOException {
        File directory = ResourceArchive.resourceDirectory(themesRoot, theme);
        return ResourceArchive.child(directory, "styles");
    }

    public static List<Item> listStyles(File themesRoot, String theme) throws IOException {
        List<Item> result = new ArrayList<>();
        File styles = styleDirectory(themesRoot, theme);
        for (File directory : directories(styles)) {
            File main = new File(directory, "main.lua");
            boolean incomplete = !main.isFile() || !isDirect(main);
            result.add(new Item(Type.STYLE, directory.getName(), theme, false, incomplete, themesRoot));
        }
        result.sort(Comparator.comparing(Item::label, String.CASE_INSENSITIVE_ORDER));
        return result;
    }

    private static List<File> directories(File root) throws IOException {
        List<File> result = new ArrayList<>();
        for (File file : children(root.getCanonicalFile())) {
            checkInterrupted();
            if (!file.isDirectory() || !isDirect(file)) continue;
            try { ResourceArchive.validateName(file.getName()); }
            catch (IOException ignored) { continue; }
            result.add(file);
        }
        return result;
    }

    private static void collectSchemas(List<Item> result, File root, File directory,
                                       String group, boolean shared) throws IOException {
        for (File file : children(directory)) {
            checkInterrupted();
            String filename = file.getName();
            if (!filename.endsWith(SCHEMA_SUFFIX) || !file.isFile() || !isDirect(file)) continue;
            String id = filename.substring(0, filename.length() - SCHEMA_SUFFIX.length());
            try { ResourceArchive.validateName(id); }
            catch (IOException ignored) { continue; }
            result.add(new Item(Type.SCHEMA, id, group, shared, false, root));
        }
    }

    private static File[] children(File directory) throws IOException {
        File[] files = directory.listFiles();
        if (files != null) return files;
        if (!directory.exists()) return new File[0];
        throw new IOException("无法读取目录：" + directory);
    }

    private static boolean isDirect(File file) throws IOException {
        return file.getCanonicalFile().equals(file.getAbsoluteFile());
    }

    private static void checkInterrupted() throws IOException {
        if (Thread.currentThread().isInterrupted()) throw new IOException("操作已取消");
    }

    /** 只列出可导出文件；方案仅列自身源码和定制文件，不把公用词典视为其私有资源。 */
    public static Map<String, File> files(Item item) throws IOException {
        if (item.type != Type.SCHEMA) return ResourceArchive.collect(item.location());
        Map<String, File> files = new TreeMap<>();
        File directory = item.schemaDirectory();
        File main = item.location();
        if (!main.isFile()) throw new IOException("方案源码不存在：" + item.name);
        files.put(main.getName(), main);
        File custom = ResourceArchive.child(directory, item.name + CUSTOM_SUFFIX);
        if (custom.exists()) {
            if (!custom.isFile()) throw new IOException("方案补丁不是普通文件：" + custom);
            files.put(custom.getName(), custom);
        }
        return files;
    }

    /** 删除前的文件选择快照；本组关联文件允许选择，风险仅作提示。 */
    public static final class SchemaRemovalFile {
        public final String path, detail;
        public final boolean required, selectable, selectedByDefault, caution;
        public final long size;
        private final long modified;
        private final File file;

        private SchemaRemovalFile(String path, File file, String detail, boolean required,
                                  boolean selectable, boolean selectedByDefault, boolean caution) {
            this.path = path;
            this.file = file;
            this.detail = detail;
            this.required = required;
            this.selectable = selectable;
            this.selectedByDefault = selectedByDefault;
            this.caution = caution;
            this.size = file.length();
            this.modified = file.lastModified();
        }

        private boolean sameFile(SchemaRemovalFile other) {
            return other != null && file.equals(other.file) && size == other.size && modified == other.modified;
        }
    }

    public static final class SchemaRemovalPlan {
        public final Item item;
        public final List<SchemaRemovalFile> files;
        private final File shared;

        private SchemaRemovalPlan(Item item, File shared, List<SchemaRemovalFile> files) {
            this.item = item;
            this.shared = shared;
            this.files = Collections.unmodifiableList(files);
        }
    }

    /** 仅限制不安全路径及运行时数据；本组共用配置由用户确认是否移动。 */
    private static boolean schemaPathAllowed(String path) throws IOException {
        ResourceArchive.validatePath(path);
        for (String part : path.split("/")) if (ResourceArchive.excluded(part)) return false;
        return true;
    }

    public static SchemaRemovalPlan inspectSchemaRemoval(Item item, File shared) throws IOException {
        synchronized (ResourceArchive.class) {
            if (item.type != Type.SCHEMA || item.shared) throw new IOException("只能删除本地方案");
            Map<String, File> own = files(item);
            Map<String, File> local = ResourceArchive.collect(item.schemaDirectory());
            Map<String, File> common = shared == null ? Collections.emptyMap() : ResourceArchive.collect(shared);
            Map<String, File> effective = new TreeMap<>(common);
            effective.putAll(local);
            Set<String> related = ResourceArchive.suggestedSchemaFiles(effective, item.name);
            related.addAll(own.keySet());

            // 反向检查同一组可用的其他方案及全局配置。静态分析可能多报，仅用于风险提示，不强制禁止删除。
            Set<String> otherReferences = ResourceArchive.suggestedSchemaFiles(effective, "default", true);
            for (String id : ResourceArchive.schemaIds(effective)) {
                checkInterrupted();
                if (!id.equals(item.name)) {
                    otherReferences.addAll(ResourceArchive.suggestedSchemaFiles(effective, id));
                }
            }
            String main = item.name + SCHEMA_SUFFIX;
            if (common.containsKey(main)) {
                // 本地同名方案删除后，共享版本可能重新生效，仍需提示其依赖风险。
                Map<String, File> fallback = new TreeMap<>(effective);
                fallback.put(main, common.get(main));
                otherReferences.addAll(ResourceArchive.suggestedSchemaFiles(fallback, item.name));
            }
            List<SchemaRemovalFile> result = new ArrayList<>();
            for (String path : related) {
                File file = effective.get(path);
                if (file == null) file = own.get(path);
                if (file == null) continue;
                boolean required = path.equals(main);
                boolean usedElsewhere = otherReferences.contains(path);
                boolean selectable = !required && local.containsKey(path) && schemaPathAllowed(path);
                String lower = path.toLowerCase(java.util.Locale.ROOT);
                boolean ownPatch = path.equals(item.name + CUSTOM_SUFFIX);
                boolean otherConfig = !required && !ownPatch && (lower.endsWith(SCHEMA_SUFFIX)
                        || lower.endsWith(CUSTOM_SUFFIX) || lower.equals("default.yaml")
                        || lower.equals("rime.lua"));
                boolean caution = usedElsewhere || otherConfig || common.containsKey(path);
                String detail;
                if (required) {
                    detail = "方案入口 · 必选";
                } else if (!local.containsKey(path)) {
                    detail = "共享目录 · 不属于本组，本次不移动";
                } else if (!selectable) {
                    detail = "运行时或不安全文件 · 不移动";
                } else {
                    detail = ownPatch ? "本方案定制补丁" : "关联资源";
                    if (otherConfig) detail += " · 其他方案或公共配置";
                }
                if (local.containsKey(path)) {
                    if (usedElsewhere) detail += " · 其他方案或全局配置可能引用";
                    if (common.containsKey(path)) detail += " · 删除本组副本后可能回退共享版本";
                    if (caution) detail += " · 谨慎删除";
                }
                result.add(new SchemaRemovalFile(path, file, detail, required, selectable,
                        required || (selectable && ownPatch && !caution), caution));
            }
            // 入口与默认勾选项置顶，其余按普通关联、风险关联、组外资源排列。
            result.sort(Comparator.comparingInt((SchemaRemovalFile f) -> f.required ? 0
                    : f.selectedByDefault ? 1 : f.selectable ? (f.caution ? 3 : 2) : 4).thenComparing(f -> f.path));
            return new SchemaRemovalPlan(item, shared, result);
        }
    }

    /** 确认时重新检索依赖并复核选中的文件，防止旧预检结果误删新资源。 */
    public static Backup removeSchema(SchemaRemovalPlan plan, Set<String> selected,
                                      String theme, String group, ImportHistory history) throws IOException {
        synchronized (ResourceArchive.class) {
            requireMutable(plan.item, theme, group);
            SchemaRemovalPlan latest = inspectSchemaRemoval(plan.item, plan.shared);
            Map<String, SchemaRemovalFile> previous = new TreeMap<>();
            for (SchemaRemovalFile file : plan.files) previous.put(file.path, file);
            Map<String, File> chosen = new TreeMap<>();
            Set<String> requested = new HashSet<>(selected);
            requested.add(plan.item.name + SCHEMA_SUFFIX);
            for (SchemaRemovalFile file : latest.files) {
                if (!requested.contains(file.path)) continue;
                SchemaRemovalFile old = previous.get(file.path);
                if ((!file.required && (!file.selectable || old == null || !old.selectable))
                        || !file.sameFile(old) || !file.detail.equals(old.detail)) {
                    throw new IOException("文件或依赖关系已变化，请重新选择：" + file.path);
                }
                chosen.put(file.path, file.file);
            }
            if (!chosen.keySet().equals(requested)) throw new IOException("关联文件已变化，请重新选择");
            return removeInternal(plan.item, theme, group, history, chosen, true);
        }
    }

    public static String protection(Item item, String selectedTheme, String selectedGroup) {
        if (item.shared) return "共享方案仅供查看与导出";
        if (item.type == Type.STYLE && item.name.equalsIgnoreCase("light")) {
            return "默认回退配色受保护";
        }
        if (item.type == Type.THEME) {
            if (item.name.equalsIgnoreCase(selectedTheme)) return "当前主题正在使用，请先切换主题";
            if (item.name.equalsIgnoreCase("default")) return "内置默认主题受保护";
        }
        if (item.type == Type.GROUP || item.type == Type.SCHEMA) {
            String group = item.type == Type.GROUP ? item.name : item.group;
            if (group.equalsIgnoreCase(selectedGroup)) return "当前方案组正在使用，请先切换方案组";
            if (item.type == Type.GROUP && group.equalsIgnoreCase("default")) return "默认方案组受保护";
        }
        return null;
    }

    /** 日间、夜间各自保存配色 ID，不能只保护当前正在显示的配色。 */
    public static String styleProtection(String name, String day, String night) {
        if (name.equalsIgnoreCase(day) || name.equalsIgnoreCase(night)) {
            return "已设为日间或夜间配色，请先切换配色";
        }
        return null;
    }

    private static void requireMutable(Item item, String theme, String group) throws IOException {
        String reason = protection(item, theme, group);
        if (reason != null) throw new IOException(reason);
        checkInterrupted();
    }

    private static File unusedName(File directory, String name) throws IOException {
        File target = ResourceArchive.child(directory, name);
        for (File file : children(directory.getCanonicalFile())) {
            if (file.getName().equalsIgnoreCase(name)) throw new IOException("目标名称已存在：" + file.getName());
        }
        return target;
    }

    private static void move(File source, File target) throws IOException {
        if (!source.exists() || !isDirect(source)) throw new IOException("源文件不存在或路径已变化：" + source);
        unusedName(target.getParentFile(), target.getName());
        // 同一文件系统移动，失败时不改用复制后删除，避免大型词库复制一半而丢失数据。
        if (!source.renameTo(target)) throw new IOException("无法移动：" + source.getName());
    }

    private static void moveSchemaFile(File source, File target) throws IOException {
        if (!source.isFile()) throw new IOException("方案资源不是普通文件：" + source);
        move(source, target);
    }

    private static void retireDirectory(Item item, File directory, ImportHistory history) throws IOException {
        if (item.type == Type.STYLE) {
            File theme = ResourceArchive.resourceDirectory(item.root, item.group);
            // 配色的导入记录属于整个主题，按相对目录前缀封存，避免旧记录误删同名新配色。
            history.retireSubtree(theme, "styles/" + directory.getName());
        } else {
            history.retire(directory, null);
        }
    }

    /** 仅改目录 ID；不猜测或重写其他主题/方案/脚本中的引用。 */
    public static void rename(Item item, String newName, String theme, String group,
                              ImportHistory history) throws IOException {
        synchronized (ResourceArchive.class) {
            requireMutable(item, theme, group);
            if (item.type == Type.SCHEMA) throw new IOException("方案 ID 涉及内部引用，不能直接重命名");
            ResourceArchive.validateName(newName);
            if (item.name.equals(newName)) return;
            if ((item.type == Type.THEME || item.type == Type.GROUP) && newName.equalsIgnoreCase("default")) {
                throw new IOException("default 为保留名称");
            }
            File source = item.location();
            File target = unusedName(source.getParentFile(), newName);
            // 移动前封存旧路径的撤销记录，避免将来同名资源被旧记录误删。
            retireDirectory(item, source, history);
            retireDirectory(item, target, history);
            move(source, target);
        }
    }

    private static File backupRoot(File root) throws IOException {
        File canonical = root.getCanonicalFile();
        File parent = canonical.getParentFile();
        if (parent == null) throw new IOException("无效的资源根目录");
        // 放在资源根目录之外：不进入主题/工具/方案组的正常列表，也不会被整组导出。
        return ResourceArchive.child(parent, ".resource-backups-" + canonical.getName());
    }

    /** 删除先移动到可恢复备份，保留包括用户数据库在内的原始目录内容。 */
    public static Backup remove(Item item, String theme, String group, ImportHistory history) throws IOException {
        synchronized (ResourceArchive.class) {
            requireMutable(item, theme, group);
            Map<String, File> schemaFiles = item.type == Type.SCHEMA ? files(item) : null;
            return removeInternal(item, theme, group, history, schemaFiles, false);
        }
    }

    private static Backup removeInternal(Item item, String theme, String group, ImportHistory history,
                                         Map<String, File> schemaFiles, boolean extendedSchema) throws IOException {
        synchronized (ResourceArchive.class) {
            requireMutable(item, theme, group);
            File source = item.location();
            File backups = backupRoot(item.root);
            if (!backups.isDirectory() && !backups.mkdirs()) throw new IOException("无法创建资源备份目录");
            File slot = ResourceArchive.child(backups, UUID.randomUUID().toString());
            if (!slot.mkdir()) throw new IOException("无法创建资源备份");
            Backup backup = new Backup(item.type, item.name, item.group, System.currentTimeMillis(), slot,
                    item.root, extendedSchema);
            File payload = ResourceArchive.child(slot, PAYLOAD);
            try {
                writeBackup(backup);
                if (item.type == Type.SCHEMA) {
                    if (!payload.mkdir()) throw new IOException("无法创建备份文件目录");
                    history.retire(item.schemaDirectory(), schemaFiles.keySet());
                    // 先移除方案入口，再按相对路径移动选中的文件；失败时尽量复原。
                    moveSchemaFile(source, ResourceArchive.child(payload, source.getName()));
                    for (Map.Entry<String, File> entry : schemaFiles.entrySet()) {
                        checkInterrupted();
                        if (!entry.getValue().equals(source)) {
                            moveSchemaFile(entry.getValue(), schemaTarget(payload, entry.getKey(), true));
                        }
                    }
                } else {
                    retireDirectory(item, source, history);
                    move(source, payload);
                }
                return backup;
            } catch (IOException error) {
                if (item.type == Type.SCHEMA && payload.isDirectory()) {
                    try { restoreSchemaFiles(backup, payload, item.schemaDirectory()); }
                    catch (IOException rollback) { error.addSuppressed(rollback); }
                }
                try {
                    if (backup.type == Type.SCHEMA) pruneEmptyDirectories(payload);
                    if (!hasPayload(backup)) cleanupSlot(backup);
                } catch (IOException cleanup) { error.addSuppressed(cleanup); }
                throw new IOException(error.getMessage() + "；若存在残留，可在已删除资源中恢复：" + slot, error);
            }
        }
    }

    private static void writeBackup(Backup backup) throws IOException {
        Properties metadata = new Properties();
        metadata.setProperty("version", backup.extendedSchema ? "2" : "1");
        metadata.setProperty("type", backup.type.name());
        metadata.setProperty("name", backup.name);
        if (backup.group != null) metadata.setProperty("group", backup.group);
        metadata.setProperty("time", Long.toString(backup.time));
        try (FileOutputStream output = new FileOutputStream(ResourceArchive.child(backup.directory, METADATA))) {
            metadata.store(output, "Chinese Rabbit resource backup");
            output.getFD().sync();
        }
    }

    private static Backup readBackup(File root, File slot, Type rootType) throws IOException {
        if (!slot.getName().matches("[0-9a-f-]{36}") || !slot.isDirectory() || !isDirect(slot)) {
            throw new IOException("无效的资源备份目录");
        }
        File record = ResourceArchive.child(slot, METADATA);
        if (!record.isFile() || record.length() > MAX_METADATA_BYTES) {
            throw new IOException("资源备份记录不存在或过大：" + slot.getName());
        }
        Properties metadata = new Properties();
        try (FileInputStream input = new FileInputStream(record)) {
            metadata.load(input);
            String version = metadata.getProperty("version");
            if (!"1".equals(version) && !"2".equals(version)) throw new IllegalArgumentException();
            boolean extendedSchema = "2".equals(version);
            Type type = Type.valueOf(metadata.getProperty("type"));
            if (extendedSchema && type != Type.SCHEMA) throw new IllegalArgumentException();
            if (type != rootType && !(rootType == Type.GROUP && type == Type.SCHEMA)
                    && !(rootType == Type.THEME && type == Type.STYLE)) throw new IllegalArgumentException();
            String name = ResourceArchive.validateName(metadata.getProperty("name"));
            String group = type == Type.SCHEMA || type == Type.STYLE
                    ? ResourceArchive.validateName(metadata.getProperty("group")) : null;
            long time = Long.parseLong(metadata.getProperty("time"));
            return new Backup(type, name, group, time, slot, root, extendedSchema);
        } catch (IllegalArgumentException | NullPointerException error) {
            throw new IOException("资源备份记录损坏：" + slot.getName(), error);
        }
    }

    public static List<Backup> backups(Type rootType, File root) throws IOException {
        synchronized (ResourceArchive.class) {
            List<Backup> result = new ArrayList<>();
            for (File slot : children(backupRoot(root))) {
                checkInterrupted();
                if (!slot.isDirectory() || !isDirect(slot)) continue;
                // 不把空的中断记录当作可恢复资源；不自动删除未知目录。
                try {
                    Backup backup = readBackup(root, slot, rootType);
                    if (hasPayload(backup)) result.add(backup);
                } catch (IOException ignored) { }
            }
            result.sort((a, b) -> Long.compare(b.time, a.time));
            return result;
        }
    }

    private static boolean hasPayload(Backup backup) throws IOException {
        File payload = ResourceArchive.child(backup.directory, PAYLOAD);
        return payload.isDirectory() && (backup.type != Type.SCHEMA || children(payload).length > 0);
    }

    private static Backup reload(Backup requested) throws IOException {
        Type rootType = requested.type == Type.SCHEMA ? Type.GROUP
                : requested.type == Type.STYLE ? Type.THEME : requested.type;
        File slot = ResourceArchive.child(backupRoot(requested.root), requested.directory.getName());
        Backup backup = readBackup(requested.root, slot, rootType);
        if (backup.type != requested.type || !backup.name.equals(requested.name)
                || !java.util.Objects.equals(backup.group, requested.group) || backup.time != requested.time
                || backup.extendedSchema != requested.extendedSchema || !hasPayload(backup)) throw new IOException("备份已变化，请刷新列表");
        return backup;
    }

    public static void restore(Backup requested, String theme, String group, ImportHistory history) throws IOException {
        synchronized (ResourceArchive.class) {
            checkInterrupted();
            Backup backup = reload(requested);
            File payload = ResourceArchive.child(backup.directory, PAYLOAD);
            if (backup.type == Type.SCHEMA) {
                if (backup.group.equalsIgnoreCase(group)) throw new IOException("请先切换当前方案组");
                File destination = ResourceArchive.resourceDirectory(backup.root, backup.group);
                List<String> names = schemaBackupNames(backup, payload);
                for (String name : names) schemaTarget(destination, name, false);
                history.retire(destination, new java.util.HashSet<>(names));
                restoreSchemaFiles(backup, payload, destination);
            } else if (backup.type == Type.STYLE) {
                File styles = styleDirectory(backup.root, backup.group);
                File destination = unusedName(styles, backup.name);
                history.retireSubtree(ResourceArchive.resourceDirectory(backup.root, backup.group),
                        "styles/" + backup.name);
                move(payload, destination);
            } else {
                if ((backup.type == Type.THEME && backup.name.equalsIgnoreCase(theme))
                        || (backup.type == Type.GROUP && backup.name.equalsIgnoreCase(group))) {
                    throw new IOException("请先切换当前资源");
                }
                File destination = unusedName(backup.root.getCanonicalFile(), backup.name);
                history.retire(destination, null);
                move(payload, destination);
            }
            cleanupSlot(backup);
        }
    }

    /** 逐级核对目录名称（含大小写）和符号链接，预检时不创建任何目录。 */
    private static File schemaTarget(File root, String path, boolean createParents) throws IOException {
        ResourceArchive.validatePath(path);
        String[] parts = path.split("/");
        File directory = root;
        for (int i = 0; i < parts.length - 1; i++) {
            File next = ResourceArchive.child(directory, parts[i]);
            for (File existing : children(directory)) {
                if (existing.getName().equalsIgnoreCase(parts[i]) && !existing.getName().equals(parts[i])) {
                    throw new IOException("目录名称大小写冲突：" + existing.getName());
                }
            }
            if (next.exists() && !next.isDirectory()) throw new IOException("父路径不是目录：" + next);
            if (createParents && !next.isDirectory() && !next.mkdir()) throw new IOException("无法创建目录：" + next);
            directory = next;
        }
        return unusedName(directory, parts[parts.length - 1]);
    }

    private static List<String> schemaBackupNames(Backup backup, File payload) throws IOException {
        List<String> names = new ArrayList<>();
        collectSchemaBackupNames(backup, payload, "", names);
        // 先恢复依赖，再恢复其他方案入口，最后恢复本次删除的主方案入口。
        names.sort(Comparator.comparingInt((String path) -> path.equals(backup.name + SCHEMA_SUFFIX) ? 2
                : path.endsWith(SCHEMA_SUFFIX) ? 1 : 0)
                .thenComparing(path -> path));
        return names;
    }

    private static void collectSchemaBackupNames(Backup backup, File directory, String prefix,
                                                 List<String> names) throws IOException {
        for (File file : children(directory)) {
            String path = prefix + file.getName();
            ResourceArchive.validatePath(path);
            if (!isDirect(file) || ResourceArchive.excluded(file.getName())) {
                throw new IOException("备份含有不安全路径：" + path);
            }
            if (backup.extendedSchema && file.isDirectory()) {
                collectSchemaBackupNames(backup, file, path + "/", names);
            } else if (file.isFile() && (backup.extendedSchema ? schemaPathAllowed(path)
                    : path.equals(backup.name + SCHEMA_SUFFIX) || path.equals(backup.name + CUSTOM_SUFFIX))) {
                names.add(path);
            } else throw new IOException("备份含有未知文件：" + path);
        }
    }

    private static void restoreSchemaFiles(Backup backup, File payload, File destination) throws IOException {
        List<String> names = schemaBackupNames(backup, payload);
        for (String name : names) schemaTarget(destination, name, false);
        List<String> restored = new ArrayList<>();
        try {
            for (String name : names) {
                moveSchemaFile(ResourceArchive.child(payload, name), schemaTarget(destination, name, true));
                restored.add(name);
            }
        } catch (IOException error) {
            for (int i = restored.size() - 1; i >= 0; i--) {
                String name = restored.get(i);
                try { moveSchemaFile(ResourceArchive.child(destination, name), schemaTarget(payload, name, true)); }
                catch (IOException rollback) { error.addSuppressed(rollback); }
            }
            throw error;
        }
    }

    /** 仅清理备份中已经搬空的目录，不触碰原方案组的目录。 */
    private static void pruneEmptyDirectories(File directory) throws IOException {
        if (!directory.isDirectory() || !isDirect(directory)) return;
        for (File file : children(directory)) if (file.isDirectory()) pruneEmptyDirectories(file);
        directory.delete(); // 非空目录会保留。
    }

    private static void cleanupSlot(Backup backup) throws IOException {
        File payload = ResourceArchive.child(backup.directory, PAYLOAD);
        // 只能清理空目录和本模块的记录，绝不在恢复结束后递归删除残留数据。
        if (backup.type == Type.SCHEMA) pruneEmptyDirectories(payload);
        else if (payload.isDirectory()) payload.delete();
        if (!payload.exists()) {
            ResourceArchive.child(backup.directory, METADATA).delete();
            backup.directory.delete();
        }
    }

    /** 永久删除只作用于备份目录，不跟随符号链接；不会接触原资源路径。 */
    public static void purge(Backup requested) throws IOException {
        synchronized (ResourceArchive.class) {
            Backup backup = reload(requested);
            deleteBackupTree(ResourceArchive.child(backup.directory, PAYLOAD));
            cleanupSlot(backup);
        }
    }

    private static void deleteBackupTree(File file) throws IOException {
        checkInterrupted();
        if (file.isDirectory() && isDirect(file)) {
            for (File child : children(file)) deleteBackupTree(child);
        }
        if (!file.delete()) throw new IOException("无法删除备份文件：" + file.getName());
    }
}
