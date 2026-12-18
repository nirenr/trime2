/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.ui;

import android.graphics.Matrix;
import android.view.View;

/** Coordinates within one window, including preview anchors drawn by a parent. */
public final class ViewCoordinates {
    private ViewCoordinates() {}

    public interface DrawingTransform {
        Matrix drawingTransform();
    }

    public static void toGlobal(View view, Matrix out) {
        out.reset();
        View child = view;
        while (child.getParent() instanceof View) {
            View parent = (View) child.getParent();
            out.postConcat(child.getMatrix());
            if (child instanceof DrawingTransform)
                out.postConcat(((DrawingTransform) child).drawingTransform());
            out.postTranslate(child.getLeft() - parent.getScrollX(),
                    child.getTop() - parent.getScrollY());
            child = parent;
        }
    }
}
