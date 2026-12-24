/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.data.userdict;

import com.osfans.trime.cloud.CloudHistoryDocument;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.charset.CodingErrorAction;
import java.util.*;

/** Rime user dictionary export: text TAB stored syllable-code TAB commits. */
public final class UserDictionaryDocument {
    public static final int MAX_ENTRIES = 100000;
    public static final String CONSTRUCTED_PREFIX = "\u007fenc\u001f";
    public static final class Entry {
        public final String code, text;
        public final int count;
        public Entry(String code, String text, int count) {
            String readableCode = code != null && code.startsWith(CONSTRUCTED_PREFIX) ? code.substring(CONSTRUCTED_PREFIX.length()) : code;
            if (!CloudHistoryDocument.valid(readableCode, text) || count < 0)
                throw new IllegalArgumentException("词条或编码不合法，次数须为非负整数");
            this.code = code; this.text = text; this.count = count;
        }
        public boolean isConstructed() { return code.startsWith(CONSTRUCTED_PREFIX); }
        public String displayCode() { return isConstructed() ? code.substring(CONSTRUCTED_PREFIX.length()) : code; }
    }
    public final String dictionary;
    public final List<Entry> entries;
    public UserDictionaryDocument(String dictionary, List<Entry> entries) {
        this.dictionary = dictionary == null ? "" : dictionary;
        this.entries = Collections.unmodifiableList(new ArrayList<>(entries));
    }
    public static UserDictionaryDocument read(InputStream input) throws IOException {
        InputStream bounded = new FilterInputStream(input) {
            int remaining = 32 * 1024 * 1024;
            @Override public int read(byte[] data, int offset, int count) throws IOException {
                int n = super.read(data, offset, Math.min(count, remaining + 1));
                if (n > 0 && (remaining -= n) < 0) throw new IOException("文件超过 32 MiB，请分批导入");
                return n;
            }
            @Override public int read() throws IOException {
                int n = super.read();
                if (n >= 0 && --remaining < 0) throw new IOException("文件超过 32 MiB，请分批导入");
                return n;
            }
        };
        BufferedReader reader = new BufferedReader(new InputStreamReader(bounded,
                StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)));
        Map<String, Entry> entries = new LinkedHashMap<>();
        String dictionary = "", line; int number = 0; boolean comments = true;
        while ((line = reader.readLine()) != null) {
            if (++number == 1 && line.startsWith("\ufeff")) line = line.substring(1);
            if (comments && line.equals("# no comment")) { comments = false; continue; }
            if (comments && line.startsWith("# dictionary: ")) { dictionary = line.substring(14); continue; }
            if (comments && line.startsWith("#@/db_name\t")) {
                dictionary = line.substring(11).replaceFirst("\\.userdb(?:\\..*)?$", ""); continue;
            }
            if (line.trim().isEmpty() || comments && line.startsWith("#")) continue;
            try {
                String[] fields = line.split("\t", -1);
                if (fields.length < 2 || fields.length > 3) throw new IllegalArgumentException();
                Entry entry = new Entry(fields[1].trim(), fields[0],
                        fields.length == 2 || fields[2].isEmpty() ? 1 : Integer.parseInt(fields[2]));
                String key = entry.code + '\t' + entry.text;
                Entry old = entries.get(key);
                if (old == null || old.count < entry.count) entries.put(key, entry);
                if (entries.size() > MAX_ENTRIES) throw new IOException("单次最多导入 " + MAX_ENTRIES + " 条");
            } catch (IllegalArgumentException e) {
                throw new IOException("第 " + number + " 行格式错误，应为：词条<Tab>编码<Tab>次数", e);
            }
        }
        return new UserDictionaryDocument(dictionary, new ArrayList<>(entries.values()));
    }
    public void write(OutputStream output) throws IOException {
        Writer writer = new OutputStreamWriter(output, StandardCharsets.UTF_8);
        writer.write("# Rime user dictionary export\n# dictionary: " + dictionary.replace('\n', ' ').replace('\r', ' ')
                + "\n# 词条\t编码\t次数\n# no comment\n");
        for (Entry entry : entries) writer.write(entry.text + '\t' + entry.code + '\t' + entry.count + '\n');
        writer.flush();
    }
    public static List<Entry> fromNative(String[] rows) {
        if (rows == null || rows.length % 3 != 0) throw new IllegalStateException("用户词库读取失败");
        List<Entry> entries = new ArrayList<>();
        for (int i = 0; i < rows.length; i += 3) entries.add(new Entry(rows[i], rows[i + 1], Integer.parseInt(rows[i + 2])));
        return entries;
    }
}
