/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.keyboard;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.os.Build;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;

import com.osfans.trime.ui.ViewCoordinates;

import java.util.ArrayList;
import java.util.IdentityHashMap;

/** Non-interactive previews above the clipped keyboard, sharing the same window. */
public final class KeyPreviewLayer extends FrameLayout {
    public interface Host {
        KeyPreviewLayer keyPreviewLayer();
    }

    private final IdentityHashMap<View, Anchor> anchors = new IdentityHashMap<>();
    private final ArrayList<Anchor> active = new ArrayList<>();
    private final Matrix layerToGlobal = new Matrix(), globalToLayer = new Matrix();
    private final Matrix mapping = new Matrix();
    private ViewTreeObserver observer;
    private final ViewTreeObserver.OnPreDrawListener position = () -> {
        updatePositions();
        return true;
    };

    public KeyPreviewLayer(Context context) {
        super(context);
        setClipChildren(false); setClipToPadding(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    }

    public static KeyPreviewLayer find(View key) {
        ViewParent parent = key.getParent();
        while (parent instanceof View) {
            if (parent instanceof Host) return ((Host) parent).keyPreviewLayer();
            parent = parent.getParent();
        }
        return null;
    }

    public void show(View key, View preview, int width, int height) {
        show(key, preview, width, height, Gravity.CENTER);
    }

    public void show(View key, View preview, int width, int height, int gravity) {
        Anchor anchor = anchors.get(key);
        if (anchor != null && anchor.preview != preview) { remove(key); anchor = null; }
        if (anchor == null) {
            if (preview.getParent() instanceof ViewGroup) ((ViewGroup) preview.getParent()).removeView(preview);
            anchor = new Anchor(key, preview);
            anchor.addView(preview, new LayoutParams(width, height, gravity));
            anchors.put(key, anchor);
            addView(anchor, new LayoutParams(key.getWidth(), key.getHeight(), Gravity.TOP | Gravity.LEFT));
        }
        if (!active.contains(anchor)) active.add(anchor);
        preview.setVisibility(VISIBLE);
        measureAnchor(anchor);
        if (observer == null && isAttachedToWindow()) {
            observer = getViewTreeObserver(); observer.addOnPreDrawListener(position);
        }
        updatePositions();
        invalidate();
    }

    public void hide(View key) {
        Anchor anchor = anchors.get(key);
        hide(anchor);
    }

    /** Hide a specific preview without affecting another layer item for the same key. */
    public void hide(View key, View preview) {
        Anchor anchor = anchors.get(key);
        if (anchor == null || anchor.preview != preview) return;
        hide(anchor);
    }

    private void hide(Anchor anchor) {
        if (anchor == null) return;
        active.remove(anchor);
        anchor.preview.animate().cancel(); anchor.preview.setVisibility(INVISIBLE);
        if (active.isEmpty()) stopObserving();
        invalidate();
    }

    public void remove(View key) {
        hide(key);
        Anchor anchor = anchors.remove(key);
        if (anchor != null) { anchor.removeAllViews(); removeView(anchor); }
    }

    public void clear() {
        for (Anchor anchor : anchors.values()) {
            anchor.preview.animate().cancel(); anchor.preview.setVisibility(INVISIBLE);
            anchor.removeAllViews();
        }
        anchors.clear(); active.clear(); stopObserving(); removeAllViews(); invalidate();
    }

    private void stopObserving() {
        if (observer != null && observer.isAlive()) observer.removeOnPreDrawListener(position);
        observer = null;
    }

    private void measureAnchor(Anchor anchor) {
        int width = anchor.key.getWidth(), height = anchor.key.getHeight();
        if (anchor.isLayoutRequested() || anchor.getWidth() != width || anchor.getHeight() != height) {
            anchor.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
            anchor.layout(0, 0, width, height);
        }
    }

    private void updatePositions() {
        ViewCoordinates.toGlobal(this, layerToGlobal);
        if (!layerToGlobal.invert(globalToLayer)) return;
        for (int i = active.size() - 1; i >= 0; --i) {
            Anchor anchor = active.get(i);
            if (!anchor.key.isShown() || !anchor.key.isAttachedToWindow()) { hide(anchor.key); continue; }
            measureAnchor(anchor);
            ViewCoordinates.toGlobal(anchor.key, mapping);
            mapping.postConcat(globalToLayer);
            if (!anchor.transform.equals(mapping)) { anchor.transform.set(mapping); invalidate(); }
        }
    }

    @Override protected void onMeasure(int width, int height) {
        // MATCH_PARENT is measured again after the host's content. Never enlarge
        // a WRAP_CONTENT input view just to reserve room for its popup layer.
        setMeasuredDimension(resolveSize(0, width), resolveSize(0, height));
        for (Anchor anchor : anchors.values()) measureAnchor(anchor);
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        for (Anchor anchor : anchors.values()) measureAnchor(anchor);
        updatePositions();
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        for (int i = 0; i < active.size(); i++) {
            Anchor anchor = active.get(i);
            int saved = canvas.save();
            try {
                canvas.concat(anchor.transform);
                drawChild(canvas, anchor, getDrawingTime());
            } finally { canvas.restoreToCount(saved); }
        }
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) { return false; }

    @Override protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        // Superclass construction can invoke this before fields are initialized.
        if (anchors != null && visibility != VISIBLE) clear();
    }

    @Override protected void onDetachedFromWindow() { clear(); super.onDetachedFromWindow(); }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (anchors != null && visibility != VISIBLE) clear();
    }

    private final class Anchor extends FrameLayout implements ViewCoordinates.DrawingTransform {
        final View key, preview;
        final Matrix transform = new Matrix();
        Anchor(View key, View preview) {
            super(KeyPreviewLayer.this.getContext()); this.key = key; this.preview = preview;
            setClipChildren(false); setClipToPadding(false);
        }
        @Override public Matrix drawingTransform() { return transform; }
        // A preview animation invalidates its original local bounds; the layer maps
        // those bounds elsewhere, so redraw the layer instead of leaving stale pixels.
        @Override public void onDescendantInvalidated(View child, View target) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) super.onDescendantInvalidated(child, target);
            KeyPreviewLayer.this.invalidate();
        }
    }
}
