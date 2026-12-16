/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.share;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.InputStreamReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/** 中文兔资源 ZIP 格式及安全导入导出。此类不依赖 Android，也不执行任何配置脚本。 */
public final class ResourceArchive {
    private static final String MANIFEST = "trime-resource.properties";
    private static final String PAYLOAD = "payload";
    private static final String FORMAT = "trime-resource";
    private static final String VERSION = "1";
    private static final String SCHEMA_SUFFIX = ".schema.yaml";
    private static final int MAX_ENTRIES = 20000;
    private static final int MAX_DEPTH = 32;
    private static final int BUFFER_SIZE = 64 * 1024;
    static final long MAX_ARCHIVE_BYTES = 4L * 1024 * 1024 * 1024;
    private static final long MAX_FILE_BYTES = 2L * 1024 * 1024 * 1024;
    private static final long MAX_TOTAL_BYTES = 4L * 1024 * 1024 * 1024;
    private static final long MAX_MANIFEST_BYTES = 16 * 1024;

    public enum Type {
        THEME("主题"), TOOL("工具"), SCHEMA("输入方案"), GROUP("方案组"),
        LUA_RESOURCE("主题或工具"), // 旧包只有 main.lua 时，不能可靠地区分两者。
        STYLE("配色样式"); // 仅供主题内的本地管理，不作为独立 ZIP 类型。

        public final String label;
        Type(String label) { this.label = label; }
    }

    public static final class PackageData implements AutoCloseable {
        public final Type type;
        public final String name;
        public final int fileCount;
        public final long size;
        public final boolean legacy;
        // 在解压校验的工作线程中生成，切换导入目标时直接复用。
        final List<String> metadata;
        private final File temporaryDir;
        private final File payload;

        private PackageData(Type type, String name, File temporaryDir, File payload,
                            boolean legacy, Map<String, File> files) {
            this.type = type;
            this.name = name;
            this.temporaryDir = temporaryDir;
            this.payload = payload;
            this.legacy = legacy;
            this.fileCount = files.size();
            long total = 0;
            for (File file : files.values()) total += file.length();
            this.size = total;
            this.metadata = ResourceMetadata.importDetails(type, name, files);
        }

        Map<String, File> sourceFiles() throws IOException { return collect(payload); }

        @Override public void close() { deleteTree(temporaryDir); }
    }

    public static final class InstallResult {
        public final File directory;
        /** unchanged 为预检时已存在的相同文件数量。 */
        public final int added, unchanged;
        public final String historyId;
        InstallResult(File directory, int added, int unchanged, String historyId) {
            this.directory = directory;
            this.added = added;
            this.unchanged = unchanged;
            this.historyId = historyId;
        }
    }

    /** 文件状态基于选定的目标目录；共享目录只用于提示，不会被写入。 */
    public enum ImportStatus {
        NEW("新增"), IDENTICAL("内容相同"), CONFLICT("内容冲突"), BLOCKED("路径冲突"),
        SHARED_IDENTICAL("共享文件相同"), SHARED_CONFLICT("共享文件冲突");

        public final String label;
        ImportStatus(String label) { this.label = label; }

        public boolean selectable() {
            return this == NEW || this == SHARED_IDENTICAL || this == SHARED_CONFLICT;
        }

        public boolean selectedByDefault() {
            return this == NEW || this == SHARED_IDENTICAL;
        }
    }

    public static final class ImportFile {
        public final String path;
        public final long size;
        public final ImportStatus status;
        public final String detail;

        private ImportFile(String path, long size, ImportStatus status, String detail) {
            this.path = path;
            this.size = size;
            this.status = status;
            this.detail = detail;
        }
    }

    public static final class ImportPlan {
        public final List<ImportFile> files;
        public final File directory;
        public final boolean existing;
        private final Type type;
        private final PackageData data;
        private final File parent;
        private final String name;
        private final File shared;
        private final Map<String, File> sources;

        private ImportPlan(PackageData data, Type type, File parent, String name, File directory,
                           File shared, Map<String, File> sources, List<ImportFile> files) {
            this.data = data;
            this.type = type;
            this.parent = parent;
            this.name = name;
            this.directory = directory;
            this.shared = shared;
            this.sources = sources;
            this.existing = directory.isDirectory();
            this.files = Collections.unmodifiableList(files);
        }

        public boolean isEntryFile(String path) {
            switch (type) {
                case THEME:
                case TOOL: return path.equals("main.lua");
                case SCHEMA: return path.equals(data.name + SCHEMA_SUFFIX);
                case GROUP: return isGroupEntry(path);
                default: return false;
            }
        }
    }

    /** 复用每个父目录的名称索引，避免大型词典目录逐文件重复枚举。 */
    private static final class DestinationIndex {
        private final Map<File, Map<String, Set<String>>> directories = new HashMap<>();

        private String pathProblem(File root, String path) throws IOException {
            File current = root;
            String[] parts = path.split("/");
            for (int i = 0; i < parts.length; i++) {
                checkInterrupted();
                if (current.exists() && !current.isDirectory()) return "上级路径不是目录：" + current.getName();
                if (current.isDirectory()) {
                    Map<String, Set<String>> names = directories.get(current);
                    if (names == null) {
                        names = new HashMap<>();
                        String[] children = current.list();
                        if (children == null) throw new IOException("无法读取目录：" + current);
                        for (String name : children) {
                            checkInterrupted();
                            String lower = name.toLowerCase(Locale.ROOT);
                            Set<String> variants = names.get(lower);
                            if (variants == null) {
                                variants = new HashSet<>();
                                names.put(lower, variants);
                            }
                            variants.add(name);
                        }
                        directories.put(current, names);
                    }
                    Set<String> variants = names.get(parts[i].toLowerCase(Locale.ROOT));
                    if (variants != null && (variants.size() != 1 || !variants.contains(parts[i]))) {
                        return "名称大小写冲突：" + parts[i];
                    }
                }
                File next = new File(current, parts[i]);
                if (!next.getCanonicalFile().equals(next.getAbsoluteFile())) {
                    return "路径指向非预期位置：" + parts[i];
                }
                // 拒绝悬空符号链接等已经存在却无法识别为普通文件的条目。
                if (!next.exists() && current.isDirectory()) {
                    Map<String, Set<String>> names = directories.get(current);
                    if (names != null && names.containsKey(parts[i].toLowerCase(Locale.ROOT))) {
                        return "无法识别的现有路径：" + parts[i];
                    }
                }
                if (i < parts.length - 1 && next.exists() && !next.isDirectory()) {
                    return "上级路径不是目录：" + parts[i];
                }
                current = next;
            }
            return current.exists() && !current.isFile() ? "目标不是普通文件" : null;
        }
    }

    private ResourceArchive() {}

    /** 不分享运行时数据库、部署产物、日志和编辑器备份。普通配置仍可能包含隐私。 */
    static boolean excluded(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.startsWith(".") || lower.equals("__macosx")
                || lower.equals("build") || lower.equals("sync")
                || lower.equals("cache") || lower.equals("logs")
                || lower.equals("lock") || lower.equals("log") || lower.equals("log.old")
                || lower.equals("user.yaml") || lower.equals("installation.yaml")
                || lower.contains(".userdb") || lower.endsWith(".bak")
                || lower.endsWith(".log") || lower.endsWith(".tmp")
                || lower.endsWith("~");
    }

    public static String validateName(String name) throws IOException {
        if (name == null || name.length() > 128 || name.startsWith(".")
                || excluded(name)) throw new IOException("无效的资源名称：" + name);
        validateSegment(name);
        if (!name.equals(name.trim())) throw new IOException("资源名称不能包含首尾空格");
        return name;
    }

    private static void validateSegment(String segment) throws IOException {
        if (segment.isEmpty() || segment.length() > 255 || segment.equals(".")
                || segment.equals("..") || segment.endsWith(".") || segment.endsWith(" ")) {
            throw new IOException("不安全的路径名称：" + segment);
        }
        for (int i = 0; i < segment.length(); i++) {
            char ch = segment.charAt(i);
            if (Character.isISOControl(ch) || "\\/:*?\"<>|".indexOf(ch) >= 0) {
                throw new IOException("不安全的路径字符：" + segment);
            }
        }
    }

    static String validatePath(String path) throws IOException {
        if (path.length() > 1024 || path.split("/", -1).length > MAX_DEPTH) {
            throw new IOException("资源路径过长或嵌套过深");
        }
        for (String part : path.split("/", -1)) validateSegment(part);
        return path;
    }

    static File child(File parent, String path) throws IOException {
        validatePath(path);
        File base = parent.getCanonicalFile();
        File target = new File(base, path);
        // 拒绝符号链接及任何实际指向目标目录之外的路径。
        if (!target.getCanonicalFile().equals(target.getAbsoluteFile())) {
            throw new IOException("路径指向非预期位置：" + path);
        }
        return target;
    }

    static File resourceDirectory(File root, String name) throws IOException {
        File directory = child(root, validateName(name));
        if (!directory.isDirectory()) throw new IOException("资源目录不存在：" + name);
        return directory;
    }

    private static void checkInterrupted() throws IOException {
        if (Thread.currentThread().isInterrupted()) throw new IOException("操作已取消");
    }

    /** 返回相对路径到文件的索引；先收集共享文件，再收集用户目录可实现同名覆盖。 */
    public static Map<String, File> collect(File root) throws IOException {
        Map<String, File> files = new TreeMap<>();
        if (!root.isDirectory()) return files;
        scan(root.getCanonicalFile(), "", files, 0);
        return files;
    }

    private static void scan(File directory, String prefix, Map<String, File> files, int depth)
            throws IOException {
        checkInterrupted();
        if (depth >= MAX_DEPTH) throw new IOException("资源目录嵌套过深");
        File[] children = directory.listFiles();
        if (children == null) throw new IOException("无法读取目录：" + directory.getName());
        for (File file : children) {
            checkInterrupted();
            if (excluded(file.getName())) continue;
            String path = prefix + file.getName();
            validatePath(path);
            if (!file.getCanonicalFile().equals(file.getAbsoluteFile())) {
                throw new IOException("不支持符号链接：" + path);
            }
            if (file.isDirectory()) {
                scan(file, path + "/", files, depth + 1);
            } else if (file.isFile()) {
                files.put(path, file);
                if (files.size() > MAX_ENTRIES - 1) throw new IOException("资源文件数量过多");
            }
        }
    }

    /** 检查大小及大小写冲突，防止不同平台解压时发生覆盖。 */
    private static void validateIndex(Map<String, File> files) throws IOException {
        if (files.size() > MAX_ENTRIES - 1) throw new IOException("资源文件数量过多");
        Map<String, String> paths = new HashMap<>();
        long size = 0;
        for (Map.Entry<String, File> entry : files.entrySet()) {
            checkInterrupted();
            String path = validatePath(entry.getKey());
            for (String part : path.split("/")) {
                if (excluded(part)) throw new IOException("不能打包运行时或备份文件：" + path);
            }
            recordPath(paths, path);
            for (int slash = path.indexOf('/'); slash >= 0; slash = path.indexOf('/', slash + 1)) {
                if (files.containsKey(path.substring(0, slash))) throw new IOException("文件与目录冲突：" + path);
            }
            File source = entry.getValue();
            if (!source.isFile()) throw new IOException("文件不存在：" + path);
            long length = source.length();
            if (length > MAX_FILE_BYTES || (size += length) > MAX_TOTAL_BYTES) {
                throw new IOException("资源体积超过限制");
            }
        }
    }

    private static void recordPath(Map<String, String> paths, String path) throws IOException {
        // 同时登记父目录，A/x 与 a/y 在大小写不敏感的文件系统上也可能发生冲突。
        for (String current = path; !current.isEmpty();) {
            String key = current.toLowerCase(Locale.ROOT);
            String previous = paths.put(key, current);
            if (previous != null && !previous.equals(current)) {
                throw new IOException("路径大小写冲突：" + current);
            }
            int slash = current.lastIndexOf('/');
            current = slash < 0 ? "" : current.substring(0, slash);
        }
    }

    private static List<String> schemaIds(Set<String> paths) {
        List<String> ids = new ArrayList<>();
        for (String path : paths) {
            if (path.indexOf('/') < 0 && path.endsWith(SCHEMA_SUFFIX)) {
                ids.add(path.substring(0, path.length() - SCHEMA_SUFFIX.length()));
            }
        }
        Collections.sort(ids);
        return ids;
    }

    public static List<String> schemaIds(Map<String, File> files) {
        return schemaIds(files.keySet());
    }

    // 兼容普通字段及 Rime 补丁中的 "translator/dictionary" 等路径键。
    private static final Pattern SIMPLE_REFERENCE = Pattern.compile(
            "^\\s*['\"]?(?:[^\\s:'\"/]+/)*(dictionary|prism|user_dict|import_preset|__include|__patch|language|opencc_config|dependencies|import_tables)['\"]?\\s*:\\s*(.*?)\\s*$");
    private static final Pattern LIST_REFERENCE = Pattern.compile("^\\s*-\\s*(.*?)\\s*$");
    private static final String REFERENCE_SEGMENT = "[\\p{L}\\p{N}_.-]+(?: [\\p{L}\\p{N}_.-]+)*";
    private static final Pattern SIMPLE_NAME = Pattern.compile(REFERENCE_SEGMENT + "(?:/" + REFERENCE_SEGMENT + ")*");

    private static boolean validReferenceName(String name) {
        if (!SIMPLE_NAME.matcher(name).matches()) return false;
        try { validatePath(name); return true; }
        catch (IOException ignored) { return false; }
    }

    /**
     * 仅预选能够静态识别的常见依赖。动态 Lua、复杂 YAML 和外部路径
     * 无法完整推断，仍由用户在导出界面补选，不修改原方案。
     */
    public static Set<String> suggestedSchemaFiles(Map<String, File> files, String schemaId)
            throws IOException {
        return suggestedSchemaFiles(files, schemaId, false);
    }

    // 删除预检还需要分析方案组的全局定制配置，但不改变默认导出的行为。
    static Set<String> suggestedSchemaFiles(Map<String, File> files, String schemaId,
                                            boolean includeGlobalPatch) throws IOException {
        Set<String> selected = new HashSet<>();
        Set<String> visited = new HashSet<>();
        Deque<String> references = new ArrayDeque<>();
        references.add(schemaId);
        int scanned = 0;
        while (!references.isEmpty() && visited.size() < 128) {
            checkInterrupted();
            String name = references.removeFirst();
            if (!visited.add(name) || !validReferenceName(name)) continue;
            for (Map.Entry<String, File> entry : files.entrySet()) {
                String path = entry.getKey();
                if (!path.equals(name) && !path.startsWith(name + ".") && !path.startsWith(name + "/")) continue;
                // 全局启用方案列表属于方案组，单个方案默认不带入。
                if (path.equals("default.custom.yaml") && !includeGlobalPatch) continue;
                if (!selected.add(path) || !path.endsWith(".yaml") || scanned++ >= 64) continue;
                scanReferences(entry.getValue(), references, selected, files);
            }
        }
        selected.add(schemaId + SCHEMA_SUFFIX);
        selected.retainAll(files.keySet());
        return selected;
    }

    private static void scanReferences(File source, Deque<String> references,
                                       Set<String> selected, Map<String, File> files) throws IOException {
        // 词典正文可能很大，只检查 YAML 头部和有限字符，避免读入大码表。
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                new LimitedInputStream(new FileInputStream(source), 256 * 1024), StandardCharsets.UTF_8))) {
            String line;
            boolean list = false;
            int listIndent = -1;
            while ((line = reader.readLine()) != null) {
                checkInterrupted();
                String trimmed = line.trim();
                if (trimmed.equals("...")) break;
                if (trimmed.isEmpty() || trimmed.startsWith("#")) continue;
                int indent = line.length() - line.replaceFirst("^\\s+", "").length();
                if (list) {
                    Matcher item = LIST_REFERENCE.matcher(line);
                    if (item.matches() && indent >= listIndent) {
                        addReference(item.group(1), references);
                        continue;
                    }
                    if (indent <= listIndent) list = false;
                }
                Matcher matcher = SIMPLE_REFERENCE.matcher(line);
                if (matcher.matches()) {
                    String field = matcher.group(1);
                    String value = matcher.group(2).split("\\s+#", 2)[0].trim();
                    if (field.equals("opencc_config")) {
                        for (String path : files.keySet()) if (path.startsWith("opencc/")) selected.add(path);
                    } else if (field.equals("dependencies") || field.equals("import_tables") || field.equals("__patch")) {
                        if (value.isEmpty() || value.startsWith("#")) {
                            list = true;
                            listIndent = indent;
                        } else if (value.startsWith("[") && value.endsWith("]")) {
                            // 常见行内列表；复杂 YAML 引用仍属于静态分析的局限。
                            for (String part : value.substring(1, value.length() - 1).split(",")) {
                                addReference(part, references);
                            }
                        } else addReference(value, references);
                    } else addReference(value, references);
                }
                if (trimmed.matches("-\\s*lua_(?:processor|translator|filter|segmentor)(?:@.*)?")) {
                    for (String path : files.keySet()) {
                        if (path.equals("rime.lua") || path.startsWith("lua/")) selected.add(path);
                    }
                }
            }
        }
    }

    private static void addReference(String value, Deque<String> references) {
        String name = value.split("\\s+#", 2)[0].trim();
        if (name.length() >= 2 && ((name.startsWith("\"") && name.endsWith("\""))
                || (name.startsWith("'") && name.endsWith("'")))) name = name.substring(1, name.length() - 1);
        int colon = name.indexOf(':');
        if (colon >= 0) name = name.substring(0, colon);
        if (name.endsWith(".schema")) name = name.substring(0, name.length() - 7);
        if (name.endsWith(".custom")) name = name.substring(0, name.length() - 7);
        if (name.endsWith("?")) name = name.substring(0, name.length() - 1);
        if (validReferenceName(name) && references.size() < 256) references.add(name);
    }

    /** 限制扫描字典头部的实际字节数，不依赖文件长度或换行位置。 */
    private static final class LimitedInputStream extends InputStream {
        private final InputStream input;
        private int remaining;
        LimitedInputStream(InputStream input, int remaining) { this.input = input; this.remaining = remaining; }
        @Override public int read() throws IOException {
            if (remaining == 0) return -1;
            int value = input.read();
            if (value >= 0) remaining--;
            return value;
        }
        @Override public int read(byte[] buffer, int offset, int length) throws IOException {
            if (length == 0) return 0;
            if (remaining == 0) return -1;
            int count = input.read(buffer, offset, Math.min(length, remaining));
            if (count > 0) remaining -= count;
            return count;
        }
        @Override public void close() throws IOException { input.close(); }
    }

    private static void validateType(Type type, String name, Map<String, File> files)
            throws IOException {
        validateName(name);
        if (files.isEmpty()) throw new IOException("资源包没有可用文件");
        switch (type) {
            case STYLE:
                throw new IOException("配色样式随所属主题导入导出");
            case THEME:
            case TOOL:
            case LUA_RESOURCE:
                if (!files.containsKey("main.lua")) throw new IOException("缺少 main.lua");
                break;
            case SCHEMA:
                if (!files.containsKey(name + SCHEMA_SUFFIX)) throw new IOException("缺少主方案文件：" + name + SCHEMA_SUFFIX);
                break;
            case GROUP:
                if (schemaIds(files).isEmpty() && !files.containsKey("default.yaml")
                        && !files.containsKey("default.custom.yaml")) {
                    throw new IOException("未找到方案组配置或方案文件");
                }
                break;
        }
    }

    /** 写入固定的类型标记与资源正文。重复导出不会修改原文件。 */
    public static void writeZip(Type type, String name, Map<String, File> files, File output)
            throws IOException {
        if (type == Type.LUA_RESOURCE) throw new IOException("请选择明确的资源类型");
        validateType(type, name, files);
        validateIndex(files);
        Properties metadata = new Properties();
        metadata.setProperty("format", FORMAT);
        metadata.setProperty("version", VERSION);
        metadata.setProperty("type", type.name().toLowerCase(Locale.ROOT));
        metadata.setProperty("name", name);
        if (!output.createNewFile()) throw new IOException("导出文件已存在");
        boolean success = false;
        try {
            try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(output)))) {
                zip.putNextEntry(new ZipEntry(MANIFEST));
                StringWriter writer = new StringWriter();
                metadata.store(writer, "Chinese Rabbit Input Method resource package");
                zip.write(writer.toString().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
                long total = 0;
                for (Map.Entry<String, File> entry : files.entrySet()) {
                    checkInterrupted();
                    File source = entry.getValue();
                    if (!source.getCanonicalFile().equals(source.getAbsoluteFile())) {
                        throw new IOException("源文件位置已变化：" + entry.getKey());
                    }
                    long length = source.length(), modified = source.lastModified();
                    zip.putNextEntry(new ZipEntry(PAYLOAD + "/" + entry.getKey()));
                    try (InputStream input = new BufferedInputStream(new FileInputStream(source))) {
                        long size = copy(input, zip, Math.min(MAX_FILE_BYTES, MAX_TOTAL_BYTES - total), null);
                        if (size != length || source.length() != length || source.lastModified() != modified) {
                            throw new IOException("打包期间源文件发生变化，请重试：" + entry.getKey());
                        }
                        total += size;
                    }
                    zip.closeEntry();
                }
            }
            if (output.length() > MAX_ARCHIVE_BYTES) throw new IOException("生成的 ZIP 超过大小限制");
            success = true;
        } finally {
            if (!success) output.delete();
        }
    }

    /** 对实际读取字节数限流，不能信任 ZIP 声明的解压大小。 */
    static long copy(InputStream input, OutputStream output, long limit, CRC32 checksum)
            throws IOException {
        byte[] buffer = new byte[BUFFER_SIZE];
        long total = 0;
        int count;
        while ((count = input.read(buffer)) != -1) {
            checkInterrupted();
            if (count == 0) continue;
            if ((total += count) > limit) throw new IOException("文件超过大小限制");
            output.write(buffer, 0, count);
            if (checksum != null) checksum.update(buffer, 0, count);
        }
        return total;
    }

    static File temporaryDirectory(File parent, String prefix) throws IOException {
        if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("无法创建临时目录");
        File file = File.createTempFile(prefix, ".tmp", parent);
        if (!file.delete() || !file.mkdir()) throw new IOException("无法创建临时目录");
        return file.getCanonicalFile();
    }

    /** 先在应用私有缓存完整解压、校验和识别，再由界面确认是否安装。 */
    public static PackageData inspect(File archive, File cache, String suggestedName) throws IOException {
        if (!archive.isFile() || archive.length() > MAX_ARCHIVE_BYTES) throw new IOException("ZIP 文件无效或过大");
        File stage = temporaryDirectory(cache, "import-");
        boolean success = false;
        try {
            extract(archive, stage);
            PackageData result = identify(stage, suggestedName);
            success = true;
            return result;
        } finally {
            if (!success) deleteTree(stage);
        }
    }

    private static void extract(File archive, File stage) throws IOException {
        Map<String, String> paths = new HashMap<>();
        Set<String> seen = new HashSet<>();
        long total = 0;
        int count = 0;
        // ZipFile 会读取中央目录，避免把被截断的 ZIP 当成完整资源包。
        try (ZipFile zip = new ZipFile(archive)) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                checkInterrupted();
                ZipEntry entry = entries.nextElement();
                if (++count > MAX_ENTRIES) throw new IOException("ZIP 条目过多");
                String path = entry.getName();
                if (entry.isDirectory()) path = path.substring(0, path.length() - 1);
                validatePath(path);
                recordPath(paths, path);
                if (!seen.add(path)) throw new IOException("ZIP 存在重复条目：" + path);
                File target = child(stage, path);
                if (entry.isDirectory()) {
                    if (!target.isDirectory() && !target.mkdirs()) throw new IOException("ZIP 目录冲突：" + path);
                    if (entry.getSize() != 0) throw new IOException("异常的目录条目：" + path);
                    continue;
                }
                long limit = Math.min(MAX_FILE_BYTES, MAX_TOTAL_BYTES - total);
                if (MANIFEST.equals(path)) limit = Math.min(limit, MAX_MANIFEST_BYTES);
                if (entry.getSize() < 0 || entry.getSize() > limit) throw new IOException("ZIP 解压大小超过限制");
                File parent = target.getParentFile();
                if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("ZIP 路径冲突：" + path);
                if (!target.createNewFile()) throw new IOException("ZIP 文件冲突：" + path);
                CRC32 checksum = new CRC32();
                long size;
                try (InputStream input = new BufferedInputStream(zip.getInputStream(entry));
                     OutputStream output = new BufferedOutputStream(new FileOutputStream(target))) {
                    size = copy(input, output, limit, checksum);
                }
                if (size != entry.getSize() || checksum.getValue() != entry.getCrc()) {
                    throw new IOException("ZIP 文件校验失败：" + path);
                }
                total += size;
            }
        }
        if (count == 0) throw new IOException("ZIP 文件为空");
    }

    private static PackageData identify(File stage, String suggestedName) throws IOException {
        File manifest = new File(stage, MANIFEST);
        if (manifest.exists()) {
            if (!manifest.isFile()) throw new IOException("资源清单无效");
            Properties properties = new Properties();
            try (InputStreamReader reader = new InputStreamReader(new FileInputStream(manifest), StandardCharsets.UTF_8)) {
                properties.load(reader);
            } catch (IllegalArgumentException e) {
                throw new IOException("资源清单格式错误", e);
            }
            if (!FORMAT.equals(properties.getProperty("format")) || !VERSION.equals(properties.getProperty("version"))) {
                throw new IOException("不支持的资源包格式或版本");
            }
            Type type;
            try {
                type = Type.valueOf(properties.getProperty("type", "").toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new IOException("未知资源类型", e);
            }
            if (type == Type.LUA_RESOURCE) throw new IOException("资源包类型不明确");
            String name = properties.getProperty("name");
            File payload = new File(stage, PAYLOAD);
            Map<String, File> files = collect(payload);
            validateType(type, name, files);
            validateIndex(files);
            return new PackageData(type, name, stage, payload, false, files);
        }

        // 兼容常见旧 ZIP：可有一层资源名目录或 themes/tools/schemas 包装目录。
        File root = stage;
        Type hint = null;
        String name = suggestedName;
        for (int depth = 0; depth < 5; depth++) {
            Map<String, File> files = collect(root);
            List<String> ids = schemaIds(files);
            boolean lua = files.containsKey("main.lua");
            boolean schemaGroup = !ids.isEmpty() || files.containsKey("default.yaml") || files.containsKey("default.custom.yaml");
            if (lua && schemaGroup) throw new IOException("ZIP 同时包含 Lua 入口和方案，资源类型不明确");
            if (lua || schemaGroup) {
                Type type;
                if (lua) {
                    if (hint == Type.THEME || hint == Type.TOOL) type = hint;
                    else if (new File(root, "styles").isDirectory() || new File(root, "keyboards").isDirectory()) type = Type.THEME;
                    else type = Type.LUA_RESOURCE;
                    if (hint == Type.GROUP) throw new IOException("方案组目录内包含 Lua 资源入口");
                } else {
                    if (hint == Type.THEME || hint == Type.TOOL) throw new IOException("资源目录类型与内容不匹配");
                    boolean group = hint == Type.GROUP || ids.size() != 1
                            || files.containsKey("default.yaml") || files.containsKey("default.custom.yaml");
                    type = group ? Type.GROUP : Type.SCHEMA;
                    if (!group) name = ids.get(0);
                }
                validateType(type, name, files);
                validateIndex(files);
                return new PackageData(type, name, stage, root, true, files);
            }
            File[] children = root.listFiles(file -> !excluded(file.getName()));
            if (children == null || children.length != 1 || !children[0].isDirectory()) break;
            root = children[0];
            String directory = root.getName();
            if (directory.equals("themes")) hint = Type.THEME;
            else if (directory.equals("tools")) hint = Type.TOOL;
            else if (directory.equals("schemas")) hint = Type.GROUP;
            else name = directory;
        }
        throw new IOException("无法识别资源类型：需要 main.lua 或 Rime 方案配置；一次仅导入一个资源包");
    }

    private static void checkImportType(PackageData data, Type type) throws IOException {
        if (data.type != type && !(data.type == Type.LUA_RESOURCE && (type == Type.THEME || type == Type.TOOL))) {
            throw new IOException("资源类型不匹配");
        }
    }

    private static File importDestination(File parent, String name) throws IOException {
        File destination = child(parent, validateName(name));
        if (parent.exists() && !parent.isDirectory()) throw new IOException("资源根路径不是目录");
        // 目录名的大小写冲突也不能绕过文件预检。
        if (parent.isDirectory()) {
            String[] names = parent.list();
            if (names == null) throw new IOException("无法读取资源目录");
            for (String existing : names) {
                checkInterrupted();
                if (existing.equalsIgnoreCase(name) && !existing.equals(name)) {
                    throw new IOException("目标目录名称大小写冲突：" + existing);
                }
                if (existing.equals(name) && !destination.isDirectory()) {
                    throw new IOException("目标名称已被文件或无效路径占用：" + name);
                }
            }
        }
        if (destination.exists() && !destination.isDirectory()) throw new IOException("目标不是目录：" + name);
        return destination;
    }

    /** 只读预检：列出全部文件的状态，不创建目标目录，不写入任何资源。 */
    public static ImportPlan inspectImport(PackageData data, Type type, File parent, String name,
                                           File sharedDirectory) throws IOException {
        checkImportType(data, type);
        Map<String, File> sources = collect(data.payload);
        validateType(type, data.name, sources);
        validateIndex(sources);
        File destination = importDestination(parent, name);
        File shared = sharedDirectory == null ? null : sharedDirectory.getCanonicalFile();
        DestinationIndex targetIndex = new DestinationIndex();
        DestinationIndex sharedIndex = new DestinationIndex();
        List<ImportFile> files = new ArrayList<>(sources.size());
        for (Map.Entry<String, File> entry : sources.entrySet()) {
            checkInterrupted();
            files.add(inspectFile(destination, shared, entry, targetIndex, sharedIndex));
        }
        // 冲突项排在最前面，便于用户查看；同类文件仍保持路径顺序。
        Collections.sort(files, (a, b) -> Integer.compare(reviewOrder(a.status), reviewOrder(b.status)));
        return new ImportPlan(data, type, parent.getCanonicalFile(), name, destination, shared, sources, files);
    }

    private static int reviewOrder(ImportStatus status) {
        switch (status) {
            case BLOCKED: return 0;
            case CONFLICT: return 1;
            case SHARED_CONFLICT: return 2;
            case NEW: return 3;
            case SHARED_IDENTICAL: return 4;
            default: return 5;
        }
    }

    private static ImportFile inspectFile(File destination, File shared, Map.Entry<String, File> entry,
                                          DestinationIndex targetIndex, DestinationIndex sharedIndex) throws IOException {
        String path = entry.getKey();
        File source = entry.getValue();
        long size = source.length();
        String problem = targetIndex.pathProblem(destination, path);
        if (problem != null) return new ImportFile(path, size, ImportStatus.BLOCKED, problem);
        File target = child(destination, path);
        if (target.exists()) {
            boolean same = sameContent(source, target);
            return new ImportFile(path, size, same ? ImportStatus.IDENTICAL : ImportStatus.CONFLICT,
                    same ? "已有相同内容，无需重复导入" : "已有不同内容，保留原文件");
        }
        // 方案组优先读取本组文件；提示即将遮盖的共享资源，但不修改共享目录。
        if (shared != null && !shared.equals(destination) && shared.isDirectory()) {
            String sharedProblem = sharedIndex.pathProblem(shared, path);
            if (sharedProblem == null) {
                File fallback = child(shared, path);
                if (fallback.isFile()) {
                    boolean same = sameContent(source, fallback);
                    return new ImportFile(path, size,
                            same ? ImportStatus.SHARED_IDENTICAL : ImportStatus.SHARED_CONFLICT,
                            same ? "共享目录已有相同文件，可按需复制到本组"
                                    : "导入后本组优先使用新文件，共享文件本身不变");
                }
            }
        }
        return new ImportFile(path, size, ImportStatus.NEW, "目标目录中不存在");
    }

    /** 选择性安装：只写用户勾选的新文件；预检之后发生冲突则要求重新检查。 */
    public static InstallResult installSelected(ImportPlan plan, Set<String> selected) throws IOException {
        return installSelected(plan, selected, null);
    }

    public static synchronized InstallResult installSelected(ImportPlan plan, Set<String> selected,
                                                               ImportHistory history) throws IOException {
        if (selected.isEmpty()) throw new IOException("请至少选择一个可导入的文件");
        checkImportType(plan.data, plan.type);
        File destination = importDestination(plan.parent, plan.name);
        boolean existing = destination.isDirectory();
        if (existing != plan.existing) throw new IOException("目标目录已变化，请重新检查文件冲突");
        Map<String, File> chosen = new TreeMap<>();
        Map<String, File> effective = new TreeMap<>();
        DestinationIndex targetIndex = new DestinationIndex();
        DestinationIndex sharedIndex = new DestinationIndex();
        int unchanged = 0;
        for (ImportFile file : plan.files) {
            checkInterrupted();
            if (selected.contains(file.path)) {
                if (!file.status.selectable()) throw new IOException("不能覆盖或写入冲突文件：" + file.path);
                File source = plan.sources.get(file.path);
                Map.Entry<String, File> entry = new AbstractMap.SimpleImmutableEntry<>(file.path, source);
                ImportFile fresh = inspectFile(destination, plan.shared, entry, targetIndex, sharedIndex);
                if (fresh.status != file.status || !fresh.status.selectable()) {
                    throw new IOException("文件状态已变化，请重新检查：" + file.path);
                }
                chosen.put(file.path, source);
                effective.put(file.path, source);
            } else {
                if (file.status == ImportStatus.IDENTICAL) unchanged++;
                // 未勾选的入口可以沿用目标目录里已有的普通文件，不能用缺失的入口创建空资源。
                if (installOrder(file.path) > 0 && file.path.indexOf('/') < 0
                        && targetIndex.pathProblem(destination, file.path) == null) {
                    File target = child(destination, file.path);
                    if (target.isFile()) effective.put(file.path, target);
                }
            }
        }
        if (chosen.size() != selected.size()) throw new IOException("选择包含未知文件，请重新检查");
        // 已有的有效方案组允许仅补充词典、语法模型等依赖，不强制安装包内的主方案。
        boolean existingGroup = existing && (plan.type == Type.SCHEMA || plan.type == Type.GROUP)
                && hasGroupEntry(destination, targetIndex);
        if (!existingGroup) validateType(plan.type, plan.data.name, effective);
        validateIndex(chosen);
        return writeNewFiles(plan.parent, destination, existing, new ArrayList<>(chosen.entrySet()), unchanged, plan.type, history,
                plan.data.name, plan.files.size() - chosen.size());
    }

    private static boolean isGroupEntry(String path) {
        return path.indexOf('/') < 0 && (path.endsWith(SCHEMA_SUFFIX)
                || path.equals("default.yaml") || path.equals("default.custom.yaml"));
    }

    private static boolean hasGroupEntry(File destination, DestinationIndex index) throws IOException {
        String[] names = destination.list();
        if (names == null) throw new IOException("无法读取目标方案组");
        for (String name : names) {
            checkInterrupted();
            if (!isGroupEntry(name) || excluded(name)) continue;
            try { validatePath(name); }
            catch (IOException invalidName) { continue; }
            if (index.pathProblem(destination, name) == null && child(destination, name).isFile()) return true;
        }
        return false;
    }

    /** 保留原全量安装接口：方案可合并到已有组，其他资源新建目录。 */
    public static synchronized InstallResult install(PackageData data, Type type, File parent, String destinationName)
            throws IOException {
        checkImportType(data, type);
        validateName(destinationName);
        Map<String, File> files = collect(data.payload);
        validateType(type, data.name, files);
        validateIndex(files);
        File destination = child(parent, destinationName);
        boolean existing = destination.exists();
        if (existing && (type != Type.SCHEMA || !destination.isDirectory())) {
            throw new IOException("同名资源已存在，请更换名称：" + destinationName);
        }
        List<Map.Entry<String, File>> pending = new ArrayList<>();
        int unchanged = 0;
        // 全部冲突检查通过之后才写入，避免只安装了一部分便发现同名文件。
        for (Map.Entry<String, File> entry : files.entrySet()) {
            checkInterrupted();
            File target = child(destination, entry.getKey());
            ensureDirectoryParents(destination, target.getParentFile());
            if (target.exists()) {
                if (!target.isFile() || !sameContent(entry.getValue(), target)) {
                    throw new IOException("存在不同内容的同名文件：" + entry.getKey() + "。请选择新方案组或更换名称。");
                }
                unchanged++;
            } else pending.add(entry);
        }
        return writeNewFiles(parent, destination, existing, pending, unchanged, type, null, data.name, unchanged);
    }

    /** 只创建新文件，保留原安装顺序和异常回滚机制。 */
    private static InstallResult writeNewFiles(File parent, File destination, boolean existing,
            List<Map.Entry<String, File>> pending, int unchanged, Type type, ImportHistory history,
            String sourceName, int skipped) throws IOException {
        // 入口文件最后写入，避免尚未安装齐全的主题或方案提前出现在选择列表。
        Collections.sort(pending, (a, b) -> Integer.compare(installOrder(a.getKey()), installOrder(b.getKey())));
        List<File> createdFiles = new ArrayList<>();
        List<File> createdDirectories = new ArrayList<>();
        List<ImportHistory.CreatedFile> importedFiles = new ArrayList<>();
        try {
            if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("无法创建资源目录");
            if (!existing) {
                if (!destination.mkdir()) throw new IOException("资源目录已存在或无法创建");
                createdDirectories.add(destination);
            }
            for (Map.Entry<String, File> entry : pending) {
                checkInterrupted();
                if (!destination.isDirectory() || !destination.getCanonicalFile().equals(destination.getAbsoluteFile())) {
                    throw new IOException("目标目录已变化，请重新检查");
                }
                File target = child(destination, entry.getKey());
                createDirectories(destination, target.getParentFile(), createdDirectories);
                // createNewFile 原子地检查同名文件，避免覆盖导入期间刚出现的文件。
                if (!target.createNewFile()) throw new IOException("目标文件已存在：" + entry.getKey());
                createdFiles.add(target);
                // 历史记录的摘要在复制时计算，避免导入后再读取一遍大词典或语法模型。
                MessageDigest digest = history == null ? null : ImportHistory.newDigest();
                try (InputStream input = new BufferedInputStream(new FileInputStream(entry.getValue()));
                     OutputStream output = new BufferedOutputStream(new FileOutputStream(target))) {
                    copy(input, digest == null ? output : new DigestOutputStream(output, digest),
                            MAX_FILE_BYTES, null);
                }
                if (digest != null) {
                    importedFiles.add(new ImportHistory.CreatedFile(target, ImportHistory.hex(digest.digest())));
                }
            }
            String historyId = history == null ? null
                    : history.record(type, sourceName, destination, importedFiles, createdDirectories, skipped);
            return new InstallResult(destination, createdFiles.size(), unchanged, historyId);
        } catch (IOException | RuntimeException e) {
            // 仅删除本次创建的文件及空目录，绝不删除用户原有配置。
            boolean rollback = true;
            for (File file : createdFiles) if (!deleteCreatedPath(file)) rollback = false;
            for (int i = createdDirectories.size() - 1; i >= 0; i--) {
                if (!deleteCreatedPath(createdDirectories.get(i))) rollback = false;
            }
            if (!rollback) throw new IOException("导入失败，部分新文件未能清理，请检查：" + destination, e);
            throw e;
        }
    }

    private static boolean deleteCreatedPath(File file) {
        try {
            // 回滚时也不跟随后来被替换的符号链接路径。
            return file.getCanonicalFile().equals(file.getAbsoluteFile())
                    && (!file.exists() || file.delete());
        } catch (IOException | SecurityException error) {
            return false;
        }
    }

    private static int installOrder(String path) {
        if (path.equals("main.lua") || path.endsWith(SCHEMA_SUFFIX)) return 1;
        if (path.equals("default.yaml") || path.equals("default.custom.yaml")) return 2;
        return 0;
    }

    private static void ensureDirectoryParents(File root, File directory) throws IOException {
        for (File current = directory; current != null && !current.equals(root); current = current.getParentFile()) {
            if (current.exists() && !current.isDirectory()) throw new IOException("目录与现有文件冲突：" + current.getName());
        }
    }

    private static void createDirectories(File root, File directory, List<File> created) throws IOException {
        if (directory.equals(root)) return;
        createDirectories(root, directory.getParentFile(), created);
        if (!directory.isDirectory()) {
            if (!directory.mkdir()) throw new IOException("无法创建目录：" + directory.getName());
            created.add(directory);
        }
    }

    private static boolean sameContent(File a, File b) throws IOException {
        if (a.length() != b.length()) return false;
        try (InputStream first = new BufferedInputStream(new FileInputStream(a));
             InputStream second = new BufferedInputStream(new FileInputStream(b))) {
            byte[] x = new byte[BUFFER_SIZE], y = new byte[BUFFER_SIZE];
            int count;
            while ((count = first.read(x)) != -1) {
                checkInterrupted();
                int offset = 0;
                while (offset < count) {
                    int n = second.read(y, offset, count - offset);
                    if (n < 0) return false;
                    offset += n;
                }
                for (int i = 0; i < count; i++) if (x[i] != y[i]) return false;
            }
            return second.read() == -1;
        }
    }

    static void deleteTree(File file) {
        if (file == null) return;
        // 只用于由本模块创建的私有缓存目录，防止清理操作跟随外部符号链接。
        try {
            if (file.isDirectory() && file.getCanonicalFile().equals(file.getAbsoluteFile())) {
                File[] children = file.listFiles();
                if (children != null) for (File child : children) deleteTree(child);
            }
        } catch (IOException ignored) { }
        file.delete();
    }
}
