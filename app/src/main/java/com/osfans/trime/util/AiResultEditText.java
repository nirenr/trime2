/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.util;

import android.content.Context;
import android.graphics.RectF;
import android.text.Layout;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.ViewParent;
import android.widget.EditText;

import com.osfans.trime.R;

/** Native editable text and scrollbars, with finger dragging on the scrollbar gutters. */
public final class AiResultEditText extends EditText {
    private final RectF track = new RectF(), thumb = new RectF();
    private final int touchWidth;
    private int dragAxis, dragPointer = -1;
    private float grabOffset;
    private boolean horizontal;
    private Layout measuredLayout;
    private int textWidth = -1;

    static AiResultEditText create(Context context) {
        return (AiResultEditText) LayoutInflater.from(context).inflate(R.layout.ai_result_edit_text, null);
    }

    public AiResultEditText(Context context, AttributeSet attributes) {
        super(context, attributes);
        float density = getResources().getDisplayMetrics().density;
        touchWidth = Math.round(24 * density);
        setScrollBarSize(Math.round(8 * density));
        setScrollBarStyle(SCROLLBARS_OUTSIDE_OVERLAY);
        setVerticalScrollbarPosition(SCROLLBAR_POSITION_RIGHT);
        setScrollbarFadingEnabled(false);
        setVerticalScrollBarEnabled(true);
        setPadding(getPaddingLeft(), getPaddingTop(),
                getPaddingRight() + Math.round(20 * density), getPaddingBottom() + Math.round(16 * density));
    }

    @Override public void setHorizontallyScrolling(boolean value) {
        horizontal = value; textWidth = -1;
        super.setHorizontallyScrolling(value);
    }

    @Override protected void onTextChanged(CharSequence text, int start, int before, int count) {
        textWidth = -1;
        super.onTextChanged(text, start, before, count);
    }

    @Override protected void onMeasure(int width, int height) {
        super.onMeasure(width, height);
        textWidth = -1;
    }

    @Override protected int computeHorizontalScrollExtent() {
        return Math.max(0, getWidth() - getCompoundPaddingLeft() - getCompoundPaddingRight());
    }

    @Override protected int computeHorizontalScrollRange() {
        Layout layout = getLayout();
        if (!horizontal || layout == null) return computeHorizontalScrollExtent();
        // A no-wrap TextView uses a huge internal layout width. Its visible text is much shorter.
        if (textWidth < 0 || measuredLayout != layout) {
            float right = 0;
            for (int line = 0; line < layout.getLineCount(); line++) right = Math.max(right, layout.getLineRight(line));
            textWidth = (int) Math.ceil(right); measuredLayout = layout;
        }
        return Math.max(computeHorizontalScrollExtent(), textWidth);
    }

    /** Geometry is in viewport coordinates; native OUTSIDE_OVERLAY bars use these same tracks. */
    private boolean scrollbar(int axis) {
        boolean vertical = axis == 1;
        if (vertical ? !isVerticalScrollBarEnabled() : !isHorizontalScrollBarEnabled()) return false;
        int range = vertical ? computeVerticalScrollRange() : computeHorizontalScrollRange();
        int extent = vertical ? computeVerticalScrollExtent() : computeHorizontalScrollExtent();
        if (extent <= 0 || range <= extent) return false;
        int size = vertical ? getVerticalScrollbarWidth() : getHorizontalScrollbarHeight();
        if (vertical) track.set(getWidth() - size, 0, getWidth(), getHeight());
        else track.set(0, getHeight() - size, getWidth() - (isVerticalScrollBarEnabled() ? getVerticalScrollbarWidth() : 0), getHeight());
        float length = vertical ? track.height() : track.width();
        if (length <= 0) return false;
        float thumbLength = Math.min(length, Math.max(size * 2, Math.round(length * extent / range)));
        int offset = vertical ? getScrollY() : getScrollX();
        float position = (length - thumbLength) * Math.max(0, Math.min(offset, range - extent)) / (range - extent);
        thumb.set(track);
        if (vertical) { thumb.top += position; thumb.bottom = thumb.top + thumbLength; }
        else { thumb.left += position; thumb.right = thumb.left + thumbLength; }
        return true;
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN && isEnabled()) {
            float x = event.getX(), y = event.getY();
            int axis = 0;
            boolean vertical = x >= getWidth() - touchWidth && x <= getWidth() && y >= 0 && y <= getHeight() && scrollbar(1);
            boolean sideways = y >= getHeight() - touchWidth && y <= getHeight() && x >= 0 && x <= getWidth() && scrollbar(2);
            if (vertical && sideways) axis = getWidth() - x <= getHeight() - y ? 1 : 2;
            else if (vertical) axis = 1;
            else if (sideways) axis = 2;
            if (axis != 0) {
                scrollbar(axis);
                dragAxis = axis; dragPointer = event.getPointerId(0);
                float coordinate = axis == 1 ? y : x;
                float start = axis == 1 ? thumb.top : thumb.left;
                float length = axis == 1 ? thumb.height() : thumb.width();
                grabOffset = coordinate >= start && coordinate <= start + length ? coordinate - start : length / 2;
                disallowParent(true); dragTo(coordinate); return true;
            }
        }
        if (dragAxis != 0) {
            int index = event.findPointerIndex(dragPointer);
            if (action == MotionEvent.ACTION_CANCEL || index < 0 || !isEnabled()
                    || action == MotionEvent.ACTION_POINTER_UP && event.getPointerId(event.getActionIndex()) == dragPointer) {
                endDrag(); return true;
            }
            if (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP)
                dragTo(dragAxis == 1 ? event.getY(index) : event.getX(index));
            if (action == MotionEvent.ACTION_UP) endDrag();
            return true;
        }
        return super.dispatchTouchEvent(event);
    }

    private void dragTo(float coordinate) {
        if (!scrollbar(dragAxis)) return;
        boolean vertical = dragAxis == 1;
        float start = vertical ? track.top : track.left;
        float travel = vertical ? track.height() - thumb.height() : track.width() - thumb.width();
        if (travel <= 0) return;
        float fraction = Math.max(0, Math.min(1, (coordinate - start - grabOffset) / travel));
        int maximum = vertical ? computeVerticalScrollRange() - computeVerticalScrollExtent()
                : computeHorizontalScrollRange() - computeHorizontalScrollExtent();
        int offset = Math.round(maximum * fraction);
        scrollTo(vertical ? getScrollX() : offset, vertical ? offset : getScrollY());
        invalidate();
    }

    private void disallowParent(boolean disallow) {
        ViewParent parent = getParent();
        if (parent != null) parent.requestDisallowInterceptTouchEvent(disallow);
    }

    private void endDrag() { dragAxis = 0; dragPointer = -1; disallowParent(false); }

    @Override protected void onDetachedFromWindow() { endDrag(); super.onDetachedFromWindow(); }
}
