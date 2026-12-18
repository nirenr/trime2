/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.cloud;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Readable Rime table TSV: phrase TAB original-code TAB selection-count. */
public final class CloudHistoryDocument {
    public static final int MAX_ENTRIES = 10000;
    public static final class Entry {
        public final String code, text;
        public final int count;
        public Entry(String code, String text, int count) {
            if (!valid(code, text) || count < 1 || count > 1000000)
                throw new IllegalArgumentException("词条、编码或次数不合法");
            this.code = code; this.text = text; this.count = count;
        }
    }
    public final String schema;
    public final List<Entry> entries;
    public CloudHistoryDocument(String schema, List<Entry> entries) {
        this.schema = schema == null ? "" : schema;
        this.entries = Collections.unmodifiableList(new ArrayList<>(entries));
    }
    public static boolean valid(String code, String text) {
        if (code == null || code.isEmpty() || text == null || text.isEmpty()
                || code.startsWith(" ") || code.endsWith(" ")
                || code.getBytes(StandardCharsets.UTF_8).length > 512
                || text.getBytes(StandardCharsets.UTF_8).length > 4096) return false;
        for (String value : new String[]{code, text})
            for (int i = 0; i < value.length(); i++) {
                char c = value.charAt(i);
                if (c < 32 || c == 127) return false;
                if (Character.isHighSurrogate(c)) {
                    if (++i >= value.length() || !Character.isLowSurrogate(value.charAt(i))) return false;
                } else if (Character.isLowSurrogate(c)) return false;
            }
        return true;
    }
    public static CloudHistoryDocument read(InputStream input) throws IOException {
        InputStream bounded = new FilterInputStream(input) {
            int remaining = 8 * 1024 * 1024;
            @Override public int read(byte[] data, int offset, int count) throws IOException {
                int read = super.read(data, offset, Math.min(count, remaining + 1));
                if (read > 0 && (remaining -= read) < 0) throw new IOException("文件过大，请分批导入");
                return read;
            }
            @Override public int read() throws IOException {
                int value = super.read();
                if (value >= 0 && --remaining < 0) throw new IOException("文件过大，请分批导入");
                return value;
            }
        };
        BufferedReader reader = new BufferedReader(new InputStreamReader(bounded, StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)));
        String schema = "", line;
        int lineNumber = 0, bytes = 0;
        Map<String, Entry> entries = new LinkedHashMap<>();
        while ((line = reader.readLine()) != null) {
            if (++lineNumber == 1 && line.startsWith("\ufeff")) line = line.substring(1);
            bytes += line.length();
            if (bytes > 8 * 1024 * 1024 || lineNumber > 100000)
                throw new IOException("文件过大，请分批导入");
            if (line.startsWith("# schema: ") && line.indexOf('\t') < 0) { schema = line.substring(10); continue; }
            if (line.isEmpty() || line.startsWith("#") && line.indexOf('\t') < 0
                    || line.equals("# 词条\t原始编码\t次数")) continue;
            String[] fields = line.split("\t", -1);
            try {
                if (fields.length < 2 || fields.length > 3) throw new IllegalArgumentException();
                Entry entry = new Entry(fields[1], fields[0], fields.length == 2 || fields[2].isEmpty() ? 1 : Integer.parseInt(fields[2]));
                String key = entry.code + '\t' + entry.text;
                Entry old = entries.get(key);
                if (old == null || old.count < entry.count) entries.put(key, entry);
                if (entries.size() > MAX_ENTRIES) throw new IOException("单次最多导入 " + MAX_ENTRIES + " 条");
            } catch (IllegalArgumentException e) { throw new IOException("第 " + lineNumber + " 行格式错误，应为：词条<Tab>编码<Tab>次数", e); }
        }
        return new CloudHistoryDocument(schema, new ArrayList<>(entries.values()));
    }
    public void write(OutputStream output) throws IOException {
        Writer writer = new OutputStreamWriter(output, StandardCharsets.UTF_8);
        writer.write("# Trime cloud history\n# schema: " + schema.replace('\n',' ').replace('\r',' ') + "\n# 词条\t原始编码\t次数\n");
        for (Entry entry : entries) writer.write(entry.text + '\t' + entry.code + '\t' + entry.count + '\n');
        writer.flush();
    }
    public static List<Entry> fromNative(String[] rows) {
        if (rows == null || rows.length % 3 != 0) throw new IllegalStateException("云词库读取失败");
        List<Entry> entries = new ArrayList<>();
        for (int i = 0; i < rows.length; i += 3) entries.add(new Entry(rows[i], rows[i + 1], Math.max(1, Integer.parseInt(rows[i + 2]))));
        return entries;
    }
}
