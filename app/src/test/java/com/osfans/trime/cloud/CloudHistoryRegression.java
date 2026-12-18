/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.cloud;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

public final class CloudHistoryRegression {
    private static int checks;
    private static void check(boolean value, String message) { checks++; if (!value) throw new AssertionError(message); }
    private static CloudHistoryDocument read(String text) throws IOException {
        return CloudHistoryDocument.read(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
    }
    public static void main(String[] args) throws Exception {
        List<CloudHistoryDocument.Entry> entries = Arrays.asList(
                new CloudHistoryDocument.Entry("ni'hao", "你好", 3),
                new CloudHistoryDocument.Entry("12345", "数字形码😀", 1),
                new CloudHistoryDocument.Entry("ab cd", "two words", 7));
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        new CloudHistoryDocument("custom_schema", entries).write(output);
        CloudHistoryDocument document = CloudHistoryDocument.read(new ByteArrayInputStream(output.toByteArray()));
        check(document.schema.equals("custom_schema"), "schema retained");
        check(document.entries.size() == 3, "all entries round trip");
        for (int i = 0; i < entries.size(); i++) {
            check(document.entries.get(i).code.equals(entries.get(i).code), "raw code preserved");
            check(document.entries.get(i).text.equals(entries.get(i).text), "Unicode and spaces preserved");
            check(document.entries.get(i).count == entries.get(i).count, "count preserved");
        }
        document = read("\ufeff# comment\n同词\tabc\t2\n同词\tabc\t9\n同词\tabd\n");
        check(document.entries.size() == 2 && document.entries.get(0).count == 9, "duplicates merge by code and word, keeping max count");
        document = read("#include\tinc\t1\n# schema: literal\tlit\t1\n");
        check(document.entries.size() == 2 && document.entries.get(0).text.equals("#include"), "words starting with hash are not treated as metadata");
        for (String invalid : Arrays.asList("词\t\t1", "词\tcode\t-1", "词\tcode\tx", "词\tcode\t1\textra", "词\t code\t1")) {
            try { read(invalid); throw new AssertionError("bad row accepted"); }
            catch (IOException e) { check(e.getMessage().contains("第 1 行"), "error identifies row"); }
        }
        check(!CloudHistoryDocument.valid("a", "\ud800"), "unpaired surrogate rejected before JNI");
        check(!CloudHistoryDocument.valid("a\u0000b", "词"), "control rejected");
        check(CloudHistoryDocument.fromNative(new String[]{"123", "词", "2"}).get(0).count == 2, "native row parsed");
        StringBuilder tooMany = new StringBuilder();
        for (int i = 0; i <= CloudHistoryDocument.MAX_ENTRIES; i++) tooMany.append("词\t").append(i).append("\t1\n");
        try { read(tooMany.toString()); throw new AssertionError("overlarge import accepted"); }
        catch (IOException e) { check(e.getMessage().contains("10000"), "bounded import"); }
        System.out.println("Cloud history document: " + checks + " checks passed");
    }
}
