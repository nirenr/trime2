/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.util;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** A bounded TeX-to-text formatter. Output is real, editable Unicode, never an image or placeholder. */
public final class MathText {
    private MathText() {}
    private static final int MAX_FORMULA = 8192, MAX_DEPTH = 32, MAX_WIDTH = 160, MAX_ROWS = 80;
    private static final Map<String, String> SYMBOLS = new HashMap<>();
    static {
        symbols("alpha α beta β gamma γ delta δ epsilon ε varepsilon ϵ zeta ζ eta η theta θ vartheta ϑ iota ι kappa κ lambda λ mu μ nu ν xi ξ omicron ο pi π varpi ϖ rho ρ varrho ϱ sigma σ varsigma ς tau τ upsilon υ phi φ varphi ϕ chi χ psi ψ omega ω");
        symbols("Gamma Γ Delta Δ Theta Θ Lambda Λ Xi Ξ Pi Π Sigma Σ Upsilon Υ Phi Φ Psi Ψ Omega Ω");
        symbols("times × div ÷ cdot · ast ∗ star ⋆ pm ± mp ∓ circ ∘ bullet • degree ° prime ′ infty ∞ partial ∂ nabla ∇ hbar ℏ ell ℓ Re ℜ Im ℑ");
        symbols("le ≤ leq ≤ ge ≥ geq ≥ ne ≠ neq ≠ approx ≈ sim ∼ simeq ≃ equiv ≡ cong ≅ propto ∝ ll ≪ gg ≫ prec ≺ succ ≻ perpendicular ⊥ perp ⊥ parallel ∥ mid ∣ nmid ∤");
        symbols("in ∈ notin ∉ ni ∋ subset ⊂ supset ⊃ subseteq ⊆ supseteq ⊇ nsubseteq ⊈ nsupseteq ⊉ cup ∪ cap ∩ bigcup ⋃ bigcap ⋂ setminus ∖ emptyset ∅ varnothing ∅ forall ∀ exists ∃ nexists ∄ neg ¬ land ∧ lor ∨ wedge ∧ vee ∨");
        symbols("to → rightarrow → leftarrow ← leftrightarrow ↔ Rightarrow ⇒ Leftarrow ⇐ Leftrightarrow ⇔ implies ⇒ iff ⇔ mapsto ↦ longrightarrow ⟶ longleftarrow ⟵ longleftrightarrow ⟷ uparrow ↑ downarrow ↓");
        symbols("sum ∑ prod ∏ coprod ∐ int ∫ iint ∬ iiint ∭ oint ∮ bigoplus ⨁ bigotimes ⨂ oplus ⊕ otimes ⊗ odot ⊙ cdots ⋯ ldots … dots … vdots ⋮ ddots ⋱ angle ∠ triangle △ therefore ∴ because ∵");
        symbols("langle ⟨ rangle ⟩ lceil ⌈ rceil ⌉ lfloor ⌊ rfloor ⌋ lbrace { rbrace } lvert | rvert | vert | lVert ‖ rVert ‖ Vert ‖ backslash ∖");
        for (String name : "sin cos tan cot sec csc arcsin arccos arctan sinh cosh tanh log ln exp lim min max sup inf det gcd lcm mod bmod Pr arg dim ker rank tr".split(" ")) SYMBOLS.put(name, name);
    }
    private static void symbols(String pairs) {
        String[] values = pairs.split(" ");
        for (int i = 0; i < values.length; i += 2) SYMBOLS.put(values[i], values[i + 1]);
    }

    public static final class Formula {
        public final String token, text, source;
        private final String expression;
        public final boolean block;
        Formula(String token, String text, String source, String expression, boolean block) {
            this.token = token; this.text = text; this.source = source; this.expression = expression; this.block = block;
        }
    }
    public static final class Document {
        public final String markdown;
        public final List<Formula> formulas;
        Document(String markdown, List<Formula> formulas) { this.markdown = markdown; this.formulas = formulas; }
        public String plainText() {
            String text = markdown;
            for (Formula formula : formulas) text = text.replace(formula.token, formula.text);
            return text;
        }
    }

    /** Protect formulas before CommonMark consumes backslashes, underscores, or alignment spaces. */
    public static Document prepare(String source) {
        return prepare(source, true);
    }

    /** CommonMark decides whether indentation is list content or a genuine code block. */
    static Document prepareMarkdown(String source) {
        return prepare(source, false);
    }

    private static Document prepare(String source, boolean protectIndentedCode) {
        if (source == null) source = "";
        String prefix = "\ue000TRIMEMATH";
        while (source.contains(prefix)) prefix += "X";
        StringBuilder out = new StringBuilder();
        List<Formula> formulas = new ArrayList<>();
        for (int i = 0; i < source.length();) {
            int codeEnd = codeEnd(source, i, protectIndentedCode);
            if (codeEnd > i) { out.append(source, i, codeEnd); i = codeEnd; continue; }
            char c = source.charAt(i);
            String close = null; int opening = 0; boolean block = false;
            if (!escaped(source, i)) {
                if (source.startsWith("\\(", i)) { close = "\\)"; opening = 2; }
                else if (source.startsWith("\\[", i)) { close = "\\]"; opening = 2; block = true; }
                else if (c == '$') {
                    block = source.startsWith("$$", i); opening = block ? 2 : 1; close = block ? "$$" : "$";
                    if (!block && (i + 1 == source.length() || Character.isWhitespace(source.charAt(i + 1)))) close = null;
                }
            }
            if (close != null) {
                int end = closing(source, i + opening, close, block);
                if (end >= 0) {
                    String raw = source.substring(i, end + close.length());
                    String body = source.substring(i + opening, end);
                    String text = convert(body, block, raw);
                    String token = prefix + formulas.size() + "\ue001";
                    formulas.add(new Formula(token, text, raw, body, block)); out.append(token);
                    i = end + close.length(); continue;
                }
            }
            // Keep Markdown escapes and escaped math openers intact.
            if (c == '\\' && i + 1 < source.length() && !escaped(source, i)) {
                out.append(source, i, i + 2); i += 2;
            } else { out.append(c); i++; }
        }
        return new Document(out.toString(), formulas);
    }

    private static int closing(String text, int from, String close, boolean block) {
        for (int i = from; i < text.length(); i++) {
            if (close.equals("$") && (text.charAt(i) == '\n' || text.charAt(i) == '\r')) return -1;
            if (!text.startsWith(close, i) || escaped(text, i)) continue;
            if (close.equals("$") && (i == from || Character.isWhitespace(text.charAt(i - 1))
                    || i + 1 < text.length() && Character.isDigit(text.charAt(i + 1)))) continue;
            return i;
        }
        return -1;
    }
    private static boolean escaped(String text, int at) {
        int count = 0; while (at > 0 && text.charAt(--at) == '\\') count++;
        return (count & 1) != 0;
    }
    private static int lineEnd(String text, int at) {
        int end = text.indexOf('\n', at); return end < 0 ? text.length() : end + 1;
    }
    private static int run(String text, int at, char c) {
        int end = at; while (end < text.length() && text.charAt(end) == c) end++; return end - at;
    }
    static int codeEnd(String text, int at, boolean protectIndentedCode) {
        if (at == 0 || text.charAt(at - 1) == '\n') {
            int start = at; while (start < text.length() && start - at < 4 && text.charAt(start) == ' ') start++;
            if (protectIndentedCode && (start - at == 4 || start < text.length() && text.charAt(start) == '\t')) return lineEnd(text, at);
            if (start - at < 4 && start < text.length() && (text.charAt(start) == '`' || text.charAt(start) == '~')) {
                char fence = text.charAt(start); int length = run(text, start, fence);
                if (length >= 3) {
                    for (int line = lineEnd(text, start); line < text.length(); line = lineEnd(text, line)) {
                        int p = line; while (p < text.length() && p - line < 4 && text.charAt(p) == ' ') p++;
                        int count = run(text, p, fence);
                        int end = lineEnd(text, line);
                        if (p - line < 4 && count >= length && text.substring(p + count, end).trim().isEmpty()) return end;
                    }
                    return text.length();
                }
            }
        }
        if (text.charAt(at) == '`' && !escaped(text, at)) {
            int length = run(text, at, '`');
            for (int p = at + length; p < text.length();) {
                if (text.charAt(p) != '`') { p++; continue; }
                int count = run(text, p, '`'); if (count == length) return p + count; p += count;
            }
        }
        return at;
    }
    private static String convert(String source, boolean display, String raw) {
        if (source.length() > MAX_FORMULA) return raw;
        try {
            Box result = new Parser(source.trim(), display).parse();
            StringBuilder output = new StringBuilder();
            for (int i = 0; i < result.lines.length; i++) { if (i > 0) output.append('\n'); output.append(result.lines[i]); }
            String text = output.toString();
            return text.isEmpty() ? raw : text;
        } catch (InvalidFormula e) { return raw; }
    }

    public interface LineWidth { float measure(String line); }

    /** Break only top-level relations; fractions and matrix rows remain intact. */
    static String reflow(Formula formula, LineWidth measure, float available) {
        if (formula.text.equals(formula.source) || available <= 0) return formula.text;
        try {
            Parser parser = new Parser(formula.expression.trim(), true);
            Box full = parser.parse();
            if (fits(full, measure, available) || parser.relations.isEmpty()) return formula.text;
            List<Box> groups = new ArrayList<>();
            int start = 0;
            for (int end : parser.relations) {
                if (end > start) groups.add(new Parser(parser.source.substring(start, end).trim(), true).parse());
                start = end;
            }
            groups.add(new Parser(parser.source.substring(start).trim(), true).parse());
            StringBuilder output = new StringBuilder();
            Box line = groups.get(0);
            for (int i = 1; i < groups.size(); i++) {
                Box next = groups.get(i), combined = line.beside(Box.text(" ")).beside(next);
                if (fits(combined, measure, available)) line = combined;
                else { append(output, line); output.append("\n\n"); line = next; }
            }
            append(output, line);
            return output.toString();
        } catch (InvalidFormula e) { return formula.text; }
    }
    private static boolean fits(Box box, LineWidth measure, float available) {
        for (String line : box.lines) if (measure.measure(line) > available) return false;
        return true;
    }
    private static void append(StringBuilder output, Box box) {
        for (int i = 0; i < box.lines.length; i++) {
            if (i > 0) output.append('\n');
            output.append(box.lines[i]);
        }
    }
    private static final class InvalidFormula extends RuntimeException {}
    private static void require(boolean condition) { if (!condition) throw new InvalidFormula(); }

    /** Baseline-aware character canvas for stacked fractions and nested matrices. */
    private static final class Box {
        final String[] lines; final int width, baseline;
        Box(String[] lines, int baseline) {
            this.lines = lines; this.baseline = baseline;
            int w = 0; for (String line : lines) w = Math.max(w, width(line));
            require(w <= MAX_WIDTH && lines.length <= MAX_ROWS); width = w;
        }
        static Box text(String text) { return new Box(new String[]{text}, 0); }
        String single() { require(lines.length == 1); return lines[0]; }
        Box beside(Box right) {
            int top = Math.max(baseline, right.baseline);
            int height = top + Math.max(lines.length - baseline, right.lines.length - right.baseline);
            require(height <= MAX_ROWS && width + right.width <= MAX_WIDTH);
            String[] result = new String[height];
            for (int y = 0; y < height; y++) {
                int leftRow = y - top + baseline, rightRow = y - top + right.baseline;
                result[y] = pad(leftRow >= 0 && leftRow < lines.length ? lines[leftRow] : "", width)
                        + (rightRow >= 0 && rightRow < right.lines.length ? right.lines[rightRow] : spaces(right.width));
            }
            return new Box(result, top);
        }
    }
    private static int width(String text) {
        int width = 0;
        for (int at = 0; at < text.length();) {
            int c = text.codePointAt(at); at += Character.charCount(c);
            int type = Character.getType(c);
            if (type == Character.NON_SPACING_MARK || type == Character.ENCLOSING_MARK) continue;
            width += c >= 0x2e80 && (c <= 0xa4cf || c >= 0xac00 && c <= 0xd7af
                    || c >= 0xf900 && c <= 0xfaff || c >= 0xff01 && c <= 0xff60 || c >= 0x1f300) ? 2 : 1;
        }
        return width;
    }
    private static String spaces(int count) { char[] text = new char[Math.max(0, count)]; Arrays.fill(text, ' '); return new String(text); }
    private static String pad(String text, int size) { return text + spaces(size - width(text)); }
    private static String center(String text, int size) {
        int gap = size - width(text); return spaces(gap / 2) + text + spaces(gap - gap / 2);
    }
    private static String grouped(String text) {
        return text.codePointCount(0, text.length()) == 1 || text.matches("[\\p{L}\\p{N}]+") ? text : "(" + text + ")";
    }
    private static Box fraction(Box numerator, Box denominator, boolean display) {
        if (!display) return Box.text(grouped(numerator.single()) + "/" + grouped(denominator.single()));
        int size = Math.max(numerator.width, denominator.width);
        String[] lines = new String[numerator.lines.length + denominator.lines.length + 1];
        for (int i = 0; i < numerator.lines.length; i++) lines[i] = center(numerator.lines[i], size);
        char[] rule = new char[size]; Arrays.fill(rule, '─'); lines[numerator.lines.length] = new String(rule);
        for (int i = 0; i < denominator.lines.length; i++) lines[numerator.lines.length + 1 + i] = center(denominator.lines[i], size);
        return new Box(lines, numerator.lines.length);
    }
    private static String script(String text, boolean upper) {
        String plain = upper ? "0123456789+-=()abcdefghijklmnoprstuvwxyz" : "0123456789+-=()aehijklmnoprstuvx";
        String mapped = upper ? "⁰¹²³⁴⁵⁶⁷⁸⁹⁺⁻⁼⁽⁾ᵃᵇᶜᵈᵉᶠᵍʰⁱʲᵏˡᵐⁿᵒᵖʳˢᵗᵘᵛʷˣʸᶻ" : "₀₁₂₃₄₅₆₇₈₉₊₋₌₍₎ₐₑₕᵢⱼₖₗₘₙₒₚᵣₛₜᵤᵥₓ";
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            int index = plain.indexOf(text.charAt(i));
            if (index < 0) return (upper ? "^(" : "_(") + text + ")";
            result.append(mapped.charAt(index));
        }
        return result.toString();
    }

    private static final class Parser {
        final String source; final boolean display; int pos, depth;
        final List<Integer> relations = new ArrayList<>();
        Parser(String source, boolean display) { this.source = source; this.display = display; }
        Box parse() { Box result = sequence(false); require(pos == source.length()); return result; }
        void whitespace() { while (pos < source.length() && Character.isWhitespace(source.charAt(pos))) pos++; }
        Box sequence(boolean cell) {
            require(++depth <= MAX_DEPTH); Box result = Box.text("");
            boolean root = display && depth == 1; int brackets = 0;
            while (pos < source.length() && source.charAt(pos) != '}') {
                if (cell && (source.charAt(pos) == '&' || source.startsWith("\\\\", pos) || source.startsWith("\\end{", pos))) break;
                char c = source.charAt(pos);
                if (Character.isWhitespace(c) || c == '~') {
                    pos++; while (pos < source.length() && Character.isWhitespace(source.charAt(pos))) pos++;
                    if (result.width > 0 && pos < source.length() && source.charAt(pos) != '}'
                            && !(cell && (source.charAt(pos) == '&' || source.startsWith("\\\\", pos) || source.startsWith("\\end{", pos)))) result = result.beside(Box.text(" "));
                } else if (c == '^' || c == '_') { pos++; result = result.beside(Box.text(script(argument().single(), c == '^'))); }
                else {
                    int start = pos; Box value = atom();
                    if (root) {
                        String raw = source.substring(start, pos);
                        if (brackets == 0 && start > 0 && (raw.equals("=") || raw.equals("≈") || raw.equals("≤") || raw.equals("≥")
                                || raw.equals("\\approx") || raw.equals("\\equiv") || raw.equals("\\le") || raw.equals("\\leq")
                                || raw.equals("\\ge") || raw.equals("\\geq"))) relations.add(start);
                        if (raw.equals("(") || raw.equals("[") || raw.equals("\\left(") || raw.equals("\\left[")) brackets++;
                        if (raw.equals(")") || raw.equals("]") || raw.equals("\\right)") || raw.equals("\\right]")) brackets = Math.max(0, brackets - 1);
                    }
                    result = result.beside(value);
                }
            }
            depth--; return result;
        }
        Box argument() {
            whitespace(); require(pos < source.length());
            if (source.charAt(pos) == '{') { pos++; Box value = sequence(false); require(pos < source.length() && source.charAt(pos++) == '}'); return value; }
            return atom();
        }
        String rawGroup() {
            whitespace(); require(pos < source.length() && source.charAt(pos++) == '{');
            int start = pos, level = 1;
            while (pos < source.length()) {
                char c = source.charAt(pos++);
                if (c == '\\') { if (pos < source.length()) pos++; continue; }
                if (c == '{') { require(++level <= MAX_DEPTH); }
                // Count closing braces separately; escaped braces above are literal text.
                if (c == '}' && --level == 0) return source.substring(start, pos - 1);
            }
            throw new InvalidFormula();
        }
        Box atom() {
            require(++depth <= MAX_DEPTH);
            try { return readAtom(); } finally { depth--; }
        }
        Box readAtom() {
            require(pos < source.length()); char c = source.charAt(pos++);
            if (c == '{') { Box value = sequence(false); require(pos < source.length() && source.charAt(pos++) == '}'); return value; }
            require(c != '}' && c != '^' && c != '_');
            if (c != '\\') {
                if (Character.isHighSurrogate(c)) { require(pos < source.length() && Character.isLowSurrogate(source.charAt(pos))); return Box.text("" + c + source.charAt(pos++)); }
                return Box.text(String.valueOf(c));
            }
            require(pos < source.length()); int start = pos;
            while (pos < source.length() && isLetter(source.charAt(pos))) pos++;
            if (start == pos) {
                char literal = source.charAt(pos++);
                if (literal == ',' || literal == ';' || literal == ':' || literal == ' ') return Box.text(" ");
                if (literal == '!') return Box.text("");
                require("{}%$#&_".indexOf(literal) >= 0); return Box.text(String.valueOf(literal));
            }
            String name = source.substring(start, pos), symbol = SYMBOLS.get(name);
            if (symbol != null) return Box.text(symbol);
            switch (name) {
                case "frac": case "dfrac": case "tfrac": {
                    Box a = argument(), b = argument(); return fraction(a, b, display && !name.equals("tfrac"));
                }
                case "sqrt": {
                    whitespace(); String root = "√";
                    if (pos < source.length() && source.charAt(pos) == '[') {
                        int end = source.indexOf(']', ++pos); require(end >= pos);
                        String index = source.substring(pos, end).trim(); require(index.matches("[A-Za-z0-9+−-]+")); pos = end + 1;
                        root = index.equals("2") ? "√" : index.equals("3") ? "∛" : index.equals("4") ? "∜" : script(index, true) + "√";
                    }
                    String radicand = argument().single();
                    return Box.text(root + (radicand.codePointCount(0, radicand.length()) == 1
                            || radicand.matches("[0-9]+") ? radicand : "(" + radicand + ")"));
                }
                case "text": case "textrm": case "textnormal": case "operatorname":
                    return Box.text(rawGroup().replace("\\{", "{").replace("\\}", "}").replace("\\%", "%").replace("\\$", "$").replace("\\_", "_").replace("~", " "));
                case "mathrm": case "mathbf": case "mathit": case "mathsf": case "mathtt": case "boldsymbol": return argument();
                case "mathbb": {
                    String value = argument().single(), from = "CHNPQRZ", to = "ℂℍℕℙℚℝℤ";
                    if (value.length() == 1 && from.indexOf(value) >= 0) return Box.text(String.valueOf(to.charAt(from.indexOf(value))));
                    return Box.text(value);
                }
                case "left": case "right": case "middle":
                    whitespace(); if (pos < source.length() && source.charAt(pos) == '.') { pos++; return Box.text(""); } return atom();
                case "quad": case "qquad": return Box.text(name.equals("quad") ? "  " : "    ");
                case "limits": case "nolimits": case "displaystyle": case "textstyle": return Box.text("");
                case "overline": case "bar": case "hat": case "widehat": case "vec": case "dot": case "ddot": {
                    String value = argument().single();
                    if (value.codePointCount(0, value.length()) != 1) return Box.text(name + "(" + value + ")");
                    String accent = name.equals("vec") ? "⃗" : name.equals("hat") || name.equals("widehat") ? "̂" : name.equals("dot") ? "̇" : name.equals("ddot") ? "̈" : "̅";
                    return Box.text(value + accent);
                }
                case "boxed": return Box.text("[" + argument().single() + "]");
                case "begin": return environment(rawGroup());
                default: throw new InvalidFormula();
            }
        }
        Box environment(String name) {
            require(Arrays.asList("matrix", "pmatrix", "bmatrix", "Bmatrix", "vmatrix", "Vmatrix", "smallmatrix", "array", "aligned", "align", "align*", "cases", "gathered").contains(name));
            if (name.equals("array")) { String columns = rawGroup(); require(columns.matches("[lcr| ]+")); }
            List<List<Box>> rows = new ArrayList<>(); List<Box> row = new ArrayList<>(); int count = 0;
            for (;;) {
                whitespace(); require(pos < source.length());
                if (source.startsWith("\\end{", pos)) {
                    pos += 4; require(rawGroup().equals(name)); if (!row.isEmpty()) rows.add(row); break;
                }
                require(++count <= 256); row.add(sequence(true));
                if (pos < source.length() && source.charAt(pos) == '&') { pos++; continue; }
                if (source.startsWith("\\\\", pos)) { pos += 2; rows.add(row); row = new ArrayList<>(); }
                else require(source.startsWith("\\end{", pos));
            }
            require(!rows.isEmpty() && rows.size() <= MAX_ROWS);
            int columns = 0; for (List<Box> cells : rows) columns = Math.max(columns, cells.size());
            int[] widths = new int[columns];
            for (List<Box> cells : rows) for (int c = 0; c < cells.size(); c++) widths[c] = Math.max(widths[c], cells.get(c).width);
            List<String> lines = new ArrayList<>();
            for (List<Box> cells : rows) {
                int above = 0, below = 1;
                for (Box cell : cells) { above = Math.max(above, cell.baseline); below = Math.max(below, cell.lines.length - cell.baseline); }
                for (int y = -above; y < below; y++) {
                    StringBuilder line = new StringBuilder();
                    for (int c = 0; c < columns; c++) {
                        if (c > 0) line.append("  ");
                        Box cell = c < cells.size() ? cells.get(c) : Box.text(""); int n = y + cell.baseline;
                        String value = n >= 0 && n < cell.lines.length ? cell.lines[n] : "";
                        line.append(name.startsWith("align") && (c & 1) == 0 ? spaces(widths[c] - width(value)) + value : pad(value, widths[c]));
                    }
                    lines.add(line.toString()); require(lines.size() <= MAX_ROWS);
                }
            }
            for (int y = 0; y < lines.size(); y++) {
                boolean first = y == 0, last = y == lines.size() - 1, single = lines.size() == 1;
                String left = "", right = "";
                if (name.equals("bmatrix")) { left = single ? "[" : first ? "⎡" : last ? "⎣" : "⎢"; right = single ? "]" : first ? "⎤" : last ? "⎦" : "⎥"; }
                if (name.equals("pmatrix")) { left = single ? "(" : first ? "⎛" : last ? "⎝" : "⎜"; right = single ? ")" : first ? "⎞" : last ? "⎠" : "⎟"; }
                if (name.equals("cases") || name.equals("Bmatrix")) { left = single ? "{" : first ? "⎧" : last ? "⎩" : "⎨"; if (name.equals("Bmatrix")) right = single ? "}" : first ? "⎫" : last ? "⎭" : "⎬"; }
                if (name.equals("vmatrix")) { left = "│"; right = "│"; }
                if (name.equals("Vmatrix")) { left = "║"; right = "║"; }
                lines.set(y, left + (left.isEmpty() ? "" : " ") + lines.get(y) + (right.isEmpty() ? "" : " ") + right);
            }
            return new Box(lines.toArray(new String[0]), (lines.size() - 1) / 2);
        }
        boolean isLetter(char c) { return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z'; }
    }
}
