/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;
import android.view.Window;

import com.osfans.trime.theme.Style;

/** Clip a container's complete drawing, including image backgrounds and children. */
public final class RoundedLayout {
    public interface Owner {
        RoundedLayout roundedClip();
    }

    private final View view;
    private final Path path = new Path();
    private final RectF bounds = new RectF();
    private float[] radii = new float[8];
    private int width = -1, height = -1;
    private boolean enabled, dirty = true, previewBounds;

    private RoundedLayout(View view) { this.view = view; }

    public void configure(Style style) {
        radii = style.getCornerRadii(0);
        enabled = false;
        for (float radius : radii) enabled |= radius > 0;
        dirty = true;
        view.invalidate();
    }

    /** During resize gestures, content can extend beyond the last committed layout. */
    public void setPreviewBounds(RectF value) {
        if (value == null) {
            if (!previewBounds) return;
            previewBounds = false;
        } else {
            if (previewBounds && bounds.equals(value)) return;
            previewBounds = true;
            bounds.set(value);
        }
        dirty = true;
        view.invalidate();
    }

    private Path path() {
        if (width != view.getWidth() || height != view.getHeight()) {
            width = view.getWidth(); height = view.getHeight(); dirty = true;
        }
        if (dirty) {
            if (!previewBounds) bounds.set(0, 0, width, height);
            path.reset();
            if (enabled && !bounds.isEmpty()) path.addRoundRect(bounds, radii, Path.Direction.CW);
            dirty = false;
        }
        return path;
    }

    public void getBounds(RectF target) { path(); target.set(bounds); }

    private int begin(Canvas canvas) {
        if (!enabled) return -1;
        int saved = canvas.save();
        canvas.clipPath(path());
        return saved;
    }

    /** Glass previews must sample only the part of each panel that remains visible. */
    public static boolean clipAncestors(Canvas canvas, View panel, Matrix globalToTarget,
            Path scratch, Matrix matrix) {
        View current = panel;
        while (current != null) {
            if (current instanceof Owner) {
                RoundedLayout clip = ((Owner) current).roundedClip();
                if (clip.enabled) {
                    scratch.set(clip.path());
                    ViewCoordinates.toGlobal(current, matrix);
                    matrix.postConcat(globalToTarget);
                    scratch.transform(matrix);
                    if (!canvas.clipPath(scratch)) return false;
                }
            }
            current = current.getParent() instanceof View ? (View) current.getParent() : null;
        }
        return true;
    }

    public static final class Linear extends android.widget.LinearLayout implements Owner {
        private final RoundedLayout clip = new RoundedLayout(this);
        public Linear(Context context) { super(context); setWillNotDraw(false); }
        @Override public RoundedLayout roundedClip() { return clip; }
        @Override public void draw(Canvas canvas) {
            int saved = clip.begin(canvas);
            try { super.draw(canvas); }
            finally { if (saved >= 0) canvas.restoreToCount(saved); }
        }
    }

    public static final class Frame extends android.widget.FrameLayout implements Owner {
        private final RoundedLayout clip = new RoundedLayout(this);
        public Frame(Context context) { super(context); setWillNotDraw(false); }
        @Override public RoundedLayout roundedClip() { return clip; }
        @Override public void draw(Canvas canvas) {
            int saved = clip.begin(canvas);
            try { super.draw(canvas); }
            finally { if (saved >= 0) canvas.restoreToCount(saved); }
        }
    }

    /** Floating preedit/candidates are spans in a TextView, not child views. */
    @android.annotation.SuppressLint("AppCompatCustomView")
    public static class Text extends android.widget.TextView implements Owner {
        private final RoundedLayout clip = new RoundedLayout(this);
        private ImeBackgroundBlur blur;
        public Text(Context context) { super(context); }
        @Override public RoundedLayout roundedClip() { return clip; }
        public void configureBackgroundBlur(Window window, Style style) {
            disposeBackgroundBlur();
            blur = new ImeBackgroundBlur(window, this, style);
            updateBlurVisibility();
        }
        public void disposeBackgroundBlur() {
            if (blur != null) { blur.dispose(); blur = null; }
        }
        private void updateBlurVisibility() {
            if (blur != null) blur.setActive(getWindowVisibility() == VISIBLE && isShown());
        }
        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow(); updateBlurVisibility();
        }
        @Override protected void onVisibilityChanged(View changedView, int visibility) {
            super.onVisibilityChanged(changedView, visibility); updateBlurVisibility();
        }
        @Override protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(visibility); updateBlurVisibility();
        }
        @Override public void draw(Canvas canvas) {
            int saved = clip.begin(canvas);
            try { super.draw(canvas); }
            finally { if (saved >= 0) canvas.restoreToCount(saved); }
        }
    }
}
