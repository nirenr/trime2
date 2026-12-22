/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.util;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.ContextThemeWrapper;
import android.view.MotionEvent;
import android.view.View;
import android.widget.EditText;
import java.io.File;
import java.io.FileOutputStream;

/** Touchscreen gestures against a real EditText layout; never calls a real AI service. */
public final class AiScrollInstrumentation extends Instrumentation {
    private int checks;
    private long downTime;
    private void check(boolean value, String message) { checks++; if (!value) throw new AssertionError(message); }
    private void layout(AiResponseView view, int width, int height) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.AT_MOST));
        view.layout(0, 0, width, view.getMeasuredHeight());
    }
    private boolean touch(EditText editor, int action, float x, float y) {
        if (action == MotionEvent.ACTION_DOWN) downTime = SystemClock.uptimeMillis();
        MotionEvent event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0);
        try { return editor.dispatchTouchEvent(event); } finally { event.recycle(); }
    }
    private void tap(EditText editor, float x, float y) {
        check(touch(editor, MotionEvent.ACTION_DOWN, x, y), "scrollbar accepts finger touch");
        touch(editor, MotionEvent.ACTION_UP, x, y);
    }
    private void verify() throws Exception {
        Context context = new ContextThemeWrapper(getTargetContext(), android.R.style.Theme_Material_Light);
        AiResponseView view = new AiResponseView(context);
        EditText editor = (EditText) view.getChildAt(0);
        editor.setShowSoftInputOnFocus(false); editor.setTextSize(16); editor.setMaxLines(8);
        StringBuilder answer = new StringBuilder("**可拖动滚动条**\n\n");
        for (int i = 1; i <= 100; i++) answer.append("第 ").append(i).append(" 行：这是可以编辑和复制的 AI 回答。\n\n");
        view.setResponse(answer.toString()); layout(view, 720, 1000);
        check(editor.canScrollVertically(1) && !editor.canScrollVertically(-1), "long result begins at the top of a bounded editor");
        check(editor.isVerticalScrollBarEnabled() && !editor.isScrollbarFadingEnabled(), "long-result scrollbar stays visible for touch dragging");
        editor.setSelection(5, 8);
        String commit = view.getCommitText(), request = view.getRequestText();
        int selectionStart = editor.getSelectionStart(), selectionEnd = editor.getSelectionEnd();
        float right = editor.getWidth() - 1, bottom = editor.getHeight() - 1;
        check(touch(editor, MotionEvent.ACTION_DOWN, right, 1), "finger can grab the vertical thumb without focusing text");
        touch(editor, MotionEvent.ACTION_MOVE, right, bottom);
        touch(editor, MotionEvent.ACTION_UP, right, bottom);
        check(editor.canScrollVertically(-1) && !editor.canScrollVertically(1), "dragging vertical thumb reaches the final line");
        check(editor.getSelectionStart() == selectionStart && editor.getSelectionEnd() == selectionEnd, "scrollbar gestures preserve text selection");
        check(view.getCommitText().equals(commit) && view.getRequestText().equals(request), "scrolling never changes visible or source text used for commit and AI requests");
        tap(editor, right, 1);
        check(!editor.canScrollVertically(-1), "clicking track near the top returns to the first line");
        tap(editor, right, bottom / 2);
        check(editor.canScrollVertically(-1) && editor.canScrollVertically(1), "clicking track moves proportionally to an intermediate position");
        int intermediate = editor.getScrollY();
        touch(editor, MotionEvent.ACTION_DOWN, right, bottom / 2);
        touch(editor, MotionEvent.ACTION_CANCEL, right, bottom / 2);
        touch(editor, MotionEvent.ACTION_MOVE, right, 1);
        check(editor.getScrollY() == intermediate, "canceling a scrollbar gesture releases drag tracking");
        editor.setSelection(0); editor.scrollTo(0,0);
        float x = editor.getCompoundPaddingLeft() + editor.getPaint().measureText("第"), y = editor.getCompoundPaddingTop() + editor.getLineHeight() / 2f;
        tap(editor, x, y);
        check(editor.getSelectionStart() == editor.getSelectionEnd(), "normal text taps still position the editable cursor");
        view.setBusy(true); intermediate = editor.getScrollY();
        tap(editor, right, bottom);
        check(editor.getScrollY() == intermediate, "disabled result does not start a scrollbar drag");
        view.setBusy(false);
        String tableSource = "| 编号 | 内容 | 说明 |\n| --- | --- | --- |\n";
        StringBuilder table = new StringBuilder(tableSource);
        for (int i = 0; i < 60; i++) table.append('|').append(i).append("| 保持完整列宽的长单元格 English text 0123456789 | 支持横向和纵向拖动 |\n");
        view.setResponse(table.toString()); layout(view, 720, 1000);
        editor.setSelection(3, 6); editor.scrollTo(0,0);
        commit = view.getCommitText(); request = view.getRequestText();
        selectionStart = editor.getSelectionStart(); selectionEnd = editor.getSelectionEnd();
        check(editor.canScrollHorizontally(1) && editor.canScrollVertically(1), "wide long table can scroll along both axes");
        right = editor.getWidth() - 1; bottom = editor.getHeight() - 1;
        touch(editor, MotionEvent.ACTION_DOWN, 1, bottom);
        touch(editor, MotionEvent.ACTION_MOVE, right, bottom);
        touch(editor, MotionEvent.ACTION_UP, right, bottom);
        check(editor.canScrollHorizontally(-1) && !editor.canScrollHorizontally(1), "dragging horizontal scrollbar reaches the actual text's right edge");
        check(editor.getScrollX() < 20000, "horizontal range uses real table width instead of TextView's virtual million-pixel layout");
        check(editor.getScrollY() == 0, "horizontal thumb does not move the vertical position");
        touch(editor, MotionEvent.ACTION_DOWN, editor.getWidth() - 16 * editor.getResources().getDisplayMetrics().density, bottom);
        touch(editor, MotionEvent.ACTION_MOVE, 1, bottom);
        touch(editor, MotionEvent.ACTION_UP, 1, bottom);
        check(editor.getScrollX() == 0 && editor.getScrollY() == 0, "horizontal thumb can be grabbed near the bottom-right corner without starting a vertical drag");
        tap(editor, 1, bottom);
        check(editor.getScrollX() == 0, "clicking the left track returns to the first table column");
        touch(editor, MotionEvent.ACTION_DOWN, right, 1);
        touch(editor, MotionEvent.ACTION_MOVE, right, bottom);
        touch(editor, MotionEvent.ACTION_UP, right, bottom);
        check(editor.canScrollVertically(-1) && !editor.canScrollVertically(1), "vertical drag reaches the last table row");
        check(editor.getSelectionStart() == selectionStart && editor.getSelectionEnd() == selectionEnd, "two-axis dragging preserves selected table text");
        check(view.getCommitText().equals(commit) && view.getRequestText().equals(request), "two-axis dragging preserves table content and original Markdown");
        view.setResponse("短回答"); layout(view, 720, 1000);
        check(!editor.canScrollVertically(1) && !editor.canScrollVertically(-1) && !editor.canScrollHorizontally(1), "short result has no excess scrolling range");
        check(editor.getScrollX() == 0 && !editor.isHorizontalScrollBarEnabled(), "a regular answer restores wrapping and resets horizontal position");
        view.setResponse(answer.toString()); view.setSourceMode(true); layout(view, 720, 1000);
        tap(editor, editor.getWidth() - 1, editor.getHeight() - 1);
        check(editor.canScrollVertically(-1) && !editor.canScrollVertically(1), "shared editor keeps finger-scrollbar behavior in source mode");
        editor.setText("**" + new String(new char[300]).replace('\0', 'x') + "** $x^2$");
        String rawSource = editor.getText().toString(); layout(view, 720, 1000);
        check(editor.canScrollHorizontally(1), "long source lines scroll horizontally without wrapping");
        tap(editor, editor.getWidth() - 1, editor.getHeight() - 1);
        check(editor.canScrollHorizontally(-1) && view.getCommitText().equals(rawSource), "source horizontal scrollbar preserves raw commit text");
        layout(view, 400, 1000);
        check(view.getCommitText().equals(rawSource), "resizing source mode never formats TeX");
        view.setSourceMode(false); layout(view, 720, 1000);
        check(!editor.isHorizontalScrollBarEnabled() && view.getCommitText().contains("x²"), "switching to ordinary preview restores wrapping and formula formatting");
        view.setBackgroundColor(Color.WHITE); editor.setTextColor(Color.BLACK); editor.setTextSize(15);
        view.setResponse(table.toString()); layout(view, 1080, 1500);
        Bitmap bitmap = Bitmap.createBitmap(1080, view.getHeight(), Bitmap.Config.ARGB_8888);
        try (FileOutputStream output = new FileOutputStream(new File(getTargetContext().getExternalFilesDir(null), "ai-scroll-preview.png"))) {
            view.draw(new Canvas(bitmap)); bitmap.compress(Bitmap.CompressFormat.PNG, 100, output);
        } finally { bitmap.recycle(); }
    }
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }
    @Override public void onStart() {
        Bundle result = new Bundle(); Throwable[] failure = {null};
        runOnMainSync(() -> { try { verify(); } catch (Throwable e) { failure[0] = e; } });
        if (failure[0] == null) { result.putString("stream", "PASS " + checks + " AI scrollbar touch, track seeking, table scrolling and edit preservation checks\n"); finish(Activity.RESULT_OK, result); }
        else { result.putString("stream", "FAILED after " + checks + ": " + android.util.Log.getStackTraceString(failure[0])); finish(Activity.RESULT_CANCELED, result); }
    }
}
