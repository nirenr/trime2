/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.logs;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Logcat records keep their continuation lines when filtering by severity or keyword. */
public final class RuntimeLogDocument {
    public enum Level {
        ALL(0, "全部级别"), VERBOSE(2, "V · 详细及以上"), DEBUG(3, "D · 调试及以上"),
        INFO(4, "I · 信息及以上"), WARN(5, "W · 警告及以上"),
        ERROR(6, "E · 错误及以上"), FATAL(7, "F · 致命");
        final int priority;
        private final String label;
        Level(int priority, String label) { this.priority = priority; this.label = label; }
        @Override public String toString() { return label; }
        static Level of(char letter) {
            switch (letter) {
                case 'V': return VERBOSE;
                case 'D': return DEBUG;
                case 'I': return INFO;
                case 'W': return WARN;
                case 'E': return ERROR;
                case 'F': case 'A': return FATAL;
                default: return ALL;
            }
        }
    }

    public static final class Entry {
        public final Level level;
        public final String text;
        Entry(Level level, String text) { this.level = level; this.text = text; }
    }

    private static final Pattern HEADER = Pattern.compile(
            "^(?:\\d{4}-)?\\d{2}-\\d{2}\\s+\\d{2}:\\d{2}:\\d{2}(?:\\.\\d+)?\\s+\\d+\\s+\\d+\\s+([VDIWEFA])(?:\\s|$)");
    private final List<Entry> entries;
    private RuntimeLogDocument(List<Entry> entries) { this.entries = Collections.unmodifiableList(entries); }

    public static RuntimeLogDocument parse(String text) {
        List<Entry> entries = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        Level level = Level.ALL;
        for (String line : text.split("\n", -1)) {
            if (line.endsWith("\r")) line = line.substring(0, line.length() - 1);
            Matcher header = HEADER.matcher(line);
            if (header.find()) {
                append(entries, level, current);
                current.setLength(0); level = Level.of(header.group(1).charAt(0));
            }
            current.append(line).append('\n');
        }
        append(entries, level, current);
        return new RuntimeLogDocument(entries);
    }

    private static void append(List<Entry> entries, Level level, StringBuilder text) {
        int end = text.length();
        while (end > 0 && text.charAt(end - 1) == '\n') end--;
        if (end > 0) entries.add(new Entry(level, text.substring(0, end)));
    }

    public List<Entry> filter(Level minimum, String keyword) {
        String query = keyword.trim().toLowerCase(Locale.ROOT);
        List<Entry> result = new ArrayList<>();
        for (Entry entry : entries) {
            if (minimum != Level.ALL && entry.level.priority < minimum.priority) continue;
            if (query.isEmpty() || entry.text.toLowerCase(Locale.ROOT).contains(query)) result.add(entry);
        }
        return result;
    }
}
