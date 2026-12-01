package com.osfans.trime.theme;

import java.io.File;

/** 运行时与编辑器共用的媒体查找顺序，不改变旧版相对路径的优先级。 */
public final class MediaResourcePaths {
    private MediaResourcePaths() { }

    public static String[] styleReferences(String folder, String name) {
        return new String[]{name, folder + "/" + name};
    }

    public static File find(File style, File themeMedia, String folder, String name) {
        if (name == null || name.isEmpty()) return null;
        if (style != null) {
            for (String reference : styleReferences(folder, name)) {
                File file = new File(style, reference);
                if (file.isFile()) return file;
            }
        }
        File file = new File(themeMedia, name);
        return file.isFile() ? file : null;
    }
}
