/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.util;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Bounded Markdown pipe tables rendered as real Unicode box-drawing characters. */
public final class TableText {
    private static final int MAX_SOURCE = 32768, MAX_ROWS = 128, MAX_COLUMNS = 12, MAX_OUTPUT = 262144;
    private TableText() {}

    interface CellRenderer { String render(String markdown); }

    static final class Document {
        final String markdown;
        final List<Table> tables;
        Document(String markdown, List<Table> tables) { this.markdown = markdown; this.tables = tables; }
    }

    static final class Table {
        final String token, source;
        final List<List<String>> rows;
        final int[] alignment;
        Table(String token, String source, List<List<String>> rows, int[] alignment) {
            this.token = token; this.source = source; this.rows = rows; this.alignment = alignment;
        }
        Table cells(CellRenderer renderer) {
            List<List<String>> rendered = new ArrayList<>();
            for (List<String> row : rows) {
                List<String> values = new ArrayList<>();
                for (String value : row) values.add(renderer.render(value.replaceAll("(?i)<br\\s*/?>", "\n")));
                rendered.add(values);
            }
            return new Table(token, source, rendered, alignment);
        }

        String render() {
            int columns = alignment.length;
            int[] sizes = new int[columns];
            Arrays.fill(sizes, 2);
            for (List<String> row : rows) for (int c = 0; c < columns; c++) {
                String value = row.get(c);
                for (String line : value.split("\n", -1)) sizes[c] = Math.max(sizes[c], width(line));
            }
            StringBuilder out = new StringBuilder();
            border(out, sizes, '┌', '┬', '┐');
            for (int r = 0; r < rows.size(); r++) {
                List<List<String>> cells = new ArrayList<>(); int height = 1;
                for (int c = 0; c < columns; c++) {
                    List<String> lines = Arrays.asList(rows.get(r).get(c).split("\n", -1));
                    cells.add(lines); height = Math.max(height, lines.size());
                }
                for (int line = 0; line < height; line++) {
                    out.append('\n').append('│');
                    for (int c = 0; c < columns; c++) {
                        List<String> lines = cells.get(c); String value = line < lines.size() ? lines.get(line) : "";
                        int gap = sizes[c] - width(value), left = alignment[c] > 0 ? gap : alignment[c] == 0 ? gap / 2 : 0;
                        out.append(' ').append(spaces(left)).append(value).append(spaces(gap - left)).append(" │");
                    }
                    if (out.length() > MAX_OUTPUT) return null;
                }
                out.append('\n');
                border(out, sizes, r == rows.size() - 1 ? '└' : '├', r == rows.size() - 1 ? '┴' : '┼', r == rows.size() - 1 ? '┘' : '┤');
            }
            return out.toString();
        }
    }

    static Document prepare(String source) {
        if (source == null) source = "";
        String prefix = "\ue000TRIMETABLE";
        while (source.contains(prefix)) prefix += "X";
        StringBuilder output = new StringBuilder(); List<Table> tables = new ArrayList<>();
        for (int at = 0; at < source.length();) {
            int code = MathText.codeEnd(source, at, false);
            if (code > at) { output.append(source, at, code); at = code; continue; }
            if (at == 0 || source.charAt(at - 1) == '\n') {
                int end = lineEnd(source, at);
                String header = line(source, at, end), indent = indentation(header);
                List<String> headings = split(header.substring(indent.length()));
                if (headings != null && headings.size() <= MAX_COLUMNS && end < source.length()) {
                    int separatorEnd = lineEnd(source, end);
                    String separator = line(source, end, separatorEnd);
                    if (separator.startsWith(indent)) {
                        List<String> alignment = split(separator.substring(indent.length()));
                        if (alignment != null && alignment.size() == headings.size() && delimiter(alignment)) {
                            List<List<String>> rows = new ArrayList<>(); rows.add(headings);
                            StringBuilder raw = new StringBuilder(header.substring(indent.length())).append('\n').append(separator.substring(indent.length()));
                            int consumed = separatorEnd;
                            boolean bounded = true;
                            while (consumed < source.length()) {
                                int next = lineEnd(source, consumed); String candidate = line(source, consumed, next);
                                if (!candidate.startsWith(indent)) break;
                                List<String> row = split(candidate.substring(indent.length()));
                                if (row == null) break;
                                if (row.size() > headings.size()) { bounded = false; break; }
                                while (row.size() < headings.size()) row.add("");
                                if (bounded) {
                                    rows.add(row); raw.append('\n').append(candidate.substring(indent.length()));
                                    if (rows.size() > MAX_ROWS || raw.length() > MAX_SOURCE) bounded = false;
                                }
                                consumed = next;
                            }
                            if (bounded && raw.length() <= MAX_SOURCE) {
                                int[] align = new int[alignment.size()];
                                for (int c = 0; c < align.length; c++) {
                                    String cell = alignment.get(c); align[c] = cell.endsWith(":") ? cell.startsWith(":") ? 0 : 1 : -1;
                                }
                                String token = prefix + tables.size() + "\ue001";
                                tables.add(new Table(token, raw.toString(), rows, align));
                                output.append(indent).append(token);
                                if (consumed > 0 && source.charAt(consumed - 1) == '\n') output.append('\n');
                                at = consumed; continue;
                            }
                            // Preserve an oversized or malformed table as a whole, without converting a suffix.
                            output.append(source, at, consumed); at = consumed; continue;
                        }
                    }
                }
            }
            output.append(source.charAt(at++));
        }
        return new Document(output.toString(), tables);
    }

    private static int lineEnd(String source, int start) { int end = source.indexOf('\n', start); return end < 0 ? source.length() : end + 1; }
    private static String line(String source, int start, int end) {
        while (end > start && (source.charAt(end - 1) == '\n' || source.charAt(end - 1) == '\r')) end--;
        return source.substring(start, end);
    }
    private static String indentation(String line) {
        int at = 0;
        while (at < line.length() && (line.charAt(at) == ' ' || line.charAt(at) == '\t' || line.charAt(at) == '>')) at++;
        return line.substring(0, at);
    }
    private static boolean delimiter(List<String> cells) {
        for (String cell : cells) if (!cell.matches(":?-+:?")) return false;
        return true;
    }
    private static List<String> split(String line) {
        String text = line.trim(); if (text.isEmpty()) return null;
        List<String> cells = new ArrayList<>(); StringBuilder cell = new StringBuilder();
        boolean pipe = false; int code = 0;
        for (int i = 0; i < text.length();) {
            char c = text.charAt(i);
            if (c == '\\' && i + 1 < text.length()) { cell.append(c).append(text.charAt(i + 1)); i += 2; continue; }
            if (c == '`') {
                int end = i + 1; while (end < text.length() && text.charAt(end) == '`') end++;
                int length = end - i;
                if (code == length) code = 0;
                else if (code == 0 && text.indexOf(text.substring(i, end), end) >= 0) code = length;
                cell.append(text, i, end); i = end; continue;
            }
            if (c == '|' && code == 0) { cells.add(cell.toString().trim()); cell.setLength(0); pipe = true; }
            else cell.append(c);
            i++;
        }
        if (!pipe) return null;
        cells.add(cell.toString().trim());
        if (text.startsWith("|")) cells.remove(0);
        if (text.endsWith("|") && !escaped(text, text.length() - 1)) cells.remove(cells.size() - 1);
        return cells.isEmpty() ? null : cells;
    }
    private static boolean escaped(String text, int at) { int count = 0; while (at > 0 && text.charAt(--at) == '\\') count++; return (count & 1) != 0; }
    private static void border(StringBuilder output, int[] sizes, char left, char middle, char right) {
        output.append(left);
        for (int c = 0; c < sizes.length; c++) {
            for (int i = 0; i < sizes[c] + 2; i++) output.append('─');
            output.append(c == sizes.length - 1 ? right : middle);
        }
    }
    private static String spaces(int count) { char[] spaces = new char[Math.max(0, count)]; Arrays.fill(spaces, ' '); return new String(spaces); }

    /** One visual cell cluster: keep accents, emoji modifiers, flags and joined emoji together. */
    static int nextCell(String text, int at) {
        int first = text.codePointAt(at); int end = at + Character.charCount(first);
        if (first >= 0x1f1e6 && first <= 0x1f1ff && end < text.length()) {
            int next = text.codePointAt(end); if (next >= 0x1f1e6 && next <= 0x1f1ff) end += Character.charCount(next);
        }
        while (end < text.length()) {
            int c = text.codePointAt(end), type = Character.getType(c);
            if (type == Character.NON_SPACING_MARK || type == Character.COMBINING_SPACING_MARK || type == Character.ENCLOSING_MARK
                    || c >= 0xfe00 && c <= 0xfe0f || c >= 0x1f3fb && c <= 0x1f3ff) end += Character.charCount(c);
            else if (c == 0x200d && end + 1 < text.length()) { end++; end += Character.charCount(text.codePointAt(end)); }
            else break;
        }
        return end;
    }
    static int width(String text) {
        int total = 0;
        for (int at = 0; at < text.length();) {
            int end = nextCell(text, at), cells = 0;
            for (int p = at; p < end;) {
                int c = text.codePointAt(p); p += Character.charCount(c);
                int type = Character.getType(c);
                if (c == 0xfe0f || c == 0x20e3) cells = 2;
                if (c == '\n' || c == '\r' || c == 0x200d || type == Character.NON_SPACING_MARK
                        || type == Character.COMBINING_SPACING_MARK || type == Character.ENCLOSING_MARK) continue;
                boolean wide = c >= 0x2e80 && (c <= 0xa4cf || c >= 0xac00 && c <= 0xd7af || c >= 0xf900 && c <= 0xfaff
                        || c >= 0xff01 && c <= 0xff60 || c >= 0x1f000);
                cells = Math.max(cells, wide ? 2 : 1);
            }
            total += cells; at = end;
        }
        return total;
    }
}
