package com.osfans.trime.editor;

import java.io.*;
import java.text.Collator;
import java.util.*;
import com.osfans.trime.theme.SchemaKeyboardConfig;

/** Scan every installed group without selecting groups or starting/redeploying Rime. */
public final class SchemaKeyboardSchemes {
    public static final class Item {
        public final String group, id, name;
        Item(String group, String id, String name) { this.group = group; this.id = id; this.name = name; }
    }
    private SchemaKeyboardSchemes() {}
    public static List<Item> scan(File groupsRoot, File shared) throws IOException {
        List<Item> result = new ArrayList<>();
        File root = groupsRoot.getCanonicalFile();
        File[] groups = root.listFiles(File::isDirectory);
        if (groups == null) return result;
        for (File group : groups) {
            if (Thread.currentThread().isInterrupted()) return Collections.emptyList();
            if (!root.equals(group.getCanonicalFile().getParentFile()) || !group.getName().equals(group.getCanonicalFile().getName())) continue;
            Map<String, File> files = new TreeMap<>();
            collect(files, shared);
            collect(files, new File(shared, "build"));
            collect(files, new File(group, "build"));
            collect(files, group);
            for (Map.Entry<String, File> entry : files.entrySet()) {
                String fileId = entry.getKey();
                Map<String, String> metadata = SchemaDocument.readMetadata(entry.getValue(), new File(group, fileId + ".custom.yaml"));
                String id = metadata.getOrDefault("schema_id", fileId);
                if (!SchemaKeyboardConfig.validId(id)) continue;
                result.add(new Item(group.getName(), id, metadata.getOrDefault("name", id)));
            }
        }
        Collator order = Collator.getInstance();
        result.sort((a, b) -> {
            int group = a.group.equals(b.group) ? 0 : a.group.equals("default") ? -1 : b.group.equals("default") ? 1 : order.compare(a.group, b.group);
            if (group != 0) return group;
            int name = order.compare(a.name, b.name); return name != 0 ? name : a.id.compareTo(b.id);
        });
        return Collections.unmodifiableList(result);
    }
    private static void collect(Map<String, File> result, File directory) {
        if (directory == null) return;
        File[] files = directory.listFiles((dir, name) -> name.endsWith(".schema.yaml"));
        if (files != null) for (File file : files) if (file.isFile()) {
            String id = file.getName().substring(0, file.getName().length() - ".schema.yaml".length());
            if (SchemaKeyboardConfig.validId(id)) result.put(id, file);
        }
    }
}
