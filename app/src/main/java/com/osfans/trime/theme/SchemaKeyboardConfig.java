package com.osfans.trime.theme;

import android.text.TextUtils;
import com.androlua.LuaApplication;
import com.osfans.trime.KeyboardState;
import com.osfans.trime.editor.LuaPatchManager;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.luaj.Globals;
import org.luaj.LuaTable;
import org.luaj.LuaValue;
import org.luaj.lib.ResourceFinder;
import org.luaj.lib.jse.JsePlatform;

/** Keyboard mappings are part of the public theme table, with edits kept in main.custom.lua. */
public final class SchemaKeyboardConfig {
    public static final String FILE_NAME = "main.custom.lua";
    private static final String BASE_FILE_NAME = "main.lua";
    private static final String[] KEYS = {"default", "float", "small", "landscape", "landscape_float", "landscape_small"};
    private static final Map<String, Cached> CACHE = new LinkedHashMap<String, Cached>(8, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Cached> entry) { return size() > 16; }
    };
    private static final class Cached {
        final String version; final Document document;
        Cached(String version, Document document) { this.version = version; this.document = document; }
    }
    public static final class Document {
        public final String source;
        public final boolean customized;
        private final SortedMap<String, EnumMap<KeyboardState, String>> mappings;
        private String baseSource;
        private Document(String source, boolean customized, SortedMap<String, EnumMap<KeyboardState, String>> mappings) {
            this.source = source; this.customized = customized; this.mappings = mappings;
        }
        /** null = unspecified; empty = explicitly use the theme's automatic matching. */
        public String resolve(String schema, KeyboardState state) {
            if (!validId(schema)) return null;
            Map<KeyboardState, String> values = mappings.get(schema);
            if (values != null) for (KeyboardState candidate = state; candidate != null; candidate = candidate.fallback())
                if (values.containsKey(candidate)) return values.get(candidate);
            return null;
        }
        public boolean hasOverride(String schema, KeyboardState state) {
            if (!validId(schema)) return false;
            Map<KeyboardState, String> values = mappings.get(schema);
            return values != null && values.containsKey(state);
        }
        public Set<String> schemas() { return Collections.unmodifiableSet(mappings.keySet()); }
        public Document with(String schema, KeyboardState state, String keyboard) {
            if (!validId(schema)) throw new IllegalArgumentException("无效的方案 ID");
            if (keyboard != null && !keyboard.isEmpty() && !validId(keyboard)) throw new IllegalArgumentException("无效的键盘 ID");
            SortedMap<String, EnumMap<KeyboardState, String>> copy = new TreeMap<>();
            for (Map.Entry<String, EnumMap<KeyboardState, String>> entry : mappings.entrySet()) copy.put(entry.getKey(), new EnumMap<>(entry.getValue()));
            EnumMap<KeyboardState, String> values = copy.computeIfAbsent(schema, key -> new EnumMap<>(KeyboardState.class));
            if (keyboard == null) values.remove(state); else values.put(state, keyboard);
            if (values.isEmpty()) copy.remove(schema);
            Document result = new Document(source, customized, copy); result.baseSource = baseSource; return result;
        }
        /** Readable complete table for source previews and fixtures. */
        public String serialize() { return SchemaKeyboardConfig.serialize(mappings); }
    }
    private SchemaKeyboardConfig() {}
    public static boolean validId(String value) {
        return value != null && !value.isEmpty() && value.length() <= 255 && !value.startsWith(".")
                && value.indexOf('/') < 0 && value.indexOf('\\') < 0
                && value.chars().noneMatch(c -> Character.isISOControl(c));
    }
    public static String quote(String value) {
        StringBuilder out = new StringBuilder("\"");
        for (char c : value.toCharArray()) {
            if (c == '\\' || c == '"') out.append('\\').append(c);
            else if (c == '\n') out.append("\\n"); else if (c == '\r') out.append("\\r");
            else if (c == '\t') out.append("\\t"); else out.append(c);
        }
        return out.append('"').toString();
    }
    private static String serialize(SortedMap<String, EnumMap<KeyboardState, String>> mappings) {
        StringBuilder out = new StringBuilder("-- 按方案指定的默认键盘；本主题内有效，优先于 get_keyboard。\n")
                .append("-- 默认竖屏可简写为字符串；六种模式：default / float / small / landscape / landscape_float / landscape_small。\n")
                .append("-- 空字符串表示自动匹配；未配置的方案使用主题 get_keyboard(id, alphabet)。\nreturn {\n");
        for (Map.Entry<String, EnumMap<KeyboardState, String>> entry : mappings.entrySet()) {
            Map<KeyboardState, String> values = entry.getValue();
            out.append("    [").append(quote(entry.getKey())).append("] = ");
            if (values.size() == 1 && values.containsKey(KeyboardState.PORTRAIT)) out.append(quote(values.get(KeyboardState.PORTRAIT))).append(",\n");
            else {
                out.append("{\n");
                for (KeyboardState state : KeyboardState.values()) if (values.containsKey(state))
                    out.append("        [").append(quote(KEYS[state.ordinal()])).append("] = ").append(quote(values.get(state))).append(",\n");
                out.append("    },\n");
            }
        }
        return out.append("}\n").toString();
    }
    /** Parse a standalone keyboards table. */
    public static Document parse(String source) throws IOException { return parse(source, true); }
    private static Document parse(String source, boolean customized) throws IOException {
        try {
            LuaValue result = safeGlobals().load(source, "@keyboards").call();
            if (!result.istable()) throw new IOException("须返回 keyboards Lua 表");
            return fromTable(source, customized, result);
        }
        catch (RuntimeException e) { throw new IOException("主题 keyboards 表无效：" + e.getMessage(), e); }
    }
    private static Document fromTable(String source, boolean customized, LuaValue result) throws IOException {
        if (result.isnil()) result = new LuaTable();
        if (!result.istable()) throw new IOException("keyboards 必须是 Lua 表");
        SortedMap<String, EnumMap<KeyboardState, String>> mappings = new TreeMap<>();
        for (LuaValue key : result.checktable().keys()) {
            if (key.type() != LuaValue.TSTRING || !validId(key.tojstring())) throw new IOException("无效的方案 ID：" + key);
            EnumMap<KeyboardState, String> values = new EnumMap<>(KeyboardState.class);
            LuaValue value = result.rawget(key);
            if (value.type() == LuaValue.TSTRING) values.put(KeyboardState.PORTRAIT, keyboard(value));
            else if (value.istable()) for (LuaValue mode : value.checktable().keys()) {
                KeyboardState state = null;
                for (KeyboardState candidate : KeyboardState.values())
                    if (mode.type() == LuaValue.TSTRING && KEYS[candidate.ordinal()].equals(mode.tojstring())) state = candidate;
                if (state == null) throw new IOException("方案 " + key + " 的模式无效：" + mode);
                values.put(state, keyboard(value.rawget(mode)));
            } else throw new IOException("方案 " + key + " 的值须为键盘 ID 或模式表");
            mappings.put(key.tojstring(), values);
        }
        return new Document(source, customized, mappings);
    }
    private static String keyboard(LuaValue value) throws IOException {
        if (value.type() != LuaValue.TSTRING || !value.tojstring().isEmpty() && !validId(value.tojstring()))
            throw new IOException("键盘 ID 须为字符串，不能包含目录");
        return value.tojstring();
    }
    private static Globals safeGlobals() {
        Globals globals = JsePlatform.standardGlobals();
        for (String key : new String[]{"io", "os", "luajava", "debug", "package", "require", "dofile", "loadfile", "load", "loadstring", "module"}) globals.set(key, LuaValue.NIL);
        return globals;
    }
    private static String stamp(File file) { return file.isFile() + ":" + file.lastModified() + ":" + file.length(); }
    public static String readText(File file) throws IOException {
        if (file.length() > 1024 * 1024) throw new IOException("主题文件超过 1 MB");
        try (InputStream in = new FileInputStream(file); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192]; int count;
            while ((count = in.read(buffer)) != -1) { out.write(buffer, 0, count); if (out.size() > 1024 * 1024) throw new IOException("主题文件过大"); }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }
    private static String readOptional(File file) throws IOException { return file.isFile() ? readText(file) : ""; }
    private static ResourceFinder finder(File theme) {
        return new ResourceFinder() {
            @Override public InputStream findResource(String name) {
                if (TextUtils.isEmpty(name)) return null;
                try {
                    File file = new File(name);
                    if (file.isFile()) return new FileInputStream(file);
                    file = new File(theme, name);
                    if (file.isFile()) return new FileInputStream(file);
                    if (name.startsWith("themes/default/")) return LuaApplication.getInstance().getAssets().open(name);
                } catch (Exception ignored) {}
                return null;
            }
            @Override public String findFile(String name) {
                if (TextUtils.isEmpty(name)) return null;
                File file = new File(name); return file.isAbsolute() ? name : new File(theme, name).getAbsolutePath();
            }
        };
    }
    private static Globals evaluateBase(File theme, String source) {
        Globals globals = JsePlatform.standardGlobals(); globals.finder = finder(theme);
        globals.load(source, "@" + new File(theme, BASE_FILE_NAME).getAbsolutePath()).call(); return globals;
    }
    public static synchronized Document read(File theme) throws IOException {
        File base = new File(theme, BASE_FILE_NAME), patch = LuaPatchManager.file(base);
        String version = stamp(base) + ":" + stamp(patch);
        String key = theme.getCanonicalPath(); Cached cached = CACHE.get(key);
        if (cached != null && cached.version.equals(version)) return cached.document;
        Document document = preview(theme, readText(base), readOptional(patch), patch.isFile());
        CACHE.put(key, new Cached(version, document)); return document;
    }
    public static Document preview(File theme, String base, String patch, boolean customized) throws IOException {
        try {
            Globals globals = evaluateBase(theme, base); LuaPatchManager.apply(globals, globals, patch);
            Document result = fromTable(patch, customized, globals.get("keyboards")); result.baseSource = base; return result;
        } catch (RuntimeException e) { throw new IOException("主题 keyboards 配置加载失败：" + e.getMessage(), e); }
    }
    public static Document sourceDocument(String base, String patch, boolean customized) {
        Document result = new Document(patch, customized, new TreeMap<>()); result.baseSource = base; return result;
    }
    public static synchronized void invalidate(File theme) { try { CACHE.remove(theme.getCanonicalPath()); } catch (IOException ignored) {} }
    public static String resolve(File theme, String schema, KeyboardState state) throws IOException {
        String keyboard = read(theme).resolve(schema, state);
        return keyboard == null || keyboard.isEmpty() || KeyboardCatalog.isLockable(theme, keyboard) ? keyboard : null;
    }
    public static synchronized Document writeMappings(File theme, Document expected, Document desired) throws IOException {
        return writeSource(theme, expected, editMappings(theme, expected, desired).source);
    }
    public static Document editMappings(File theme, Document expected, Document desired) throws IOException {
        String base = expected.baseSource;
        if (base == null) throw new IOException("缺少主题原始配置，请重新打开");
        Globals globals = evaluateBase(theme, base);
        LuaPatchManager.Snapshot snapshot = new LuaPatchManager.Snapshot(globals);
        LuaPatchManager.apply(globals, globals, expected.source);
        updateTable(globals, desired.mappings);
        String generated;
        try { generated = LuaPatchManager.bindToBase(base, snapshot.delta()); }
        catch (IllegalArgumentException unsupported) {
            // Hand-written patches may define functions. Preserve their source exactly,
            // appending a scalar/table delta instead of attempting to serialize functions.
            globals = evaluateBase(theme, base); LuaPatchManager.apply(globals, globals, expected.source);
            snapshot = new LuaPatchManager.Snapshot(globals); updateTable(globals, desired.mappings);
            String delta = snapshot.delta();
            generated = delta.isEmpty() ? expected.source : expected.source + "\n\n-- 方案默认键盘\n" + delta;
        }
        return preview(theme, base, generated, !generated.isEmpty());
    }
    public static synchronized Document writeSource(File theme, Document expected, String source) throws IOException {
        File base = new File(theme, BASE_FILE_NAME), target = LuaPatchManager.file(base);
        String current = readOptional(target), baseText = readText(base);
        if (expected.baseSource != null && !expected.baseSource.equals(baseText)) throw new IOException("主题原始文件已变化，请重新打开");
        if (target.isFile() != expected.customized || !current.equals(expected.source)) throw new IOException("主题补丁已被其他程序修改，请重新打开");
        preview(theme, baseText, source, !source.isEmpty()); writePatch(theme, baseText, current, source);
        invalidate(theme); return read(theme);
    }
    private static LuaTable table(SortedMap<String, EnumMap<KeyboardState, String>> mappings) {
        return safeGlobals().load(serialize(mappings), "@keyboards-table").call().checktable();
    }
    private static void updateTable(Globals globals, SortedMap<String, EnumMap<KeyboardState, String>> mappings) {
        LuaValue current = globals.get("keyboards"); LuaTable desired = table(mappings);
        if (!current.istable()) { globals.set("keyboards", desired); return; }
        updateTable(current.checktable(), desired);
    }
    private static void updateTable(LuaTable current, LuaTable desired) {
        for (LuaValue key : current.keys()) if (desired.rawget(key).isnil()) current.rawset(key, LuaValue.NIL);
        for (LuaValue key : desired.keys()) {
            LuaValue previous = current.rawget(key), next = desired.rawget(key);
            if (previous.istable() && next.istable()) updateTable(previous.checktable(), next.checktable());
            else if (previous.type() == LuaValue.TSTRING && next.istable()) {
                // Expand a compact default while preserving the inherited base value.
                LuaTable expanded = new LuaTable(); expanded.set("default", previous); current.rawset(key, expanded); updateTable(expanded, next.checktable());
            } else if (next.type() == LuaValue.TSTRING && previous.istable()) {
                LuaTable expanded = new LuaTable(); expanded.set("default", next); updateTable(previous.checktable(), expanded);
            } else current.rawset(key, next);
        }
    }
    private static void writePatch(File theme, String baseSource, String previous, String source) throws IOException {
        File base = new File(theme, BASE_FILE_NAME), target = LuaPatchManager.file(base);
        if (!readText(base).equals(baseSource) || !readOptional(target).equals(previous)) throw new IOException("主题文件已变化，请重新打开后编辑");
        File parent = theme.getCanonicalFile();
        if (!new File(parent, "main.custom.lua").equals(target.getCanonicalFile())) throw new IOException("主题补丁路径已变化");
        if (!parent.isDirectory()) throw new IOException("主题目录不存在");
        if (source.isEmpty()) { if (target.exists() && !target.delete()) throw new IOException("无法移除主题补丁"); return; }
        File temporary = File.createTempFile("main-custom-", ".tmp", parent);
        try {
            try (FileOutputStream out = new FileOutputStream(temporary)) { out.write(source.getBytes(StandardCharsets.UTF_8)); out.getFD().sync(); }
            if (target.exists()) try (FileOutputStream backup = new FileOutputStream(new File(parent, "main.custom.lua.editor.bak"))) {
                backup.write(previous.getBytes(StandardCharsets.UTF_8)); backup.getFD().sync();
            }
            if (!temporary.renameTo(target)) throw new IOException("无法保存主题补丁");
        } finally { temporary.delete(); }
    }
}
