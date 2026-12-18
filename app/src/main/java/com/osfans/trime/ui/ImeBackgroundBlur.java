/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.ui;

import android.annotation.TargetApi;
import android.app.Dialog;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Outline;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Build;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowManager;
import com.osfans.trime.R;
import com.osfans.trime.theme.Style;
import java.util.function.Consumer;

/** Non-interactive blur window below the IME, bounded by a root or floating panel. */
public final class ImeBackgroundBlur {
    private final Window window;
    private final View root;
    private final int radius;
    private final Drawable originalRoot;
    private final int fallbackColor;
    private Drawable fallbackBackground;
    private final RectF region = new RectF();
    private final Rect bounds = new Rect(), next = new Rect();
    private final int[] origin = new int[2];
    private final int[] windowOrigin = new int[2];
    private final float[] transformedOrigin = new float[2];
    private final float corner;
    private boolean requested, running, available, bounded, failed;
    private Dialog background;
    private ViewTreeObserver observer;
    private Api31 api;
    private final ViewTreeObserver.OnPreDrawListener beforeDraw = () -> { updateBounds(); return true; };
    private final View.OnAttachStateChangeListener attach = new View.OnAttachStateChangeListener() {
        @Override public void onViewAttachedToWindow(View view) { if (requested) start(); }
        @Override public void onViewDetachedFromWindow(View view) { stop(); }
    };

    public ImeBackgroundBlur(Window window, View root, Style style) {
        this.window = window; this.root = root; originalRoot = root.getBackground();
        float dp = root.getResources().getDisplayMetrics().density;
        float configured = style.getFloat("background_blur_radius", 24);
        if (Float.isNaN(configured) || Float.isInfinite(configured)) configured = 24;
        radius = style.getBoolean("background_blur", false)
                ? Math.max(0, Math.min(150, Math.round(Math.max(0, configured) * dp))) : 0;
        fallbackColor = style.getColor("background_blur_fallback_color", style.getBackgroundColor(0xffdddddd)) | 0xff000000;
        float maxCorner = 0;
        for (float value : style.getCornerRadii(0)) maxCorner = Math.max(maxCorner, value);
        // Public window blur supports one circular radius. The largest radius
        // keeps blur inside the root's independent X/Y corner curves.
        corner = maxCorner;
        root.addOnAttachStateChangeListener(attach);
    }

    public void setActive(boolean active) {
        requested = active && radius > 0;
        if (requested && root.isAttachedToWindow()) start(); else stop();
    }
    public void dispose() { requested = false; stop(); root.removeOnAttachStateChangeListener(attach); }

    private void start() {
        if (running || window == null) return;
        running = true; failed = false; bounded = false;
        fallback();
        if (Build.VERSION.SDK_INT < 31) return;
        try {
            observer = root.getViewTreeObserver(); observer.addOnPreDrawListener(beforeDraw);
            api = new Api31(); api.start();
        } catch (RuntimeException e) { disable(e); }
    }
    private void stop() {
        if (!running) return;
        running = false;
        if (observer != null && observer.isAlive()) observer.removeOnPreDrawListener(beforeDraw);
        observer = null;
        if (api != null) { api.stop(); api = null; }
        dismiss(); available = false; root.setBackground(originalRoot);
    }
    private void dismiss() {
        bounded = false;
        if (background != null) { background.dismiss(); background = null; }
    }
    private void fallback() {
        // Delay wrapping until actually needed: merely enabling the controller
        // must not steal the live image/GIF background's Drawable callback.
        if (root.getBackground() == fallbackBackground && fallbackBackground != null) return;
        fallbackBackground = originalRoot == null ? new ColorDrawable(fallbackColor)
                : new LayerDrawable(new Drawable[]{new ColorDrawable(fallbackColor), originalRoot});
        root.setBackground(fallbackBackground);
    }
    private void disable(RuntimeException reason) {
        if (failed) return;
        failed = true; dismiss(); fallback();
        Log.w("ImeBackgroundBlur", "Panel blur unavailable; using the style background", reason);
    }

    private void updateBounds() {
        if (!running || failed || !available || api == null) return;
        try {
            if (!root.isShown() || root.getWindowVisibility() != View.VISIBLE
                    || root.getWidth() == 0 || root.getHeight() == 0) { dismiss(); return; }
            if (root instanceof RoundedLayout.Owner) ((RoundedLayout.Owner) root).roundedClip().getBounds(region);
            else region.set(0, 0, root.getWidth(), root.getHeight());
            root.getMatrix().mapRect(region);
            transformedOrigin[0] = transformedOrigin[1] = 0;
            root.getMatrix().mapPoints(transformedOrigin);
            root.getLocationOnScreen(origin);
            region.offset(origin[0] - transformedOrigin[0], origin[1] - transformedOrigin[1]);
            // MEDIA subwindow coordinates are relative to the parent window.
            // An IME can occupy only the bottom of the screen; screen coordinates
            // would clamp an above-keyboard popup's blur to the screen bottom.
            window.getDecorView().getLocationOnScreen(windowOrigin);
            region.offset(-windowOrigin[0], -windowOrigin[1]);
            next.set((int) Math.ceil(region.left), (int) Math.ceil(region.top),
                    (int) Math.floor(region.right), (int) Math.floor(region.bottom));
            if (next.isEmpty()) { dismiss(); return; }
            if (background == null) {
                background = new Dialog(root.getContext(), R.style.Theme_TrimeBlurWindow);
                Window blurWindow = background.getWindow();
                WindowManager.LayoutParams attrs = blurWindow.getAttributes();
                // MEDIA subwindows are behind their parent and share its token.
                // No overlay permission, focus change or touch interception.
                attrs.type = WindowManager.LayoutParams.TYPE_APPLICATION_MEDIA;
                attrs.token = root.getWindowToken();
                attrs.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN;
                attrs.format = PixelFormat.TRANSLUCENT;
                attrs.gravity = Gravity.TOP | Gravity.LEFT;
                attrs.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING;
                attrs.windowAnimations = 0; attrs.dimAmount = 0;
                attrs.setFitInsetsTypes(0);
                setPosition(attrs, next); blurWindow.setAttributes(attrs);
                blurWindow.setBackgroundDrawable(new Shape());
                background.setContentView(new View(root.getContext()));
                background.show();
                // Installing the dialog decor can reset dimensions to its theme defaults.
                setPosition(attrs, next); blurWindow.setAttributes(attrs);
                api.radius(blurWindow, radius);
            } else if (!bounds.equals(next)) {
                Window blurWindow = background.getWindow();
                WindowManager.LayoutParams attrs = blurWindow.getAttributes();
                setPosition(attrs, next); blurWindow.setAttributes(attrs);
            }
            bounds.set(next); bounded = true;
            if (root.getBackground() != originalRoot) root.setBackground(originalRoot);
        } catch (RuntimeException e) { disable(e); }
    }
    private static void setPosition(WindowManager.LayoutParams attrs, Rect rect) {
        attrs.x = rect.left; attrs.y = rect.top; attrs.width = rect.width(); attrs.height = rect.height();
    }

    @TargetApi(31)
    private final class Api31 {
        final WindowManager manager = root.getContext().getSystemService(WindowManager.class);
        final Consumer<Boolean> listener = enabled -> {
            if (!running || failed) return;
            available = enabled;
            if (enabled) root.invalidate();
            else { dismiss(); fallback(); }
        };
        void start() {
            manager.addCrossWindowBlurEnabledListener(root.getContext().getMainExecutor(), listener);
            listener.accept(manager.isCrossWindowBlurEnabled());
        }
        void radius(Window target, int value) { target.setBackgroundBlurRadius(value); }
        void stop() { manager.removeCrossWindowBlurEnabledListener(listener); }
    }
    private final class Shape extends Drawable {
        @Override public void draw(Canvas canvas) {}
        @Override public void getOutline(Outline outline) { outline.setRoundRect(getBounds(), corner); outline.setAlpha(0); }
        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter filter) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
