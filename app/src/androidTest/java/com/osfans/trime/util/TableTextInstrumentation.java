/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.util;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Bundle;
import android.text.Layout;
import android.text.Spanned;
import android.text.style.ReplacementSpan;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.widget.EditText;
import java.io.File;
import java.io.FileOutputStream;
import io.noties.markwon.Markwon;

/** Real Android width, grid alignment, cell math and editable-text checks. */
public final class TableTextInstrumentation extends Instrumentation {
    private int checks;
    private void check(boolean value, String message) { checks++; if (!value) throw new AssertionError(message); }
    private void layout(AiResponseView view, int width) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.AT_MOST));
        view.layout(0, 0, width, view.getMeasuredHeight());
    }
    private void grid(EditText editor) {
        Spanned text = editor.getText(); Layout layout = editor.getLayout();
        MathMarkdown.TableSpan[] tables = text.getSpans(0, text.length(), MathMarkdown.TableSpan.class);
        check(tables.length > 0, "real character tables retain layout metadata");
        check(text.getSpans(0, text.length(), ReplacementSpan.class).length == 0, "character grid uses actual text, not a replacement image");
        for (MathMarkdown.TableSpan table : tables) {
            int start = text.getSpanStart(table), end = text.getSpanEnd(table);
            float right = Float.NaN;
            for (int at = start; at < end; at++) {
                if (at > start && text.charAt(at - 1) != '\n')
                    check(layout.getLineForOffset(at) == layout.getLineForOffset(at - 1), "table row must never soft-wrap: "
                            + diagnostics(editor, table, at) + "\n" + text.subSequence(start, end));
                if (text.charAt(at) == '\n' && at > start) {
                    float x = layout.getPrimaryHorizontal(at);
                    if (Float.isNaN(right)) right = x;
                    else check(Math.abs(x - right) < 2.5f, "CJK, emoji, math and borders share the same right edge: " + right + " / " + x
                            + " row=" + text.subSequence(layout.getLineStart(layout.getLineForOffset(at)), at));
                }
            }
        }
    }
    private String diagnostics(EditText editor, MathMarkdown.TableSpan table, int at) {
        Spanned text = editor.getText(); Layout layout = editor.getLayout();
        int line = layout.getLineForOffset(at), start = text.getSpanStart(table), end = text.getSpanEnd(table);
        StringBuilder message = new StringBuilder("width=" + layout.getWidth() + " size=" + editor.getTextSize()
                + " unit=" + table.unit + " line=" + line + " left=" + layout.getLineLeft(line) + " right=" + layout.getLineRight(line)
                + " paragraph=" + layout.getParagraphLeft(line) + "/" + layout.getParagraphRight(line) + " offset=" + at);
        for (android.text.style.LeadingMarginSpan margin : text.getSpans(start, end, android.text.style.LeadingMarginSpan.class))
            message.append(" margin=").append(margin.getClass().getSimpleName()).append(':').append(margin.getLeadingMargin(true)).append('/').append(margin.getLeadingMargin(false));
        return message.toString();
    }
    private void verify() throws Exception {
        Context context = new ContextThemeWrapper(getTargetContext(), android.R.style.Theme_Material_Light);
        Markwon renderer = Markwon.create(context);
        String source = "| 项目 | 公式 / 数值 | 说明 |\n| :--- | :---: | ---: |\n"
                + "| 平方 | $x^2$ | 中文 English |\n| 温度 | $\\alpha+\\beta$ | a\\|b |\n| 链接 | [Rime](https://rime.im) | **粗体文字** |\n"
                + "| 表情 | 👩‍💻🇨🇳 | 多行<br>文字 |";
        Spanned rendered = MathMarkdown.render(renderer, source);
        check(rendered.toString().startsWith("┌") && rendered.toString().endsWith("┘"), "Markdown pipe table becomes a Unicode border grid");
        check(rendered.toString().contains("x²") && rendered.toString().contains("α+β"), "inline math converts within cells");
        check(rendered.toString().contains("Rime") && rendered.toString().contains("粗体文字") && !rendered.toString().contains("**"), "cell formatting and links keep their readable text");
        check(rendered.toString().contains("a|b") && rendered.toString().contains("👩‍💻🇨🇳"), "escaped pipe and emoji remain complete");
        check(!rendered.toString().contains("TRIMETABLE") && !rendered.toString().contains("TRIMEMATH"), "no internal placeholders reach editable text");
        String fenced = "```markdown\n| A | B |\n| --- | --- |\n| 1 | 2 |\n```";
        check(MathMarkdown.render(renderer, fenced).toString().contains("| --- | --- |"), "fenced Markdown table examples remain source code");
        String indented = "    | A | B |\n    | --- | --- |\n    | $x^2$ | 2 |";
        check(MathMarkdown.render(renderer, indented).toString().contains("| $x^2$ | 2 |"), "genuine indented table code keeps math source intact");
        AiResponseView view = new AiResponseView(context); EditText editor = (EditText) view.getChildAt(0);
        check(view.getChildCount() == 1 && editor.isEnabled(), "preview contains only the editable result; source editing is in More");
        editor.setMaxLines(80); editor.setTextSize(16);
        view.setResponse(source); layout(view, 1080); grid(editor);
        check(view.getCommitText().equals(editor.getText().toString()) && view.getRequestText().equals(source), "commit uses the visible grid while AI history and source editor retain original Markdown");
        String originalGrid = view.getCommitText();
        view.setSourceMode(true); layout(view, 360);
        check(view.getCommitText().equals(source)
                        && editor.getText().getSpans(0, editor.length(), MathMarkdown.TableSpan.class).length == 0,
                "source mode restores Markdown tables without preview-only grid spans");
        view.setSourceMode(false); layout(view, 1080); grid(editor);
        check(view.getCommitText().equals(originalGrid) && view.getRequestText().equals(source),
                "table source round trip preserves both the formatted grid and original Markdown");
        String wide = view.getCommitText(); layout(view, 600); grid(editor);
        check(view.getCommitText().equals(wide), "narrow windows keep the table's rows and column widths unchanged");
        layout(view, 360); grid(editor);
        check(editor.isHorizontalScrollBarEnabled() && editor.getLayout().getWidth() > editor.getWidth(), "wide tables have a horizontal scrollable layout");
        editor.scrollTo(120, 0);
        check(editor.getScrollX() > 0 && view.getCommitText().equals(wide), "horizontal scrolling does not change committed text");
        editor.scrollTo(0, 0);
        editor.setTextSize(25); layout(view, 360); grid(editor);
        layout(view, 1080); grid(editor);
        view.setResponse("1. **表格**\n\n" + source.replaceAll("(?m)^", "    ") + "\n\n普通正文仍保留全部内容。");
        layout(view, 600); grid(editor);
        check(view.getCommitText().contains("普通正文"), "list-contained table leaves following prose intact");
        String quote = "> " + source.replace("\n", "\n> ");
        view.setResponse(quote); layout(view, 600); grid(editor);
        check(view.getCommitText().contains("x²"), "blockquote table and inline math coexist");
        view.setResponse(source); layout(view, 800);
        int index = editor.getText().toString().indexOf("平方");
        check(index >= 0, "table cell is directly editable");
        editor.getText().replace(index, index + 2, "立方");
        String edited = view.getCommitText(); layout(view, 450); grid(editor);
        check(view.getCommitText().equals(edited) && view.getRequestText().equals(edited), "resizing preserves cell edits, which are included in subsequent AI prompts");
        view.setResponse("");
        for (int at = 0; at < source.length(); at += 5) view.appendResponse(source.substring(at, Math.min(at + 5, source.length())));
        view.finishResponse(); layout(view, 800); grid(editor);
        check(view.getRequestText().equals(source), "table split across streamed chunks restores its Markdown source");
        String prose = "没有表格的回答会恢复自动折行，避免影响平时阅读。";
        view.setResponse(prose + prose + prose); layout(view, 360);
        check(!editor.isHorizontalScrollBarEnabled() && editor.getScrollX() == 0 && editor.getLineCount() > 1,
                "a response without tables restores normal wrapping and resets horizontal scroll");
        view.setResponse(fenced); layout(view, 360);
        check(!editor.isHorizontalScrollBarEnabled(), "table examples inside code do not change the response's wrapping mode");
        view.setResponse(source + "\n\n$$f(x)=\\frac{x+1}{x-1}$$"); layout(view, 360); grid(editor);
        check(view.getCommitText().contains("x+1") && view.getCommitText().contains("x-1"), "tables and display formulas coexist in a scrollable response");
        view.setResponse("**Markdown 字符表格**\n\n" + source + "\n\n这些边框、文字与公式都可以复制、编辑和上屏。");
        editor.setTextSize(15); view.setBackgroundColor(Color.WHITE); editor.setTextColor(Color.BLACK); view.setPadding(24,24,24,24);
        view.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY));
        view.layout(0,0,1080,1600); grid(editor);
        Bitmap bitmap = Bitmap.createBitmap(1080,1600,Bitmap.Config.ARGB_8888);
        try (FileOutputStream output = new FileOutputStream(new File(getTargetContext().getExternalFilesDir(null),"table-text-preview.png"))) {
            view.draw(new Canvas(bitmap)); bitmap.compress(Bitmap.CompressFormat.PNG,100,output);
        } finally { bitmap.recycle(); }
    }
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }
    @Override public void onStart() {
        Bundle result = new Bundle(); Throwable[] failure = {null};
        runOnMainSync(() -> { try { verify(); } catch (Throwable e) { failure[0] = e; } });
        if (failure[0] == null) { result.putString("stream", "PASS " + checks + " Android table grid, horizontal scrolling, math cells and editable commit checks\n"); finish(Activity.RESULT_OK,result); }
        else { result.putString("stream", "FAILED after " + checks + ": " + android.util.Log.getStackTraceString(failure[0])); finish(Activity.RESULT_CANCELED,result); }
    }
}
