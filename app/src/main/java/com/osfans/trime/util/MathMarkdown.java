/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.util;

import android.graphics.Typeface;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.LeadingMarginSpan;
import android.text.style.MetricAffectingSpan;

import io.noties.markwon.Markwon;
import io.noties.markwon.core.spans.CodeBlockSpan;
import io.noties.markwon.core.spans.CodeSpan;

/** Markdown styling plus editable math text. Formula text is restored after Markdown parsing. */
public final class MathMarkdown {
    private MathMarkdown() {}

    public static Spanned render(Markwon markwon, String source) {
        MathText.Document document = MathText.prepareMarkdown(source);
        TableText.Document tables = TableText.prepare(document.markdown);
        SpannableStringBuilder result = new SpannableStringBuilder(markwon.toMarkdown(tables.markdown));
        for (TableText.Table original : tables.tables) {
            int at = result.toString().indexOf(original.token);
            if (at < 0) continue;
            int end = at + original.token.length();
            boolean code = isCode(result, at, end);
            TableText.Table table = code ? original : original.cells(cell -> {
                for (MathText.Formula formula : document.formulas) cell = cell.replace(formula.token, formula.source);
                StringBuilder text = new StringBuilder();
                boolean first = true;
                for (String line : cell.split("\n", -1)) {
                    if (!first) text.append('\n'); first = false;
                    MathText.Document math = MathText.prepareMarkdown(line);
                    SpannableStringBuilder content = new SpannableStringBuilder(markwon.toMarkdown(math.markdown));
                    restoreFormulas(content, math); text.append(content);
                }
                return text.toString().replace('\t', ' ');
            });
            String grid = code ? null : table.render();
            String text = grid == null ? table.source : grid;
            String before = !code && at > 0 && result.charAt(at - 1) != '\n' ? "\n" : "";
            String after = !code && end < result.length() && result.charAt(end) != '\n' ? "\n" : "";
            result.replace(at, end, before + text + after); at += before.length();
            if (grid != null) result.setSpan(new TableSpan(text, 0), at, at + text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        restoreFormulas(result, document);
        return result;
    }

    private static boolean isCode(Spanned text, int start, int end) {
        return text.getSpans(start, end, CodeBlockSpan.class).length > 0 || text.getSpans(start, end, CodeSpan.class).length > 0;
    }

    private static void restoreFormulas(SpannableStringBuilder result, MathText.Document document) {
        for (MathText.Formula formula : document.formulas) {
            int at;
            while ((at = result.toString().indexOf(formula.token)) >= 0) {
                int end = at + formula.token.length();
                // Indentation alone cannot distinguish code from nested list content.
                boolean code = isCode(result, at, end);
                String text = code ? formula.source : formula.text;
                boolean block = !code && (formula.block || text.indexOf('\n') >= 0);
                String before = block && at > 0 && result.charAt(at - 1) != '\n' ? "\n" : "";
                String after = block && end < result.length() && result.charAt(end) != '\n' ? "\n" : "";
                result.replace(at, end, before + text + after);
                at += before.length();
                if (block && !formula.text.equals(formula.source)) {
                    result.setSpan(new FormulaSpan(formula, 1f, false), at, at + text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            }
        }
    }

    /** Real text with a font adjustment only; selection, editing and commit see every character. */
    static final class FormulaSpan extends MetricAffectingSpan {
        final MathText.Formula formula;
        final float scale;
        boolean edited;
        FormulaSpan(MathText.Formula formula, float scale, boolean edited) {
            this.formula = formula; this.scale = scale; this.edited = edited;
        }
        @Override public void updateMeasureState(TextPaint paint) {
            monospace(paint); paint.setTextSize(paint.getTextSize() * scale);
        }
        @Override public void updateDrawState(TextPaint paint) { updateMeasureState(paint); }
    }

    static final class TableSpan extends MetricAffectingSpan {
        final String fitted;
        final float unit;
        TableSpan(String fitted, float unit) { this.fitted = fitted; this.unit = unit; }
        @Override public void updateMeasureState(TextPaint paint) { monospace(paint); }
        @Override public void updateDrawState(TextPaint paint) { updateMeasureState(paint); }
    }

    /** Normalize fallback CJK/symbol glyph advances to the same character grid as the borders. */
    private static final class GridGlyphSpan extends MetricAffectingSpan {
        final float scale;
        GridGlyphSpan(float scale) { this.scale = scale; }
        @Override public void updateMeasureState(TextPaint paint) { paint.setTextScaleX(paint.getTextScaleX() * scale); }
        @Override public void updateDrawState(TextPaint paint) { updateMeasureState(paint); }
    }

    private static void monospace(TextPaint paint) {
        Typeface current = paint.getTypeface();
        paint.setTypeface(Typeface.create("monospace", current == null ? Typeface.NORMAL : current.getStyle()));
    }

    static void markEdited(Spanned text, int start, int count) {
        for (FormulaSpan span : text.getSpans(start, start + count, FormulaSpan.class)) {
            int from = text.getSpanStart(span), to = text.getSpanEnd(span);
            if (count == 0 ? start > from && start < to : start < to && start + count > from) span.edited = true;
        }
    }

    /** Fit each whole formula after paragraph/list margins, leaving ordinary prose to wrap normally. */
    static void fit(Editable text, TextPaint paint, int width) {
        if (width <= 0) return;
        // A table response uses a horizontally scrollable editor, so preserve formula rows too.
        if (text.getSpans(0, text.length(), TableSpan.class).length == 0) for (FormulaSpan span : text.getSpans(0, text.length(), FormulaSpan.class)) {
            int start = text.getSpanStart(span), end = text.getSpanEnd(span);
            if (start < 0 || end <= start) continue;
            TextPaint formulaPaint = new TextPaint(paint);
            for (MetricAffectingSpan style : text.getSpans(start, end, MetricAffectingSpan.class))
                if (!(style instanceof FormulaSpan)) style.updateMeasureState(formulaPaint);
            monospace(formulaPaint);
            int margin = 0;
            for (LeadingMarginSpan style : text.getSpans(start, end, LeadingMarginSpan.class))
                margin += Math.max(style.getLeadingMargin(true), style.getLeadingMargin(false));
            float available = Math.max(1, width - margin - 2);
            String current = text.subSequence(start, end).toString();
            String value = span.edited ? current : MathText.reflow(span.formula, formulaPaint::measureText, available);
            float widest = 0;
            for (String line : value.split("\n", -1)) widest = Math.max(widest, formulaPaint.measureText(line));
            float scale = widest > available ? available / widest : 1f;
            if (current.equals(value) && Math.abs(span.scale - scale) < 0.0001f) continue;
            text.removeSpan(span);
            if (!current.equals(value)) text.replace(start, end, value);
            text.setSpan(new FormulaSpan(span.formula, scale, span.edited), start, start + value.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        fitTables(text, paint);
    }

    private static void fitTables(Editable text, TextPaint paint) {
        for (TableSpan span : text.getSpans(0, text.length(), TableSpan.class)) {
            int start = text.getSpanStart(span), end = text.getSpanEnd(span);
            if (start < 0 || end <= start) continue;
            TextPaint tablePaint = new TextPaint(paint);
            for (MetricAffectingSpan style : text.getSpans(start, end, MetricAffectingSpan.class))
                if (!(style instanceof TableSpan) && !(style instanceof GridGlyphSpan)) style.updateMeasureState(tablePaint);
            monospace(tablePaint);
            float unit = Math.max(1, tablePaint.measureText("0"));
            String current = text.subSequence(start, end).toString();
            if (current.equals(span.fitted) && span.unit == unit) continue;
            for (GridGlyphSpan glyph : text.getSpans(start, end, GridGlyphSpan.class)) text.removeSpan(glyph);
            text.removeSpan(span);
            text.setSpan(new TableSpan(current, unit), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            for (int at = 0; at < current.length();) {
                int next = TableText.nextCell(current, at); String cell = current.substring(at, next);
                if (!cell.equals("\n")) {
                    float natural = tablePaint.measureText(cell), desired = TableText.width(cell) * unit;
                    if (natural > 0 && desired > 0 && Math.abs(natural - desired) > 0.01f)
                        text.setSpan(new GridGlyphSpan(desired / natural), start + at, start + next, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                at = next;
            }
        }
    }
}
