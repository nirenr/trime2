package com.osfans.trime.theme;

import com.osfans.trime.editor.LuaPatchManager;
import java.io.*;
import java.text.Collator;
import java.util.*;
import org.luaj.Globals;
import org.luaj.LuaValue;
import org.luaj.lib.ResourceFinder;
import org.luaj.lib.jse.JsePlatform;

/** Theme keyboards that explicitly allow becoming a locked/default keyboard. */
public final class KeyboardCatalog {
    public static final class Item {
        public final String id, name;
        Item(String id, String name) { this.id = id; this.name = name; }
        public String title() { return name.equals(id) ? id : name + " (" + id + ")"; }
    }
    private static final class Cached {
        final String version; final Item item;
        Cached(String version, Item item) { this.version = version; this.item = item; }
    }
    private static final Map<String, Cached> CACHE = new LinkedHashMap<String, Cached>(32, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Cached> entry) { return size() > 128; }
    };
    private KeyboardCatalog() {}
    private static synchronized Item read(File theme, String id) {
        if (!SchemaKeyboardConfig.validId(id)) return null;
        File file = new File(theme, "keyboards/" + id + ".lua"), patch = LuaPatchManager.file(file);
        if (!file.isFile()) return null;
        String key = file.getAbsolutePath(), version = file.lastModified() + ":" + file.length() + ":" + patch.lastModified() + ":" + patch.length();
        Cached cached = CACHE.get(key);
        if (cached != null && cached.version.equals(version)) return cached.item;
        Item item = null;
        try {
            if (!new File(theme.getCanonicalFile(), "keyboards/" + id + ".lua").equals(file.getCanonicalFile())) return null;
            Globals globals = JsePlatform.standardGlobals();
            globals.finder = new ResourceFinder() {
                @Override public InputStream findResource(String name) {
                    try { File resource = new File(name); if (!resource.isAbsolute()) resource = new File(theme, "keyboards/" + name); return new FileInputStream(resource); }
                    catch (IOException e) { return null; }
                }
                @Override public String findFile(String name) { File resource = new File(name); return resource.isAbsolute() ? name : new File(theme, "keyboards/" + name).getAbsolutePath(); }
            };
            try (InputStream in = new FileInputStream(file)) { globals.load(in, "@" + file.getAbsolutePath(), "bt", globals).call(); }
            LuaPatchManager.applyFile(globals, globals, file);
            if (globals.get("lock").toboolean()) {
                String name = globals.get("name").optjstring(id);
                item = new Item(id, name.trim().isEmpty() ? id : name);
            }
        } catch (Exception ignored) { /* Invalid keyboards are not selectable. */ }
        CACHE.put(key, new Cached(version, item));
        return item;
    }
    public static boolean isLockable(File theme, String id) { return read(theme, id) != null; }
    public static List<Item> read(File theme) {
        List<Item> result = new ArrayList<>();
        File[] files = new File(theme, "keyboards").listFiles((dir, name) -> name.endsWith(".lua") && !LuaPatchManager.isPatch(name));
        if (files != null) for (File file : files) {
            Item item = read(theme, file.getName().substring(0, file.getName().length() - 4));
            if (item != null) result.add(item);
        }
        Collator order = Collator.getInstance();
        result.sort((a, b) -> { int c = order.compare(a.name, b.name); return c == 0 ? a.id.compareTo(b.id) : c; });
        return Collections.unmodifiableList(result);
    }
}
