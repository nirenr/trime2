/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.util;

import android.content.Context;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextWatcher;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.LinearLayout;

import com.androlua.LuaApplication;
import io.noties.markwon.Markwon;

/** One editor switches between the AI source and its editable formatted preview. */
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
    private boolean sourceMode, showSoftInputOnFocus = true;
    private CharSequence savedPreview;

    public AiResponseView(Context context) {
        super(context); setOrientation(VERTICAL);
        editor = AiResultEditText.create(context); editor.setGravity(Gravity.TOP | Gravity.START);
        editor.setMaxLines(16);
        addView(editor, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        editor.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {
                if (!updating && !sourceMode) {
                    previewEdited = true;
                    if (text instanceof Spanned) MathMarkdown.markEdited((Spanned) text, start, count);
                }
            }
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable text) {
                if (updating) return;
                if (sourceMode) {
                    source.setLength(0); source.append(text);
                    savedPreview = null; rendered = false; previewEdited = false;
                } else if (rendered) editor.post(() -> fitFormulas(editor.getWidth()));
            }
        });
    }

    public void setResponse(String response) {
        source.setLength(0); if (response != null) source.append(response);
        previewEdited = false;
        savedPreview = null; rendered = false;
        if (sourceMode) {
            updating = true;
            try { editor.setText(source.toString()); }
            finally { updating = false; }
            updateScrolling();
        } else finishResponse();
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
        if (sourceMode || rendered) return;
        Spanned text = MathMarkdown.render(Renderer.MARKDOWN, source.toString());
        updating = true;
        try { Renderer.MARKDOWN.setParsedMarkdown(editor, text); }
        finally { updating = false; }
        rendered = true;
        updateScrolling();
        fitFormulas(editor.getWidth());
    }

    public boolean isSourceMode() { return sourceMode; }

    public void setSourceMode(boolean value) {
        if (sourceMode == value) return;
        if (value) {
            String currentSource = getRequestText();
            // Merely inspecting source must not reparse or discard preview edits.
            savedPreview = rendered ? new SpannableStringBuilder(editor.getText()) : null;
            source.setLength(0); source.append(currentSource);
            sourceMode = true; previewEdited = false;
            updating = true;
            try { editor.setText(currentSource); }
            finally { updating = false; }
        } else {
            sourceMode = false;
            if (savedPreview != null) {
                updating = true;
                try { editor.setText(savedPreview); }
                finally { updating = false; }
                rendered = true; savedPreview = null;
            } else {
                rendered = false; finishResponse();
            }
        }
        editor.setShowSoftInputOnFocus(sourceMode || showSoftInputOnFocus);
        updateScrolling(); fitFormulas(editor.getWidth());
        editor.scrollTo(0, 0);
    }

    private void updateScrolling() {
        boolean noWrap = sourceMode || editor.getText().getSpans(0, editor.length(), MathMarkdown.TableSpan.class).length > 0;
        if (horizontal == noWrap) return;
        horizontal = noWrap;
        editor.setHorizontallyScrolling(noWrap);
        editor.setHorizontalScrollBarEnabled(noWrap);
        editor.scrollTo(0, 0);
    }

    private void fitFormulas(int width) {
        width -= editor.getCompoundPaddingLeft() + editor.getCompoundPaddingRight();
        if (sourceMode || !rendered || width <= 0 || updating) return;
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
    public String getRequestText() { return sourceMode || previewEdited ? getCommitText() : source.toString(); }
    public void setBusy(boolean busy) { editor.setEnabled(!busy); }
    public void setTextColor(int color) { editor.setTextColor(color); }
    public void setShowSoftInputOnFocus(boolean value) {
        showSoftInputOnFocus = value;
        editor.setShowSoftInputOnFocus(sourceMode || value);
    }
    public static String plainText(String source) { return MathMarkdown.render(Renderer.MARKDOWN, source).toString(); }
}
