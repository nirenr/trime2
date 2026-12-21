/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.util;

import java.util.Random;

public final class TableTextRegression {
    private static int checks;
    private static void check(boolean condition, String message) { checks++; if (!condition) throw new AssertionError(message); }
    private static TableText.Table table(String source) {
        TableText.Document document = TableText.prepare(source);
        check(document.tables.size() == 1, "one table must be recognized: " + source);
        return document.tables.get(0);
    }
    private static void grid(TableText.Table table) {
        String output = table.render();
        check(output != null && output.startsWith("┌") && output.endsWith("┘"), "grid has complete borders");
        int width = TableText.width(output.split("\n")[0]);
        for (String line : output.split("\n")) check(TableText.width(line) == width, "every table row has the same character width: " + line);
    }
    public static void main(String[] args) {
        TableText.Table basic = table("| 项目 | 数值 |\n| --- | ---: |\n| 中文 | 12 |\n| English | 345 |\n");
        grid(basic);
        check(basic.render().contains("│ 中文    │   12 │"), "CJK cell and right-aligned values use correct padding: " + basic.render());
        check(table("Name | Value\n---|:---:\nabc|1").alignment[1] == 0, "tables without exterior pipes and centered alignment");
        TableText.Table escaped = table("| A | B |\n|---|---|\n| a\\|b | `x|y` |");
        check(escaped.rows.get(1).get(0).equals("a\\|b") && escaped.rows.get(1).get(1).equals("`x|y`"), "escaped pipes and inline-code pipes never split a cell");
        TableText.Table empty = table("| A | B | C |\n|---|---|---|\n| 1 | | 3 |\n| 2 | 4 |");
        check(empty.rows.get(1).get(1).isEmpty() && empty.rows.get(2).get(2).isEmpty(), "empty and missing trailing cells are retained");
        grid(empty);
        TableText.Table linebreak = table("| A | B |\n|---|---|\n| long English sentence here | 第一段<br>第二段 |").cells(value -> value);
        grid(linebreak);
        check(linebreak.render().contains("第一段") && linebreak.render().contains("第二段"), "explicit line breaks keep all cell content");
        check(linebreak.render().contains("long English sentence here"), "long cell content stays on its original row");
        check(TableText.prepare("```markdown\n|A|B|\n|---|---|\n|1|2|\n```").tables.isEmpty(), "fenced example table remains code");
        check(TableText.prepare("| A | B |\n| text | text |\n").tables.isEmpty(), "a separator row is required");
        String extra = "| A | B |\n|---|---|\n|1|2|3|";
        check(TableText.prepare(extra).markdown.equals(extra), "malformed extra cells are never dropped");
        check(table("|列|\n|-|\n|值|").rows.size() == 2, "single-column tables and short separator syntax");
        check(table("|A|B|\r\n|---|---|\r\n|1|2|\r\n").rows.size() == 2, "Windows newlines are supported");
        check(table("> |A|B|\n> |---|---|\n> |1|2|").source.startsWith("|A|B|"), "blockquote table retains Markdown container outside the protected marker");
        TableText.Document multiple = TableText.prepare("|A|B|\n|---|---|\n|1|2|\n\n|C|D|\n|---|---|\n|3|4|");
        check(multiple.tables.size() == 2 && !multiple.tables.get(0).token.equals(multiple.tables.get(1).token), "multiple tables have unique tokens");
        check(!table("| A | B |\n|---|---|\n| \ue000TRIMETABLE0\ue001 | 1 |").token.equals("\ue000TRIMETABLE0\ue001"), "literal token-like content cannot collide");
        String huge = "|A|B|\n|---|---|\n" + "|1|2|\n".repeat(200);
        check(TableText.prepare(huge).markdown.equals(huge), "oversized table remains intact");
        check(TableText.width("中文abc") == 7 && TableText.width("a\u0301") == 1, "CJK width and combining accents");
        check(TableText.width("👩‍💻🇨🇳❤️1️⃣") == 8, "joined emoji, flags, variation selectors and keycaps retain grapheme widths");
        TableText.Table emoji = table("| A | B |\n|---|---|\n|👩‍💻🇨🇳|a\u0301|"); grid(emoji);
        check(emoji.render().contains("👩‍💻🇨🇳"), "cell rendering preserves joined emoji and flags");
        Random random = new Random(20261218);
        String alphabet = "abc中文\\|`-:[]&<> \n";
        for (int n = 0; n < 500; n++) {
            StringBuilder input = new StringBuilder();
            for (int i = 0; i < 160; i++) input.append(alphabet.charAt(random.nextInt(alphabet.length())));
            TableText.Document document = TableText.prepare(input.toString());
            for (TableText.Table t : document.tables) grid(t);
            check(document.markdown != null, "malformed input must always preserve renderable text");
        }
        System.out.println("PASS " + checks + " Unicode table parsing, alignment, explicit newlines, code protection and fallback checks");
    }
}
