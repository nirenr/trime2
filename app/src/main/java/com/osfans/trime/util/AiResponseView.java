/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.util;

import android.content.Context;
import android.text.Spanned;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.LinearLayout;

import com.androlua.LuaApplication;
import io.noties.markwon.Markwon;

/** Editable AI output. Source editing is provided by the result dialog's More menu. */
public final class AiResponseView extends LinearLayout {
    private static final class Renderer {
        static final Markwon MARKDOWN = Markwon.create(LuaApplication.getInstance());
    }
    private final EditText editor;
    private final StringBuilder source = new StringBuilder();
    private boolean rendered;
    private boolean updating;
    private boolean previewEdited;
    private boolean horizontal;

    public AiResponseView(Context context) {
        super(context); setOrientation(VERTICAL);
        editor = AiResultEditText.create(context); editor.setGravity(Gravity.TOP | Gravity.START);
        editor.setMaxLines(16);
        addView(editor, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        editor.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {
                if (!updating) {
                    previewEdited = true;
                    if (text instanceof Spanned) MathMarkdown.markEdited((Spanned) text, start, count);
                }
            }
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable text) {
                if (!updating && rendered) editor.post(() -> fitFormulas(editor.getWidth()));
            }
        });
    }

    public void setResponse(String response) {
        source.setLength(0); if (response != null) source.append(response);
        previewEdited = false;
        rendered = false; finishResponse();
    }
    public void appendResponse(String chunk) {
        if (chunk == null) return;
        source.append(chunk);
        rendered = false;
        updating = true;
        try { editor.append(chunk); }
        finally { updating = false; }
    }
    public void finishResponse() {
        if (rendered) return;
        Spanned text = MathMarkdown.render(Renderer.MARKDOWN, source.toString());
        updating = true;
        try { Renderer.MARKDOWN.setParsedMarkdown(editor, text); }
        finally { updating = false; }
        rendered = true;
        updateScrolling();
        fitFormulas(editor.getWidth());
    }

    private void updateScrolling() {
        boolean hasTables = editor.getText().getSpans(0, editor.length(), MathMarkdown.TableSpan.class).length > 0;
        if (horizontal == hasTables) return;
        horizontal = hasTables;
        editor.setHorizontallyScrolling(hasTables);
        editor.setHorizontalScrollBarEnabled(hasTables);
        editor.scrollTo(0, 0);
    }

    private void fitFormulas(int width) {
        width -= editor.getCompoundPaddingLeft() + editor.getCompoundPaddingRight();
        if (!rendered || width <= 0 || updating) return;
        updating = true;
        try { updateScrolling(); MathMarkdown.fit(editor.getText(), editor.getPaint(), width); }
        finally { updating = false; }
    }

    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        fitFormulas(editor.getMeasuredWidth());
        // Formula line breaks/font size can change the editor's measured height.
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }
    public String getCommitText() { return editor.getText().toString(); }
    public String getRequestText() { return previewEdited ? getCommitText() : source.toString(); }
    public void setBusy(boolean busy) { editor.setEnabled(!busy); }
    public void setTextColor(int color) { editor.setTextColor(color); }
    public void setShowSoftInputOnFocus(boolean value) { editor.setShowSoftInputOnFocus(value); }
    public static String plainText(String source) { return MathMarkdown.render(Renderer.MARKDOWN, source).toString(); }
}
