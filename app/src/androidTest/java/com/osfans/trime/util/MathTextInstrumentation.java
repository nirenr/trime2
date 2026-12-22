/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.util;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Bundle;
import android.text.Spanned;
import android.text.Layout;
import android.text.style.ReplacementSpan;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.widget.EditText;
import java.io.File;
import java.io.FileOutputStream;
import io.noties.markwon.Markwon;

/** Real CommonMark, Editable and preview/commit checks without network requests or IME changes. */
public final class MathTextInstrumentation extends Instrumentation {
    private int checks;
    private void check(boolean value, String message) { checks++; if (!value) throw new AssertionError(message); }
    private void layout(AiResponseView view, int width) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2200, View.MeasureSpec.AT_MOST));
        view.layout(0, 0, width, view.getMeasuredHeight());
    }
    private void formulaRowsDoNotWrap(EditText editor) {
        Spanned text = editor.getText(); Layout layout = editor.getLayout();
        check(layout != null, "real Android editor layout exists");
        MathMarkdown.FormulaSpan[] spans = text.getSpans(0, text.length(), MathMarkdown.FormulaSpan.class);
        check(spans.length > 0, "formulas remain tracked and editable after fitting");
        for (MathMarkdown.FormulaSpan span : spans) {
            int start = text.getSpanStart(span), end = text.getSpanEnd(span);
            for (int offset = start; offset < end; offset++) {
                if (offset > start && text.charAt(offset - 1) != '\n')
                    check(layout.getLineForOffset(offset) == layout.getLineForOffset(offset - 1), "formula row must not soft-wrap at offset " + offset);
            }
        }
        check(text.getSpans(0, text.length(), ReplacementSpan.class).length == 0, "fitting retains selectable real Unicode, no formula image or replacement span");
    }
    private void verify() throws Exception {
        Context context = new ContextThemeWrapper(getTargetContext(), android.R.style.Theme_Material_Light);
        Markwon renderer = Markwon.create(context);
        Spanned text = MathMarkdown.render(renderer, "**数学**：\\(\\alpha+\\beta\\le x^2\\)\n\n代码：`$x_1$`\n\n\\[\\frac{a+b}{c+d}\\]");
        check(text.toString().contains("α+β≤ x²"), "Markdown does not consume math delimiters, commands or scripts");
        check(text.toString().contains("$x_1$"), "inline code remains literal");
        boolean bold = false;
        for (Object span : text.getSpans(0,text.length(),Object.class)) if (span.getClass().getSimpleName().equals("StrongEmphasisSpan")) bold = true;
        check(bold, "ordinary bold Markdown still renders");
        check(text.toString().contains("a+b\n───\nc+d"), "Markdown preserves fraction line breaks and alignment");
        check(text.getSpans(0,text.length(),MathMarkdown.FormulaSpan.class).length > 0, "multiline formulas have monospace styling");
        check(!text.toString().contains("TRIMEMATH"), "no internal formula markers leak into editable text");
        check(MathMarkdown.render(renderer,"$$x_1*a_2$$").toString().equals("x₁*a₂"), "formula underscore and asterisk are protected from Markdown");
        check(MathMarkdown.render(renderer,"\\[\\unknown{a_b}\\]").toString().equals("\\[\\unknown{a_b}\\]"), "unsupported TeX retains exact source after Markdown");
        check(MathMarkdown.render(renderer,"```tex\n\\[x^2\\]\n```").toString().contains("\\[x^2\\]"), "fenced code retains formula syntax");
        check(MathMarkdown.render(renderer,"结果\\[x^2\\]结束").toString().equals("结果\nx²\n结束"), "display math separates surrounding prose");
        String sumSource = "1. **说明**\n2. **数学**：\n    * 第1天：$2^0 = 1$\n    * 第2天：$2^1 = 2$\n    * 第3天：$2^2 = 4$\n    * 第n天：$2^{n-1}$\n\n"
                + "    一年按365天计算，总数量为等比数列求和：\n"
                + "    $$ S_{365} = \\frac{1 \\times (2^{365} - 1)}{2 - 1} = 2^{365} - 1 $$\n\n"
                + "    $2^{365}$ 约 $7.5 \\times 10^{109}$，人口约 $8 \\times 10^9$。";
        String sumText = MathMarkdown.render(renderer, sumSource).toString();
        check(sumText.contains("2ⁿ⁻¹") && sumText.contains("S₃₆₅") && sumText.contains("10¹⁰⁹")
                && sumText.contains("─") && !sumText.contains("$") && !sumText.contains("\\frac"), "reported indented list, display fraction and exponents all convert");
        check(MathMarkdown.render(renderer, "    $x^2$\n    \\frac{1}{2}\n\n$y^2$").toString()
                .contains("$x^2$\n\\frac{1}{2}"), "genuine indented code preserves dollar delimiters and TeX commands");
        check(MathMarkdown.render(renderer, "1. item\n\n        $$x^2$$\n\n    $y^2$").toString()
                .contains("$$x^2$$"), "extra-indented code within a list remains literal");
        String nestedFence = MathMarkdown.render(renderer, "1. item\n\n    ```tex\n    $x^2$\n    ```\n\n    $y^2$").toString();
        check(nestedFence.contains("$x^2$") && nestedFence.contains("y²"), "nested fenced code stays literal while adjacent list math converts: " + nestedFence);
        String quoted = MathMarkdown.render(renderer, "> 1. math\n>\n>    $x^2$\n>\n>        $y^2$").toString();
        check(quoted.contains("x²") && quoted.contains("$y^2$"), "quoted list indentation uses CommonMark code boundaries");
        AiResponseView view = new AiResponseView(context);
        EditText editor = (EditText)view.getChildAt(0);
        String source = "**公式**：\\(x^2\\)";
        view.setResponse(source);
        check(view.getCommitText().equals(editor.getText().toString()) && view.getCommitText().contains("x²"), "visible characters exactly match commit text");
        editor.getText().append("，用户修改"); String edited = view.getCommitText();
        view.finishResponse();
        check(view.getCommitText().equals(edited), "repeated completion callback does not discard user edits");
        view.setResponse("1. first\n2. second $x^2$");
        Spanned ordered = editor.getText(); boolean list = false;
        for (Object span : ordered.getSpans(0,ordered.length(),Object.class)) if (span.getClass().getSimpleName().equals("OrderedListItemSpan")) list = true;
        check(list && view.getCommitText().contains("second x²"), "existing ordered-list spans and math coexist in the editor");
        view.setResponse(""); view.appendResponse("分段 \\("); view.appendResponse("\\alpha+x^"); view.appendResponse("2\\)"); view.finishResponse();
        check(view.getCommitText().equals("分段 α+x²"), "stream boundaries inside TeX do not corrupt the final conversion");
        check(AiResponseView.plainText(source).equals("公式：x²"), "direct full-response commit matches preview conversion");
        view.setResponse(sumSource);
        check(view.getCommitText().equals(sumText), "reported list preview and committed text use the same converted formulas");
        view.setResponse("");
        for (int offset = 0; offset < sumSource.length(); offset += 7) view.appendResponse(sumSource.substring(offset, Math.min(sumSource.length(), offset + 7)));
        view.finishResponse();
        check(view.getCommitText().equals(sumText), "streamed reported list has the same final conversion as a complete response");
        String chained = "$$S_n = \\frac{a_1(1-q^n)}{1-q} = \\frac{1 \\times (1-2^n)}{1-2} = 2^n - 1$$";
        String prose = "这是一段保留普通字号、随窗口宽度正常折行的正文。";
        editor.setTextSize(20);
        view.setResponse("1. **公式**\n\n    " + chained + "\n\n    " + prose + prose);
        layout(view, 600);
        formulaRowsDoNotWrap(editor);
        int proseAt = editor.getText().toString().indexOf(prose);
        check(proseAt >= 0 && editor.getLayout().getLineForOffset(proseAt + prose.length() * 2 - 1)
                > editor.getLayout().getLineForOffset(proseAt), "ordinary prose still wraps at the available editor width");
        check(view.getCommitText().contains("\n\n"), "narrow equation uses explicit relation breaks");
        check(view.getCommitText().equals(editor.getText().toString()), "fitted preview still commits exactly the visible characters");
        String narrow = view.getCommitText();
        layout(view, 1100);
        formulaRowsDoNotWrap(editor);
        layout(view, 400);
        formulaRowsDoNotWrap(editor);
        editor.setTextSize(28);
        float normalSize = editor.getTextSize();
        layout(view, 400);
        formulaRowsDoNotWrap(editor);
        check(editor.getTextSize() == normalSize, "formula fitting never reduces the editor's ordinary text size");
        layout(view, 450);
        formulaRowsDoNotWrap(editor);
        MathMarkdown.FormulaSpan formula = editor.getText().getSpans(0, editor.length(), MathMarkdown.FormulaSpan.class)[0];
        int from = editor.getText().getSpanStart(formula), to = editor.getText().getSpanEnd(formula);
        int letter = editor.getText().toString().indexOf('q', from);
        check(letter >= from && letter < to, "editable formula contains the expected variable");
        editor.getText().replace(letter, letter + 1, "z");
        String modified = view.getCommitText();
        layout(view, 1000);
        check(view.getCommitText().equals(modified), "resizing never regenerates a formula over the user's mathematical edits");
        formulaRowsDoNotWrap(editor);
        view.setSourceMode(true);
        check(view.getCommitText().equals(modified), "source mode retains the user's mathematical preview edits");
        view.setSourceMode(false); layout(view, 1000);
        check(view.getCommitText().equals(modified), "source round trip preserves edited multi-line formula text");
        formulaRowsDoNotWrap(editor);
        view.setResponse("$$A=\\begin{bmatrix}123456789&987654321&123456789\\\\11&22&33\\end{bmatrix}$$\n\n" + prose);
        layout(view, 400);
        formulaRowsDoNotWrap(editor);
        check(editor.getText().getSpans(0, editor.length(), MathMarkdown.FormulaSpan.class)[0].scale < 1f,
                "indivisible wide matrix is fitted as a complete block");
        String matrixSource = view.getRequestText();
        view.setSourceMode(true); layout(view, 400);
        check(view.getCommitText().equals(matrixSource)
                        && editor.getText().getSpans(0, editor.length(), MathMarkdown.FormulaSpan.class).length == 0,
                "source mode has literal matrix syntax and no preview sizing spans");
        layout(view, 1000);
        check(view.getCommitText().equals(matrixSource), "source resize preserves matrix syntax");
        view.setSourceMode(false); layout(view, 400); formulaRowsDoNotWrap(editor);
        view.setTextColor(Color.BLACK);
        view.setResponse("**公式折行修复预览**\n\n1. **等比数列**\n\n    " + chained
                + "\n\n2. **计算结果**\n\n    $$S_{365}=2^{365}-1$$\n\n" + prose + prose);
        editor.setMaxLines(32);
        editor.setTextSize(20);
        view.setBackgroundColor(Color.WHITE); view.setPadding(24, 24, 24, 24);
        view.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY));
        view.layout(0,0,1080,1600);
        formulaRowsDoNotWrap(editor);
        Bitmap bitmap = Bitmap.createBitmap(1080,1600,Bitmap.Config.ARGB_8888);
        try (FileOutputStream output = new FileOutputStream(new File(getTargetContext().getExternalFilesDir(null),"math-text-preview.png"))) {
            view.draw(new Canvas(bitmap)); bitmap.compress(Bitmap.CompressFormat.PNG,100,output);
        } finally { bitmap.recycle(); }
    }
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }
    @Override public void onStart() {
        Bundle result = new Bundle(); Throwable[] failure = {null};
        runOnMainSync(() -> { try { verify(); } catch (Throwable e) { failure[0] = e; } });
        if (failure[0] == null) {
            result.putString("stream", "PASS " + checks + " Android Markdown math, editable preview and commit checks\n");
            finish(Activity.RESULT_OK, result);
        } else {
            result.putString("stream", "FAILED after " + checks + ": " + android.util.Log.getStackTraceString(failure[0]));
            finish(Activity.RESULT_CANCELED, result);
        }
    }
}
