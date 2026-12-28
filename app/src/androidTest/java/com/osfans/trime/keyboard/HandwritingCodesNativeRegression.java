/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.keyboard;

import android.content.Context;
import com.osfans.trime.core.CandidateItem;
import com.osfans.trime.core.Rime;
import java.io.File;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

/** Compare handwriting annotations with the real native reverse translator. */
final class HandwritingCodesNativeRegression {
    private static int checks;
    private static void check(boolean value, String message) { checks++; if (!value) throw new AssertionError(message); }
    private static void put(File dir, String name, String value) throws Exception {
        Files.write(new File(dir, name).toPath(), value.getBytes(StandardCharsets.UTF_8));
    }
    private static Method method(String name, Class<?>... types) throws Exception {
        Method method = Rime.class.getDeclaredMethod(name, types); method.setAccessible(true); return method;
    }
    private static String[] query(String schema, String... words) throws Exception {
        return (String[]) method("getHandwritingCodes", String.class, String[].class).invoke(null, schema, words);
    }
    private static String schema(String id, String translator, String dictionary, String algebra) {
        String ns = translator.contains("@") ? translator.substring(translator.indexOf('@') + 1) : "translator";
        return "schema: {schema_id: " + id + ", name: " + id + ", version: '1'}\n"
                + "engine:\n  processors: [speller, selector, express_editor]\n  segmentors: [abc_segmentor, fallback_segmentor]\n  translators: [" + translator + "]\n"
                + "speller:\n  alphabet: abcdefghijklmnopqrstuvwxyz\n  delimiter: \" '\"\n" + algebra
                + ns + ":\n  dictionary: " + dictionary + "\n  prism: " + id + "\n  enable_user_dict: false\n";
    }
    private static String reverse(String schema, String ns, String source, String target, String format) {
        String component = ns.equals("reverse_lookup") ? "reverse_lookup_translator" : "reverse_lookup_translator@" + ns;
        return schema.replace("processors: [speller,", "processors: [recognizer, speller,")
                .replace("segmentors: [abc_segmentor,", "segmentors: [matcher, abc_segmentor,")
                .replace("translators: [", "translators: [" + component + ", ")
                + "recognizer:\n  patterns:\n    reverse_lookup: '^~[a-z]*$'\n"
                + ns + ":\n  dictionary: " + source + "\n  prism: " + (source.equals("hw_table") ? "hw_shape" : "hw_raw")
                + "\n  prefix: '~'\n" + (target == null ? "" : "  target: " + target + "\n")
                + "  comment_format:\n" + format;
    }
    private static void matchesInput(String schema, String input, String text, String expected) throws Exception {
        check(Rime.selectRimeSchema(schema), "select reverse fixture " + schema);
        check(query(schema, text)[0].equals(expected), "handwriting comment follows reverse settings for " + schema);
        Rime.clearRimeComposition();
        Rime.simulateRimeKeySequence(input);
        CandidateItem found = null;
        for (CandidateItem item : Rime.getRimeCandidates(0, 20)) {
            if (item.getText().equals(text)) { found = item; break; }
        }
        check(found != null, "real reverse translator produces " + text + " in " + schema);
        String before = Rime.getRimeRawInput();
        check(query(schema, text)[0].equals(found.getComment()), "handwriting equals actual reverse comment: " + found.getComment());
        check(before.equals(Rime.getRimeRawInput()), "lookup preserves active reverse input");
        Rime.clearRimeComposition();
    }
    static int run(Context context) throws Exception {
        checks = 0;
        if (!context.getPackageName().equals("com.nirenr.round")) throw new AssertionError("Use the isolated handwriting test package");
        File root = Files.createTempDirectory(context.getCacheDir().toPath(), "handwriting-codes-").toFile();
        File shared = new File(root, "shared"), user = new File(root, "user");
        if (!shared.mkdir() || !user.mkdir()) throw new AssertionError("Cannot create code test workspace");
        try {
            String[] schemas = {"hw_raw", "hw_double", "hw_shape", "hw_alias", "hw_reverse", "hw_target", "hw_named_default", "hw_multi", "hw_format"};
            StringBuilder defaults = new StringBuilder("config_version: '1'\nschema_list:\n");
            for (String id : schemas) defaults.append("  - schema: ").append(id).append('\n');
            put(shared, "default.yaml", defaults.toString());
            put(shared, "hw_pinyin.dict.yaml", "---\nname: hw_pinyin\nversion: '1'\nsort: by_weight\nuse_preset_vocabulary: false\n...\n你\tni\t100\n好\thao\t100\n你好\tni hao\t100\n行\txing\t50\n行\thang\t50\n𠮷\tji\t10\n");
            put(shared, "hw_table.dict.yaml", "---\nname: hw_table\nversion: '1'\nsort: by_weight\nuse_preset_vocabulary: false\n...\n你\tab\t100\n好\tcd\t100\n你好\tabcd\t100\n𠮷\tjk\t10\n");
            put(shared, "hw_raw.schema.yaml", schema("hw_raw", "script_translator", "hw_pinyin", ""));
            put(shared, "hw_double.schema.yaml", schema("hw_double", "script_translator", "hw_pinyin",
                    "  algebra:\n    - xform/^ni$/ab/\n    - xform/^hao$/cd/\n    - derive/^ab$/a/\n    - derive/^cd$/c/\n    - abbrev/^(.).+$/$1/\n"));
            put(shared, "hw_shape.schema.yaml", schema("hw_shape", "table_translator", "hw_table", ""));
            put(shared, "hw_alias.schema.yaml", schema("hw_alias", "script_translator@main", "hw_pinyin", "")
                    .replace("prism: hw_alias", "prism: hw_double"));
            put(shared, "hw_reverse.schema.yaml", reverse(schema("hw_reverse", "script_translator", "hw_pinyin", ""),
                    "reverse_lookup", "hw_table", null, "    - xform/^ni$/nǐ/\n    - xform/ /·/\n"));
            put(shared, "hw_target.schema.yaml", reverse(schema("hw_target", "script_translator@main", "hw_pinyin", ""),
                    "code_hint", "hw_pinyin", "hint", "    - xform/^/〔/\n    - xform/$/〕/\n")
                    + "hint:\n  dictionary: hw_table\n");
            put(shared, "hw_named_default.schema.yaml", reverse(schema("hw_named_default", "script_translator@main", "hw_pinyin", ""),
                    "reverse_lookup", "hw_pinyin", null, "    - xform/^/[/\n    - xform/$/]/\n")
                    + "translator:\n  dictionary: hw_table\n");
            put(shared, "hw_multi.schema.yaml", reverse(schema("hw_multi", "script_translator", "hw_pinyin", ""),
                    "main_hint", "hw_table", "translator", "    - xform/^ni$/nǐ/\n")
                    .replace("translators: [", "translators: [reverse_lookup_translator@other_hint, ")
                    + "other_hint:\n  dictionary: hw_pinyin\n  prism: hw_raw\n  target: hint\n  tag: other_lookup\nhint:\n  dictionary: hw_table\n");
            put(shared, "hw_format.schema.yaml", schema("hw_format", "script_translator", "hw_pinyin", "")
                    + "reverse_lookup:\n  comment_format:\n    - xform/^ni$/nǐ/\n");
            method("startupRimeForOperation", String.class, String.class, String.class, boolean.class, long.class, boolean.class)
                    .invoke(null, shared.getAbsolutePath(), user.getAbsolutePath(), "code-test", true, 0L, false);
            method("joinRimeMaintenance").invoke(null);
            check(new File(user, "build/hw_pinyin.reverse.bin").isFile(), "deploy miniature reverse dictionary");
            check(Rime.selectRimeSchema("hw_raw"), "select pinyin schema without a reverse translator");
            String[] codes = query("hw_raw", "你", "你好", "好你", "𠮷", "?");
            check(Arrays.equals(codes, new String[]{"ni", "", "", "ji", ""}), "use exact reverse codes without invented phrase combinations: " + Arrays.toString(codes));
            check(query("hw_raw", "行")[0].equals("hang xing"), "preserve native multiple-code order and separators");
            Rime.simulateRimeKeySequence("ni"); String input = Rime.getRimeRawInput();
            query("hw_raw", "好");
            check(input.equals(Rime.getRimeRawInput()), "code lookup leaves current composition unchanged");
            check(Rime.selectRimeSchema("hw_double"), "select schema with transformed, derived and abbreviated input");
            codes = query("hw_double", "你", "你好");
            check(Arrays.equals(codes, new String[]{"ni", ""}), "show dictionary codes like reverse lookup, without Prism input variants: " + Arrays.toString(codes));
            check(query("hw_raw", "你").length == 0, "reject an old schema identity");
            check(Rime.selectRimeSchema("hw_shape"), "select shape schema");
            check(Arrays.equals(query("hw_shape", "你", "你好", "𠮷", "?"), new String[]{"ab", "abcd", "jk", ""}), "shape and whole-word codes follow the reverse dictionary");
            check(Rime.selectRimeSchema("hw_alias") && query("hw_alias", "你")[0].equals("ni"), "internally query named main translator without requiring a configured reverse translator");
            check(query("hw_alias", "你", "好", "你", "好", "你", "好").length == 0, "bound native batch size");
            matchesInput("hw_reverse", "~ab", "你", "nǐ");
            check(query("hw_reverse", "行")[0].equals("hang·xing"), "apply comment_format to the entire native code string");
            matchesInput("hw_target", "~ni", "你", "〔ab〕");
            matchesInput("hw_named_default", "~ni", "你", "[ab]");
            matchesInput("hw_multi", "~ab", "你", "nǐ");
            check(Rime.selectRimeSchema("hw_format") && query("hw_format", "你")[0].equals("nǐ"), "apply existing reverse format even when the translator is not registered");
        } finally {
            method("exitRimeForOperation").invoke(null);
            try (java.util.stream.Stream<java.nio.file.Path> files = Files.walk(root.toPath())) {
                for (java.nio.file.Path path : files.sorted(java.util.Comparator.reverseOrder()).toArray(java.nio.file.Path[]::new)) Files.delete(path);
            }
        }
        check(query("hw_raw", "你").length == 0, "read-only lookup does not reopen a finalized session");
        return checks;
    }
}
