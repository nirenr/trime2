/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.util;

import java.util.Random;

public final class MathTextRegression {
    private static int checks;
    private static void check(boolean condition, String message) { checks++; if (!condition) throw new AssertionError(message); }
    private static String text(String input) { return MathText.prepare(input).plainText(); }
    private static void equal(String input, String expected) {
        String actual = text(input); check(actual.equals(expected), input + "\nexpected: " + expected + "\nactual: " + actual);
    }
    public static void main(String[] args) {
        equal("\\(\\alpha + \\beta \\leq \\pi\\)", "α + β ≤ π");
        equal("Greek: $\\Gamma+\\Omega$", "Greek: Γ+Ω");
        equal("$a\\times b\\neq0$", "a× b≠0");
        equal("$x^2+y^2=z^2$", "x²+y²=z²");
        equal("$a_{n+1}$", "aₙ₊₁");
        equal("$x^{n+1}$", "xⁿ⁺¹");
        equal("$x^{ABC}$", "x^(ABC)");
        equal("$x_{qz}$", "x_(qz)");
        equal("$\\frac{a+b}{c+d}$", "(a+b)/(c+d)");
        equal("$\\frac12$", "1/2");
        equal("$\\frac{1}{\\frac{a}{b}}$", "1/(a/b)");
        equal("$\\sqrt{x+1}$", "√(x+1)");
        equal("$\\sqrt{x^2}$", "√(x²)");
        equal("$\\sqrt[2]{16}$", "√16");
        equal("$\\sqrt[3]{x}$", "∛x");
        equal("$\\sqrt[4]{x}$", "∜x");
        equal("$\\sqrt[n+1]{a+b}$", "ⁿ⁺¹√(a+b)");
        equal("$\\int_0^1 f(x)\\,dx$", "∫₀¹ f(x) dx");
        equal("$\\sum_{i=1}^{n} i$", "∑ᵢ₌₁ⁿ i");
        equal("$\\forall x\\in\\mathbb{R}$", "∀ x∈ℝ");
        equal("$\\left\\{x\\mid x\\ge0\\right\\}$", "{x∣ x≥0}");
        equal("$\\bar{x}+\\vec{v}+\\hat{y}$", "x̅+v⃗+ŷ");
        equal("$\\overline{AB}$", "overline(AB)");
        equal("$\\text{中文说明：}x^2$", "中文说明：x²");
        equal("$\\text{集合 \\{a,b\\}}$", "集合 {a,b}");
        equal("$\\text{cost \\$5}$", "cost $5");
        equal("$\\operatorname{rank}(A)$", "rank(A)");
        equal("$\\sin x+\\cos y$", "sin x+cos y");
        equal("$\\unknown{x}$", "$\\unknown{x}$");
        equal("\\[\\frac{a}{b}\\]", "a\n─\nb");
        equal("$$x=\\frac{a+b}{c+d}$$", "  a+b\nx=───\n  c+d");
        equal("$$\\frac{1}{\\frac{a}{b}}$$", "1\n─\na\n─\nb");
        equal("$$\\tfrac{a+b}{c}$$", "(a+b)/c");
        equal("\\[\\begin{bmatrix}1&22\\\\333&4\\end{bmatrix}\\]", "⎡ 1    22 ⎤\n⎣ 333  4  ⎦");
        equal("$$\\begin{pmatrix}a&b\\\\c&d\\end{pmatrix}$$", "⎛ a  b ⎞\n⎝ c  d ⎠");
        equal("$$\\begin{vmatrix}a&b\\\\c&d\\end{vmatrix}$$", "│ a  b │\n│ c  d │");
        equal("$$\\begin{matrix}1\\\\2\\\\\\end{matrix}$$", "1\n2");
        equal("$$\\begin{aligned}x&=1\\\\long&=2\\end{aligned}$$", "   x  =1\nlong  =2");
        check(text("$$\\begin{cases}x^2&x\\ge0\\\\-x&x<0\\end{cases}$$").contains("⎧ x²  x≥0"), "cases preserve conditions and rows");
        check(text("$$\\begin{bmatrix}\\frac{1}{2}&x\\\\3&4\\end{bmatrix}$$").contains("─"), "stacked fractions in matrix cells");
        equal("`$x^2$` and $y^2$", "`$x^2$` and y²");
        equal("``\\(x^2\\)``", "``\\(x^2\\)``");
        equal("```tex\n\\[x^2\\]\n```\n$x^2$", "```tex\n\\[x^2\\]\n```\nx²");
        equal("~~~\n$x^2$\n~~~\n$y^2$", "~~~\n$x^2$\n~~~\ny²");
        equal("```\n$x^2$", "```\n$x^2$");
        equal("    $x^2$\n$x^2$", "    $x^2$\nx²");
        String indentedMath = "2. **数学**：\n    * 第1天：$2^0 = 1$\n    * 第n天：$2^{n-1}$\n\n"
                + "    一年按365天计算：\n    $$ S_{365} = \\frac{1 \\times (2^{365} - 1)}{2 - 1} = 2^{365} - 1 $$\n\n"
                + "    约 $7.5 \\times 10^{109}$，$8 \\times 10^9$。";
        MathText.Document indented = MathText.prepareMarkdown(indentedMath);
        check(indented.formulas.size() == 5, "Markdown preparation must not skip formulas indented inside lists");
        String indentedOutput = indented.plainText();
        check(!indentedOutput.contains("$") && !indentedOutput.contains("\\frac")
                && indentedOutput.contains("2ⁿ⁻¹") && indentedOutput.contains("S₃₆₅")
                && indentedOutput.contains("10¹⁰⁹") && indentedOutput.contains("─"), "reported geometric-sum formulas convert before Markdown");
        check(indented.formulas.get(2).source.startsWith("$$ S_{365}"), "exact original formula is retained for Markdown code blocks");
        MathText.Formula chain = MathText.prepare("$$S_n = \\frac{a_1(1-q^n)}{1-q} = \\frac{1 \\times (1-2^n)}{1-2} = 2^n - 1$$").formulas.get(0);
        String narrowChain = MathText.reflow(chain, line -> line.length(), 24);
        check(narrowChain.contains("\n\n"), "long equations break at whole top-level relations: " + narrowChain);
        for (String line : narrowChain.split("\n", -1)) check(line.length() <= 24, "fraction rows stay within the chosen character width: " + line);
        String compactChain = narrowChain.replaceAll("\\s", "");
        check(compactChain.contains("a₁(1-qⁿ)") && compactChain.contains("1×(1-2ⁿ)")
                && compactChain.contains("1-q") && compactChain.contains("1-2") && compactChain.contains("=2ⁿ-1"),
                "reflow preserves both numerators, denominators and the final result: " + narrowChain);
        check(MathText.reflow(chain, line -> line.length(), 1000).equals(chain.text), "widening restores the original full equation");
        MathText.Formula nestedRelation = MathText.prepare("$$x=\\frac{a=b}{c}=(d=e)$$").formulas.get(0);
        String nestedReflow = MathText.reflow(nestedRelation, line -> line.length(), 7);
        check(nestedReflow.contains("a=b") && nestedReflow.contains("(d=e)"), "relations within a fraction or brackets cannot become a wrap boundary");
        MathText.Formula matrix = MathText.prepare("$$\\begin{bmatrix}1&22&333\\\\4444&5&6\\end{bmatrix}$$").formulas.get(0);
        check(MathText.reflow(matrix, line -> line.length(), 5).equals(matrix.text), "an indivisible matrix retains its row structure for font fitting");
        equal("\\$100 and \\$200", "\\$100 and \\$200");
        equal("Prices $100 and $200", "Prices $100 and $200");
        equal("$ x $", "$ x $");
        equal("$x\ny$", "$x\ny$");
        equal("\\(x+\ny\\)", "x+ y");
        equal("\\\\(x^2\\\\)", "\\\\(x^2\\\\)");
        for (String raw : new String[]{"$\\frac{1}{$", "$x^$", "$x_{2$", "$\\sqrt[2{x}$", "$$\\begin{matrix}a\\end{cases}$$", "$x}$", "$\\color{red}{x}$", "$$\\begin{array}{??}x\\end{array}$$"}) equal(raw, raw);
        String deep = "$" + "{".repeat(80) + "x" + "}".repeat(80) + "$"; equal(deep, deep);
        String unbraced = "$" + "\\frac".repeat(100) + "x" + "1".repeat(100) + "$"; equal(unbraced, unbraced);
        String wide = "$$" + "x".repeat(300) + "$$"; equal(wide, wide);
        String huge = "$" + "x".repeat(10000) + "$"; equal(huge, huge);
        MathText.Document document = MathText.prepare("**公式** $x^2$ 和 $x^2$，代码 `$x^2$`");
        check(document.formulas.size() == 2, "formulas have distinct protected markers and code remains excluded");
        equal("已有\ue000TRIMEMATH0\ue001 $x^2$", "已有\ue000TRIMEMATH0\ue001 x²");
        equal(null, ""); equal("", "");
        Random random = new Random(20261218);
        String alphabet = "abc\\{}[]_^$&0123~ \n";
        for (int n = 0; n < 3000; n++) {
            StringBuilder input = new StringBuilder("$$");
            for (int k = 0; k < 80; k++) input.append(alphabet.charAt(random.nextInt(alphabet.length())));
            input.append("$$"); check(text(input.toString()) != null, "malformed model output must never throw");
        }
        System.out.println("PASS " + checks + " math text conversion, alignment, code protection, fallback and malformed-input checks");
    }
}
