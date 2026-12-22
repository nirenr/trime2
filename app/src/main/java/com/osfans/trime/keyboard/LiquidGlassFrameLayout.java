package com.osfans.trime.keyboard;

import android.animation.ValueAnimator;
import android.annotation.TargetApi;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.LinearGradient;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.util.AttributeSet;
import android.util.Log;
import android.view.View;
import android.view.ViewParent;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import com.androlua.LuaBitmapDrawable;
import java.util.ArrayList;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.TextView;
import com.osfans.trime.theme.Style;
import com.osfans.trime.ui.RoundedLayout;
import com.osfans.trime.ui.ViewCoordinates;
import org.luaj.LuaValue;

import java.lang.ref.WeakReference;
import java.util.WeakHashMap;

/** 只负责玻璃视觉效果；输入事件仍由 KeyView 处理。 */
public class LiquidGlassFrameLayout extends FrameLayout {
    private static final String TAG = "LiquidGlass";
    // 同一键盘共用一张背景快照，不为每个按键裁剪或分配 Bitmap。
    private static final WeakHashMap<View, Backdrop> BACKDROPS = new WeakHashMap<>();
    // 每个窗口仅一个帧监听器；静态背景不产生定时刷新任务。
    private static final WeakHashMap<View, DynamicBackdropObserver> OBSERVERS = new WeakHashMap<>();
    // 共享底板优先于子面板：候选栏与键盘使用同一张纹理、同一帧。
    private static final WeakHashMap<View, Boolean> SHARED_PANELS = new WeakHashMap<>();
    public static void configureSharedBackdrop(View panel, Style settings) {
        SHARED_PANELS.put(panel, true);
        configureBackdrop(panel, settings);
    }
    private View sharedPanel() {
        for (View v = this; v != null; ) {
            if (SHARED_PANELS.containsKey(v)) return v;
            v = v.getParent() instanceof View ? (View) v.getParent() : null;
        }
        return null;
    }
    private static final WeakHashMap<View, DynamicSettings> PANEL_SETTINGS = new WeakHashMap<>();
    private static final class DynamicSettings {
        final boolean enabled; final int fps; final float scale;
        DynamicSettings(Style style) {
            enabled = style.get("glass_dynamic").optboolean(true);
            fps = Math.max(1, Math.min(60, Math.round(style.getFloat("glass_dynamic_fps", 30))));
            scale = clamp(style.getFloat("glass_render_scale", .75f), .25f, 1f);
        }
    }
    /** 在 UI 线程登记底板；编辑器和实际键盘共用动态采样设置。 */
    public static void configureBackdrop(View panel, Style style) {
        PANEL_SETTINGS.put(panel, new DynamicSettings(style));
        BACKDROPS.remove(panel);
    }
    private WeakReference<View> observedRoot;
    private final RectF shape = new RectF();
    private final Matrix localToPanel = new Matrix();
    private final Matrix step = new Matrix();
    private final Matrix inverse = new Matrix();
    private float radius, refraction, tint = .12f;
    private float[] cornerRadii = new float[8];
    private final float[] drawCornerRadii = new float[8];
    private float bevel, thickness, ior = 1.46f, highlight = .30f, innerShadow = .15f;
    private float cornerPower = 3.5f, pressDepth = .25f, softness = .65f;
    private float edgeSmoothness;
    private int backgroundColor, pressedBackgroundColor;
    private float restInsetDp = 2.5f;
    private float wavePhase = 1f;
    private float pressure, touchX = .5f, touchY = .5f;
    private ValueAnimator animator;
    private int pressDuration = 120, releaseDuration = 340;
    private boolean pressed, shaderFailed, backdropPanel;
    private boolean highlightOnly;
    // 栏底板可仅作为背景采样容器，不执行整栏折射。
    private boolean panelEffect = true;
    private Drawable explicitBackground;
    private GlassRenderer renderer;
    private CompatGlassRenderer compatRenderer;

    public LiquidGlassFrameLayout(Context context) { this(context, null); }
    public LiquidGlassFrameLayout(Context context, AttributeSet attrs) { this(context, attrs, 0); }
    public LiquidGlassFrameLayout(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        setWillNotDraw(false);
        float density = getResources().getDisplayMetrics().density;
        radius = 12 * density;
        setUniformCornerRadii(cornerRadii, radius);
        refraction = 12 * density;
        bevel = 6 * density;
        thickness = 8 * density;
    }

    public void configure(float radiusPx, float refractionPx, float tintAmount) {
        radius = Math.max(0, radiusPx);
        setUniformCornerRadii(cornerRadii, radius);
        refraction = Math.max(0, refractionPx);
        tint = Math.max(0, Math.min(1, tintAmount));
        invalidate();
    }

    /** 统一读取键盘、候选词及工具栏的材质参数，单位 dp 的参数转换为像素。 */
    public void configure(Style style) {
        float dp = getResources().getDisplayMetrics().density;
        configure(style.getFloat("corner_radius", style.getFloat("round_corner", 12)) * dp,
                style.getFloat("glass_refraction", 12) * dp,
                style.getFloat("glass_tint", .12f));
        float[] configuredRadii = Style.readCornerRadii(style.get("corner_radii"), dp);
        if (configuredRadii != null) cornerRadii = configuredRadii;
        bevel = clamp(style.getFloat("glass_bevel", 6), 1, 24) * dp;
        thickness = clamp(style.getFloat("glass_thickness", 8), 0, 32) * dp;
        ior = clamp(style.getFloat("glass_ior", 1.46f), 1, 2.5f);
        highlight = clamp(style.getFloat("glass_highlight", .30f), 0, 1);
        innerShadow = clamp(style.getFloat("glass_inner_shadow", .15f), 0, 1);
        cornerPower = clamp(style.getFloat("glass_corner_power", 3.5f), 2, 6);
        pressDepth = clamp(style.getFloat("glass_press_depth", .25f), 0, .8f);
        softness = clamp(style.getFloat("glass_softness", .65f), 0, 1);
        edgeSmoothness = clamp(style.getFloat("glass_edge_smoothness", 0), 0, 1);
        backgroundColor = solidBackground(style.get("background"), Color.TRANSPARENT);
        LuaValue pressedStyle = style.get("pressed");
        pressedBackgroundColor = pressedStyle.istable()
                ? solidBackground(pressedStyle.get("background"), backgroundColor) : backgroundColor;
        // 静止玻璃的内缩距离；与布局 margins 分开，便于控制键间距。
        restInsetDp = clamp(style.getFloat("glass_rest_inset", 2.5f), 0, 6);
        panelEffect = style.get("glass_panel_effect").optboolean(true);
        pressDuration = style.getAnimationDuration("press_animation_duration", 120);
        releaseDuration = style.getAnimationDuration("release_animation_duration", 340);
    }

    private static void setUniformCornerRadii(float[] radii, float radius) {
        for (int i = 0; i < radii.length; i++) radii[i] = radius;
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }

    // Image filenames keep their drawable fallback; only numeric colors tint the lens.
    private static int solidBackground(LuaValue value, int fallback) {
        return value.isnil() ? fallback : value.type() == LuaValue.TNUMBER ? value.toint() : Color.TRANSPARENT;
    }

    private int surfaceColor() {
        float amount = isSelected() ? 1f : clamp(pressure, 0f, 1f);
        return Color.argb(
                Math.round(Color.alpha(backgroundColor) + (Color.alpha(pressedBackgroundColor) - Color.alpha(backgroundColor)) * amount),
                Math.round(Color.red(backgroundColor) + (Color.red(pressedBackgroundColor) - Color.red(backgroundColor)) * amount),
                Math.round(Color.green(backgroundColor) + (Color.green(pressedBackgroundColor) - Color.green(backgroundColor)) * amount),
                Math.round(Color.blue(backgroundColor) + (Color.blue(pressedBackgroundColor) - Color.blue(backgroundColor)) * amount));
    }

    /** 高亮模式：普通状态不绘制玻璃，文字和点击区域保持不变。 */
    public void setHighlightOnly(boolean value) {
        highlightOnly = value;
        invalidate();
    }

    /** 标记候选栏/工具栏的独立背景坐标系，子按键共享该纹理。 */
    public void setBackdropPanel(boolean value) {
        backdropPanel = value;
        invalidate();
    }

    /** 滚动后重新采样，避免复用旧的 GPU 显示列表。 */
    public static void invalidateGlassTree(View view) {
        if (view instanceof LiquidGlassFrameLayout || view instanceof GlassPreview) view.invalidate();
        if (view instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++)
                invalidateGlassTree(group.getChildAt(i));
        }
    }

    @Override public void setSelected(boolean selected) {
        super.setSelected(selected);
        invalidate();
    }

    /** 可选显式背景；默认自动使用最近的 KeyboardView 背景。 */
    public void setKeyboardBackground(Drawable background) {
        explicitBackground = background;
        View panel = findPanel();
        if (panel != null) BACKDROPS.remove(panel);
        invalidate();
    }

    public void setGlassHotspot(float x, float y) {
        touchX = Math.max(0, Math.min(1, x / Math.max(1, getWidth())));
        touchY = Math.max(0, Math.min(1, y / Math.max(1, getHeight())));
        if (pressed) invalidate();
    }

    public void setGlassPressed(boolean value) {
        if (pressed == value) return;
        pressed = value;
        if (animator != null) animator.cancel();
        int duration = value ? pressDuration : releaseDuration;
        // 关闭动画时直接更新曲面，避免零时长造成波纹相位除零。
        if (duration == 0) {
            animator = null;
            pressure = value ? 1f : 0f;
            wavePhase = 1f;
            invalidate();
            return;
        }
        animator = ValueAnimator.ofFloat(pressure, value ? 1f : 0f);
        animator.setDuration(duration);
        animator.setInterpolator(value ? new DecelerateInterpolator(1.5f)
                : new OvershootInterpolator(0.65f));
        animator.addUpdateListener(a -> {
            pressure = (float) a.getAnimatedValue();
            wavePhase = a.getCurrentPlayTime() / (float) a.getDuration();
            invalidate();
        });
        animator.start();
    }

    public void resetGlass() {
        if (animator != null) animator.cancel();
        animator = null;
        pressed = false;
        pressure = 0;
        wavePhase = 1f;
        touchX = touchY = .5f;
        invalidate();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        shaderFailed = false;
        observedRoot = observeRoot(this);
        invalidate();
    }

    private static WeakReference<View> observeRoot(View view) {
            View root = view.getRootView();
            DynamicBackdropObserver observer = OBSERVERS.get(root);
            if (observer == null) {
                observer = new DynamicBackdropObserver(root);
                OBSERVERS.put(root, observer);
                root.getViewTreeObserver().addOnPreDrawListener(observer);
            }
            observer.users++;
            return new WeakReference<>(root);
    }

    private static void unobserveRoot(WeakReference<View> reference) {
        View root = reference == null ? null : reference.get();
        if (root != null) {
            DynamicBackdropObserver observer = OBSERVERS.get(root);
            if (observer != null && --observer.users == 0) {
                if (root.getViewTreeObserver().isAlive())
                    root.getViewTreeObserver().removeOnPreDrawListener(observer);
                OBSERVERS.remove(root);
            }
        }
    }

    @Override protected void onDetachedFromWindow() {
        unobserveRoot(observedRoot);
        observedRoot = null;
        resetGlass();
        renderer = null;
        compatRenderer = null;
        if (backdropPanel) BACKDROPS.remove(this);
        super.onDetachedFromWindow();
    }

    private View findPanel() {
        View shared = sharedPanel();
        if (shared != null) return shared;
        if (backdropPanel) return this;
        ViewParent parent = getParent();
        while (parent instanceof View) {
            if (parent instanceof LiquidGlassFrameLayout
                    && ((LiquidGlassFrameLayout) parent).backdropPanel) return (View) parent;
            if (parent instanceof KeyboardView || PANEL_SETTINGS.containsKey(parent)) return (View) parent;
            parent = parent.getParent();
        }
        return explicitBackground != null ? getRootView() : null;
    }

    /** 将按键局部坐标映射到键盘背景坐标，包含嵌套布局及按压缩放。 */
    private boolean mapToPanel(View panel) {
        localToPanel.reset();
        View child = this;
        while (child != panel) {
            if (!(child.getParent() instanceof View)) return false;
            View parent = (View) child.getParent();
            step.set(child.getMatrix());
            step.postTranslate(child.getLeft() - parent.getScrollX(),
                    child.getTop() - parent.getScrollY());
            localToPanel.postConcat(step);
            child = parent;
        }
        return localToPanel.invert(inverse);
    }

    private static final class DynamicBackdropObserver implements ViewTreeObserver.OnPreDrawListener {
        private final WeakReference<View> root;
        int users;
        DynamicBackdropObserver(View view) { root = new WeakReference<>(view); }

        @Override public boolean onPreDraw() {
            View window = root.get();
            if (window == null || !window.isShown() || window.getWindowVisibility() != VISIBLE)
                return true;
            boolean changed = false;
            long now = android.os.SystemClock.elapsedRealtimeNanos();
            // 先更新所有共享纹理，再统一刷新按键与预览；同一帧不逐键采样。
            for (View panel : new ArrayList<>(BACKDROPS.keySet())) {
                if (panel == null || !panel.isAttachedToWindow() || !panel.isShown()
                        || panel.getRootView() != window) continue;
                Backdrop old = BACKDROPS.get(panel);
                if (old == null) continue;
                Drawable source = old.source.get();
                if (source == null) continue;
                // 静态图片异步解码、GIF 首帧就绪都可能发生在第一次绘制之后。
                // 即使尚未进入动态模式，也要让占位快照失效。
                boolean contentChanged = old.contentVersion != contentVersion(source)
                        || old.ready != frameReady(source);
                GlassFrameSource animated = frameSource(source);
                if (!contentChanged) {
                    if (!old.ready || animated == null || !animated.hasDynamicGlassFrames()) continue;
                    DynamicSettings settings = PANEL_SETTINGS.get(panel);
                    if (old.dynamic && old.version > 0 && settings != null && !settings.enabled) continue;
                    int fps = settings == null ? 30 : settings.fps;
                    // 旧设备降低纹理更新负担，按压动画仍由原动画驱动。
                    if (Build.VERSION.SDK_INT < 33) fps = Math.min(fps, 15);
                    long interval = 1_000_000_000L / fps;
                    if (old.dynamic && (old.version == animated.getGlassFrameVersion()
                            || now - old.updatedAt < interval)) continue;
                }
                try {
                    Backdrop next = createBackdrop(panel, source, now);
                    if (next != null) {
                        BACKDROPS.put(panel, next);
                        if (old.ready != next.ready) {
                            Log.d(TAG, "背景纹理" + (next.ready ? "已就绪" : "等待加载")
                                    + ": " + panel.getClass().getSimpleName());
                        }
                        changed = true;
                    }
                } catch (RuntimeException e) {
                    Log.w(TAG, "动态背景采样失败，保留上一帧", e);
                }
            }
            if (changed) invalidateGlassTree(window);
            return true;
        }
    }

    private static Backdrop backdrop(View panel, Drawable source) {
        if (source == null || panel.getWidth() <= 0 || panel.getHeight() <= 0) return null;
        Backdrop cached = BACKDROPS.get(panel);
        if (cached != null && cached.source.get() == source && cached.width == panel.getWidth()
                && cached.height == panel.getHeight()
                && cached.contentVersion == contentVersion(source)
                && cached.ready == frameReady(source)) return cached.ready ? cached : null;
        Backdrop result = createBackdrop(panel, source, android.os.SystemClock.elapsedRealtimeNanos());
        if (result != null) {
            BACKDROPS.put(panel, result);
            if (!result.ready && (cached == null || cached.ready))
                Log.d(TAG, "等待背景纹理加载: " + panel.getClass().getSimpleName());
            else if (result.ready && cached != null && !cached.ready)
                Log.d(TAG, "背景纹理已就绪: " + panel.getClass().getSimpleName());
        }
        return result != null && result.ready ? result : null;
    }

    private static boolean frameReady(Drawable source) {
        return !(source instanceof LuaBitmapDrawable)
                || ((LuaBitmapDrawable) source).isGlassFrameReady();
    }

    private static long contentVersion(Drawable source) {
        return source instanceof LuaBitmapDrawable
                ? ((LuaBitmapDrawable) source).getGlassContentVersion() : 0;
    }

    private static GlassFrameSource frameSource(Drawable source) {
        if (source instanceof GlassFrameSource) return (GlassFrameSource) source;
        if (!(source instanceof LuaBitmapDrawable)) return null;
        // 原有 GIF 解码器仍走同一套帧读取逻辑。
        LuaBitmapDrawable drawable = (LuaBitmapDrawable) source;
        return new GlassFrameSource() {
            public boolean hasDynamicGlassFrames(){return drawable.hasDynamicGlassFrames();}
            public long getGlassFrameVersion(){return drawable.getGlassFrameVersion();}
            public void drawGlassFrame(Canvas canvas){drawable.drawGlassFrame(canvas);}
        };
    }

    private static Backdrop createBackdrop(View panel, Drawable source, long now) {
        int w = panel.getWidth(), h = panel.getHeight();
        if (w <= 0 || h <= 0) return null;
        GlassFrameSource animated = frameSource(source);
        boolean dynamic = animated != null && animated.hasDynamicGlassFrames();
        long revision = contentVersion(source);
        // 记录待加载状态以便帧监听器发现真实资源就绪；不创建无效 Bitmap。
        if (!frameReady(source))
            return new Backdrop(source, null, null, w, h, dynamic, 0, now, revision, false);
        // 动态帧默认 75% 分辨率；静态纹理保持原有尺寸和采样方式。
        DynamicSettings settings = PANEL_SETTINGS.get(panel);
        float scale = settings == null ? .75f : settings.scale;
        if (Build.VERSION.SDK_INT < 33) scale = dynamic ? Math.min(scale, .5f) : .75f;
        boolean scaled = dynamic || Build.VERSION.SDK_INT < 33;
        int bw = scaled ? Math.max(1, Math.round(w * scale)) : w;
        int bh = scaled ? Math.max(1, Math.round(h * scale)) : h;
        Bitmap bitmap = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        Rect old = new Rect(source.getBounds());
        try {
            if (old.width() != w || old.height() != h) source.setBounds(0, 0, w, h);
            Canvas snapshot = new Canvas(bitmap);
            snapshot.scale((float) bw / w, (float) bh / h);
            if (animated != null) animated.drawGlassFrame(snapshot);
            else source.draw(snapshot);
        } finally {
            if (!source.getBounds().equals(old)) source.setBounds(old);
        }
        float dp = panel.getResources().getDisplayMetrics().density;
        int factor = Math.max(2, Math.round(4 * dp));
        Bitmap small = Bitmap.createScaledBitmap(bitmap, Math.max(1, bw / factor),
                Math.max(1, bh / factor), true);
        // 兼容渲染器直接采样小纹理，无需再分配全尺寸柔化图。
        Bitmap soft = Build.VERSION.SDK_INT < 33 ? small : Bitmap.createScaledBitmap(small, bw, bh, true);
        // 不回收旧帧：RenderThread 可能仍持有旧纹理，交由 GC 安全释放。
        return new Backdrop(source, bitmap, soft, w, h, dynamic,
                dynamic ? animated.getGlassFrameVersion() : 0, now, revision, true);
    }

    private static final class Backdrop {
        final WeakReference<Drawable> source;
        final Bitmap bitmap, soft;
        final int width, height;
        final boolean dynamic, ready;
        final long version, updatedAt, contentVersion;
        Backdrop(Drawable source, Bitmap bitmap, Bitmap soft, int width, int height,
                 boolean dynamic, long version, long updatedAt, long contentVersion, boolean ready) {
            this.source = new WeakReference<>(source);
            this.bitmap = bitmap;
            this.soft = soft;
            this.width = width;
            this.height = height;
            this.dynamic = dynamic;
            this.version = version;
            this.updatedAt = updatedAt;
            this.contentVersion = contentVersion;
            this.ready = ready;
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (backdropPanel && !panelEffect) return;
        // 栏按钮只在选中或触摸高亮时采样；不要隐藏整个 View。
        if (highlightOnly && !isSelected() && !pressed && Math.abs(pressure) < .001f) return;
        // 原来的 TransitionDrawable 保留为安全降级层，软件 Canvas 不调用 AGSL。
        if (shaderFailed) return;
        boolean agsl = Build.VERSION.SDK_INT >= 33 && canvas.isHardwareAccelerated();
        if (Build.VERSION.SDK_INT >= 33 && !agsl) return;
        View panel = findPanel();
        if (panel == null || getWidth() <= 0 || getHeight() <= 0 || !mapToPanel(panel)) return;
        try {
            Backdrop background = backdrop(panel, explicitBackground != null ? explicitBackground : panel.getBackground());
            if (background == null) return;
            float w = getWidth(), h = getHeight();
            // 在原有绘制区域内预留扩张空间，不改变布局、触摸范围或父容器裁剪。
            // 按下时玻璃从较厚的小透镜摊成更宽、更薄的液滴；文字不随之拉伸。
            float shortSide = Math.min(w, h);
            float dp = getResources().getDisplayMetrics().density;
            float p = clamp(pressure, 0f, 1f);
            float restInset = Math.min(restInsetDp * dp, shortSide * .085f);
            // 保留抗锯齿空间，但不让最小边距超过静止内缩。
            float edge = Math.min(restInset, Math.min(1f, shortSide * .025f));
            float spread = Math.max(0f, restInset - edge);
            float inset = restInset - spread * pressure;
            // 向触点方向轻微流动，且始终留在按键自身区域内。
            float drift = Math.min(spread * .22f * p, Math.max(0f, inset - edge));
            float dx = (touchX - .5f) * 2f * drift;
            float dy = (touchY - .5f) * 2f * drift;
            inset = Math.max(edge, inset);
            shape.set(inset + dx, inset + dy, w - inset + dx, h - inset + dy);
            float maxRadius = Math.min(shape.width(), shape.height()) * .5f;
            float radiusScale = 1f + .14f * pressure;
            for (int i = 0; i < drawCornerRadii.length; i++)
                drawCornerRadii[i] = Math.min(maxRadius, cornerRadii[i] * radiusScale);
            float faceTint = Math.min(1f, tint + (isSelected() ? .06f : 0f));
            if (agsl) {
                if (renderer == null) renderer = new GlassRenderer();
                renderer.draw(canvas, background, inverse, shape, drawCornerRadii, refraction,
                        faceTint, pressure, wavePhase, touchX * w, touchY * h,
                        bevel, thickness, ior, highlight, innerShadow, cornerPower, pressDepth, softness, edgeSmoothness, surfaceColor());
            } else {
                if (compatRenderer == null) compatRenderer = new CompatGlassRenderer();
                compatRenderer.draw(canvas, background, inverse, shape, drawCornerRadii, refraction,
                        faceTint, pressure, touchX * w, touchY * h, bevel, thickness,
                        ior, highlight, innerShadow, pressDepth, softness, edgeSmoothness, surfaceColor());
            }
        } catch (RuntimeException e) {
            shaderFailed = true;
            renderer = null;
            Log.w(TAG, "玻璃渲染不可用，回退普通按键", e);
        }
    }

    /**
     * 原生预览 TextView：只在文字前绘制玻璃，不改变布局、动画、触摸及显示层级。
     * 背景不可取得的区域保留原生 Drawable，不把原键的颜色搬到气泡位置。
     */
    public static final class GlassPreview extends TextView {
        private final Rect visible = new Rect();
        private final RectF lens = new RectF();
        private final RectF region = new RectF();
        private final Matrix previewToGlobal = new Matrix();
        private final Matrix globalToPreview = new Matrix();
        private final Matrix panelToGlobal = new Matrix();
        private final Matrix panelToPreview = new Matrix();
        private final Path panelClip = new Path();
        private final Path ancestorClip = new Path();
        private final Matrix ancestorToPreview = new Matrix();
        private final float[] cornerRadii;
        private final float bend, tint, bevel, thickness, ior;
        private final float highlight, shadow, power, softness, edgeSmoothness;
        private final int backgroundColor;
        private GlassRenderer previewRenderer;
        private CompatGlassRenderer compatPreview;
        private boolean failed;
        private WeakReference<View> previewRoot;

        public GlassPreview(Context context, Style style) {
            super(context);
            float dp = getResources().getDisplayMetrics().density;
            float radius = Math.max(0, style.getFloat("corner_radius", style.getFloat("round_corner", 16))) * dp;
            float[] configuredRadii = Style.readCornerRadii(style.get("corner_radii"), dp);
            cornerRadii = configuredRadii == null ? new float[8] : configuredRadii;
            if (configuredRadii == null) setUniformCornerRadii(cornerRadii, radius);
            bend = Math.max(0, style.getFloat("glass_refraction", 32)) * dp;
            tint = clamp(style.getFloat("glass_tint", .025f), 0, 1);
            bevel = clamp(style.getFloat("glass_bevel", 14), 1, 24) * dp;
            thickness = clamp(style.getFloat("glass_thickness", 15), 0, 32) * dp;
            ior = clamp(style.getFloat("glass_ior", 1.46f), 1, 2.5f);
            highlight = clamp(style.getFloat("glass_highlight", .20f), 0, 1);
            shadow = clamp(style.getFloat("glass_inner_shadow", .045f), 0, 1);
            power = clamp(style.getFloat("glass_corner_power", 3.5f), 2, 6);
            softness = clamp(style.getFloat("glass_softness", .10f), 0, 1);
            edgeSmoothness = clamp(style.getFloat("glass_edge_smoothness", 0), 0, 1);
            backgroundColor = solidBackground(style.get("background"), Color.TRANSPARENT);
        }

        @Override protected void onDraw(Canvas canvas) {
            // View 已绘制样式背景；仅覆盖有可用纹理的部分，文字最后绘制。
            if (!failed && (Build.VERSION.SDK_INT < 33 || canvas.isHardwareAccelerated()) && getWidth() > 0 && getHeight() > 0) {
                try {
                    previewToGlobal.reset();
                    mapGlobal(this, previewToGlobal);
                    // 放大预览时，采样中心保持在当前显示位置，但采样范围
                    // 使用未放大的视图尺寸。View 自身的缩放会把该区域放大，
                    // AGSL 再按局部坐标折射；无需裁剪或创建新的 Bitmap。
                    // 仅抵消大于 1 的缩放，入场缩小时仍按原位置采样。
                    float zoomX = Math.max(1f, getScaleX());
                    float zoomY = Math.max(1f, getScaleY());
                    previewToGlobal.preScale(1f / zoomX, 1f / zoomY,
                            getWidth() * .5f, getHeight() * .5f);
                    if (previewToGlobal.invert(globalToPreview)) {
                        lens.set(0, 0, getWidth(), getHeight());
                        drawPanels(canvas, getRootView());
                    }
                } catch (RuntimeException e) {
                    failed = true;
                    previewRenderer = null;
                    Log.w(TAG, "预览玻璃不可用，保留原生预览背景", e);
                }
            }
            super.onDraw(canvas);
        }

        private void drawPanels(Canvas canvas, View view) {
            if (view.getVisibility() != VISIBLE || view.getAlpha() <= 0f) return;
            boolean panel = view instanceof KeyboardView || PANEL_SETTINGS.containsKey(view)
                    || (view instanceof LiquidGlassFrameLayout
                        && ((LiquidGlassFrameLayout) view).backdropPanel);
            if (panel) {
                drawPanel(canvas, view);
                // 只采样底板，不采样文字、其他按键或预览自身，避免递归反馈。
                return;
            }
            if (view instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) view;
                for (int i = 0; i < group.getChildCount(); i++) {
                    drawPanels(canvas, group.getChildAt(i));
                }
            }
        }

        private void drawPanel(Canvas canvas, View panel) {
            if (panel.getBackground() == null || !panel.getLocalVisibleRect(visible)) return;
            panelToGlobal.reset();
            mapGlobal(panel, panelToGlobal);
            // 面板纹理 -> 全局坐标 -> 预览采样坐标；放大部分已由上方矩阵抵消。
            panelToPreview.setConcat(globalToPreview, panelToGlobal);
            region.set(visible);
            panelToPreview.mapRect(region);
            if (!RectF.intersects(lens, region)) return;

            Backdrop background = backdrop(panel, panel.getBackground());
            if (background == null) return;
            // 裁剪与纹理使用同一采样矩阵，跨区域仍分区绘制；缺失区域保留原生背景。
            panelClip.reset();
            region.set(visible);
            panelClip.addRect(region, Path.Direction.CW);
            panelClip.transform(panelToPreview);
            int saved = canvas.save();
            try {
                if (!canvas.clipPath(panelClip)) return;
                if (!RoundedLayout.clipAncestors(canvas, panel, globalToPreview, ancestorClip, ancestorToPreview)) return;
                if (Build.VERSION.SDK_INT >= 33) {
                    if (previewRenderer == null) previewRenderer = new GlassRenderer();
                    previewRenderer.draw(canvas, background, panelToPreview, lens, cornerRadii, bend, tint,
                            0f, 1f, lens.centerX(), lens.centerY(), bevel, thickness,
                            ior, highlight, shadow, power, 0f, softness, edgeSmoothness, backgroundColor);
                } else {
                    if (compatPreview == null) compatPreview = new CompatGlassRenderer();
                    compatPreview.draw(canvas, background, panelToPreview, lens, cornerRadii, bend, tint,
                            0f, lens.centerX(), lens.centerY(), bevel, thickness,
                            ior, highlight, shadow, 0f, softness, edgeSmoothness, backgroundColor);
                }
            } finally {
                canvas.restoreToCount(saved);
            }
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            failed = false;
            previewRoot = observeRoot(this);
            invalidate();
        }

        @Override protected void onDetachedFromWindow() {
            unobserveRoot(previewRoot);previewRoot = null;
            previewRenderer = null;
            compatPreview = null;
            super.onDetachedFromWindow();
        }
    }

    /** Include external preview anchors as well as regular View transforms. */
    private static void mapGlobal(View view, Matrix out) {
        ViewCoordinates.toGlobal(view, out);
    }

    /**
     * 低版本伪玻璃：共享背景纹理的局部透镜放大 + 柔化 + 宽幅方向性光泽。
     * 不使用 RuntimeShader、RenderEffect 或逐键 Bitmap；并非逐像素 Snell 折射。
     */
    private static final class CompatGlassRenderer {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Path roundedPath = new Path();
        private final float[] insetRadii = new float[8];
        private final Matrix mapping = new Matrix();
        private final Matrix lighting = new Matrix();
        private final RectF rim = new RectF();
        private Bitmap sharpBitmap, softBitmap;
        private BitmapShader sharp, soft;
        // 归一化环境光方向；宽幅光泽由数层低透明度曲面带叠加，不使用硬白边。
        private final LinearGradient light = new LinearGradient(0, 0, 1, 1,
                new int[]{0xFFFFFFFF, 0x18FFFFFF, 0x00FFFFFF, 0xA0FFFFFF},
                new float[]{0f, .38f, .65f, 1f}, Shader.TileMode.CLAMP);
        private final LinearGradient shade = new LinearGradient(0, 0, 1, 1,
                new int[]{0x00000000, 0x00000000, 0xA0000000},
                new float[]{0f, .45f, 1f}, Shader.TileMode.CLAMP);

        private void mapTexture(BitmapShader shader, Bitmap bitmap, Backdrop bg,
                                Matrix panelToLocal, float zoom, float cx, float cy,
                                float dx, float dy) {
            mapping.set(panelToLocal);
            mapping.preScale((float) bg.width / bitmap.getWidth(),
                    (float) bg.height / bitmap.getHeight());
            mapping.postScale(zoom, zoom, cx, cy);
            mapping.postTranslate(dx, dy);
            shader.setLocalMatrix(mapping);
        }

        void draw(Canvas canvas, Backdrop bg, Matrix panelToLocal, RectF rect, float[] radii,
                  float bend, float tint, float pressure, float touchX, float touchY,
                  float bevel, float thickness, float ior, float highlight,
                  float shadow, float pressDepth, float softness, float edgeSmoothness, int surfaceColor) {
            float size = Math.min(rect.width(), rect.height());
            if (size <= 0f) return;
            float p = clamp(pressure, 0f, 1f);
            float cx = rect.centerX(), cy = rect.centerY();
            // 厚度变薄时仍保留大部分透镜放大；偏心触点带动背景轻微流动。
            float optical = clamp((ior - 1f) / .46f, 0f, 2f)
                    * clamp(thickness / Math.max(1f, size), 0f, 1f);
            float amount = clamp(bend / Math.max(1f, size) * optical * .85f, 0f, .55f);
            float zoom = 1f + amount * (1f - p * pressDepth * .35f);
            float dx = clamp((touchX - cx) * p * amount * .22f, -size * .06f, size * .06f);
            float dy = clamp((touchY - cy) * p * amount * .22f, -size * .06f, size * .06f);
            if (sharpBitmap != bg.bitmap) {
                sharpBitmap = bg.bitmap;
                sharp = new BitmapShader(sharpBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            }
            mapTexture(sharp, sharpBitmap, bg, panelToLocal, zoom, cx, cy, dx, dy);
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(sharp); paint.setAlpha(255);
            drawRounded(canvas, rect, radii, 0, paint);
            if (softness > .001f) {
                if (softBitmap != bg.soft) {
                    softBitmap = bg.soft;
                    soft = new BitmapShader(softBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                }
                mapTexture(soft, softBitmap, bg, panelToLocal, zoom, cx, cy, dx, dy);
                paint.setShader(soft); paint.setAlpha(Math.round(255 * softness * .65f));
                drawRounded(canvas, rect, radii, 0, paint);
            }
            // Color the refracted image before white tint, lighting and text.
            paint.setShader(null); paint.setColor(surfaceColor);
            if (Color.alpha(surfaceColor) != 0) drawRounded(canvas, rect, radii, 0, paint);
            paint.setColor(Color.WHITE);
            paint.setAlpha(Math.round(255 * tint));
            drawRounded(canvas, rect, radii, 0, paint);
            // 光泽带随曲面宽度及摊展变化，边缘向中心渐弱。
            float band = Math.min(size * .22f, Math.max(.5f, bevel * (1f + .12f * p)));
            lighting.setScale(rect.width(), rect.height());
            lighting.postTranslate(rect.left, rect.top);
            light.setLocalMatrix(lighting); shade.setLocalMatrix(lighting);
            paint.setStyle(Paint.Style.STROKE);
            float legacy = 1f - edgeSmoothness;
            if (shadow > .001f) {
                rim.set(rect); rim.inset(band * .75f, band * .75f);
                paint.setShader(shade); paint.setStrokeWidth(band * .75f);
                paint.setAlpha(Math.round(255 * shadow * .65f * legacy));
                drawRounded(canvas, rim, radii, band * .75f, paint);
            }
            if (highlight > .001f) {
                paint.setShader(light);
                for (int i = 3; i >= 1; i--) {
                    float width = band * i / 3f;
                    rim.set(rect); rim.inset(width * .5f, width * .5f);
                    paint.setStrokeWidth(width);
                    paint.setAlpha(Math.round(255 * highlight * (.32f + .04f * p) * legacy));
                    drawRounded(canvas, rim, radii, width * .5f, paint);
                }
            }
            if (edgeSmoothness > .001f) {
                // Older Android approximates the continuous lens with broad, fading lighting.
                // Disjoint thin bands replace the three stepped rings; no per-key bitmap is made.
                float span = size * .5f;
                int bands = Math.min(32, Math.max(1, (int) Math.ceil(span)));
                float step = span / bands;
                for (int i = 0; i < bands; i++) {
                    float u = (i + .5f) / bands;
                    float fade = 1f - u*u*u*(u*(u*6f-15f)+10f);
                    float inset = (i + .5f) * step;
                    rim.set(rect); rim.inset(inset, inset);
                    paint.setStrokeWidth(step);
                    paint.setShader(shade);
                    paint.setAlpha(Math.round(255 * shadow * .45f * edgeSmoothness * fade));
                    drawRounded(canvas, rim, radii, inset, paint);
                    paint.setShader(light);
                    paint.setAlpha(Math.round(255 * highlight * (.55f + .06f*p) * edgeSmoothness * fade));
                    drawRounded(canvas, rim, radii, inset, paint);
                }
            }
            paint.setShader(null); paint.setAlpha(255); paint.setStyle(Paint.Style.FILL);
        }

        private void drawRounded(Canvas canvas, RectF rect, float[] radii, float inset, Paint paint) {
            for (int i = 0; i < insetRadii.length; i++) insetRadii[i] = Math.max(0, radii[i] - inset);
            roundedPath.reset();
            roundedPath.addRoundRect(rect, insetRadii, Path.Direction.CW);
            canvas.drawPath(roundedPath, paint);
        }
    }

    /** API 33 专用实现隔离，避免旧系统加载 RuntimeShader。 */
    @TargetApi(33)
    private static final class GlassRenderer {
        // 厚度场、折射与柔和光学边缘。
        private static final String AGSL =
                "uniform shader backdrop;\n" +
                "uniform shader softBackdrop;\n" +
                "uniform float4 bounds;\n" +
                "uniform float4 radiiX, radiiY;\n" +
                "uniform float bend, tint, pressure, phase;\n" +
                "uniform float2 touch;\n" +
                "uniform float4 optics;\n" +
                "uniform float4 material;\n" +
                "uniform float edgeSmoothness;\n" +
                "uniform float4 surfaceColor;\n" +
                "// 连续曲率圆角：p 范数近似超椭圆角，直边保持平直。\n" +
                "float sdf(float2 p) {\n" +
                "  float2 delta = p - (bounds.xy + bounds.zw)*0.5;\n" +
                "  float2 halfSize = (bounds.zw-bounds.xy)*0.5;\n" +
                "  float rx = delta.y < 0.0 ? (delta.x < 0.0 ? radiiX.x : radiiX.y) : (delta.x < 0.0 ? radiiX.w : radiiX.z);\n" +
                "  float ry = delta.y < 0.0 ? (delta.x < 0.0 ? radiiY.x : radiiY.y) : (delta.x < 0.0 ? radiiY.w : radiiY.z);\n" +
                "  float2 r = float2(rx,ry);\n" +
                "  float2 q = abs(delta) - halfSize + r;\n" +
                "  float2 v = max(q, float2(0.0));\n" +
                "  float power = material.y;\n" +
                "  float cornerScale = min(r.x,r.y);\n" +
                "  float2 normalized = v/max(r,float2(0.001));\n" +
                "  float scale = max(max(normalized.x,normalized.y),0.001);\n" +
                "  float2 u = normalized/scale;\n" +
                "  float curved = scale*pow(pow(u.x,power)+pow(u.y,power),1.0/power)*cornerScale;\n" +
                "  if (cornerScale <= 0.001) curved = length(v);\n" +
                "  return curved + min(max(q.x,q.y),0.0) - cornerScale;\n" +
                "}\n" +
                "half4 main(float2 p) {\n" +
                "  float d = sdf(p);\n" +
                "  float coverage = 1.0-smoothstep(-0.75,0.75,d);\n" +
                "  if (coverage <= 0.0) return half4(0.0);\n" +
                "  float2 center = (bounds.xy+bounds.zw)*0.5;\n" +
                "  float2 halfSize = (bounds.zw-bounds.xy)*0.5;\n" +
                "  float squeeze = clamp(pressure,-0.15,1.0);\n" +
                "  float push = clamp(squeeze,0.0,1.0);\n" +
                "  float bevel = max(1.0,min(optics.x*(1.0+0.12*push),min(halfSize.x,halfSize.y)*0.96));\n" +
                "  float u = clamp(-d/bevel,0.0,1.0);\n" +
                "  // 五次平滑过渡：肩部两端的一阶、二阶导数均连续。\n" +
                "  float shoulder = 1.0-u*u*u*(u*(u*6.0-15.0)+10.0);\n" +
                "  // 扩大法线差分范围并保留梯度长度，减轻中轴处方向突变。\n" +
                "  float e = max(0.75,bevel*0.18);\n" +
                "  float2 grad = float2(sdf(p+float2(e,0))-sdf(p-float2(e,0)),sdf(p+float2(0,e))-sdf(p-float2(0,e)))/(2.0*e);\n" +
                "  float2 n = grad/max(1.0,length(grad));\n" +
                "  // 几何厚度可变薄，光学曲率保留足够下限；不重复乘多个衰减系数。\n" +
                "  float depth = optics.y*(1.0-squeeze*material.z);\n" +
                "  float opticalDepth = mix(depth,optics.y,0.55);\n" +
                "  float slope = opticalDepth/bevel*1.35*shoulder;\n" +
                "  // 平缓的全域透镜法线，不在肩部边界突然切换放大率。\n" +
                "  float2 dome = (p-center)/max(halfSize,float2(1.0));\n" +
                "  float2 domeNormal = dome*(0.22+0.08*push);\n" +
                "  // Global polynomial dome: continuous derivatives across the whole face.\n" +
                "  // At 1 there is no bevel/plane junction or distance-field medial seam.\n" +
                "  float2 lensNormal = opticalDepth*dome/max(halfSize,float2(1.0))*(0.65+1.35*dome*dome);\n" +
                "  float lensRim = clamp(length(lensNormal)*0.65,0.0,1.0);\n" +
                "  float2 delta = p-touch;\n" +
                "  float size = max(1.0,min(bounds.z-bounds.x,bounds.w-bounds.y));\n" +
                "  float dist = length(delta);\n" +
                "  float dent = exp(-dot(delta,delta)/(size*size*0.18));\n" +
                "  float2 surface = mix(n*slope+domeNormal,lensNormal,edgeSmoothness) + squeeze*dent*delta/size*1.2;\n" +
                "  float3 normal = normalize(float3(surface,1.0));\n" +
                "  float eta = 1.0/optics.z;\n" +
                "  float c = normal.z;\n" +
                "  float k = sqrt(max(0.0,1.0-eta*eta*(1.0-c*c)));\n" +
                "  float3 ray = float3(0,0,-eta)+(eta*c-k)*normal;\n" +
                "  // 同一连续法线场驱动背景折射，按压时保留透镜放大。\n" +
                "  float2 offset = ray.xy/max(0.1,-ray.z)*bend*2.2;\n" +
                "  offset -= (p-center)*(0.12-0.025*push);\n" +
                "  // 触点凹陷和向外传播的阻尼波；松手后随回弹消失。\n" +
                "  float ring = dist/size-phase*1.35;\n" +
                "  float ripple = sin(ring*19.0)*exp(-ring*ring*15.0)*(1.0-clamp(phase,0.0,1.0));\n" +
                "  offset += delta/size*bend*(squeeze*dent*0.72 + ripple*abs(squeeze)*0.16);\n" +
                "  float2 sampleAt = p+offset;\n" +
                "  half4 sharp = backdrop.eval(sampleAt);\n" +
                "  half4 soft = softBackdrop.eval(sampleAt);\n" +
                "  float opticalRim = mix(shoulder,lensRim,edgeSmoothness);\n" +
                "  half4 base = mix(sharp,soft,half(material.w*(0.30+0.50*opticalRim)*(1.0-0.25*push)));\n" +
                "  half colorAlpha = half(surfaceColor.a);\n" +
                "  base = half4(half3(surfaceColor.rgb)*colorAlpha + base.rgb*(half(1.0)-colorAlpha), colorAlpha+base.a*(half(1.0)-colorAlpha));\n" +
                "  // 方向性反射、宽幅曲面高光和内侧光学暗部，不绘制硬白边。\n" +
                "  float f0 = (optics.z-1.0)/(optics.z+1.0);\n" +
                "  f0 *= f0;\n" +
                "  float fresnel = f0+(1.0-f0)*pow(1.0-c,5.0);\n" +
                "  // 光泽随曲面流动：宽幅渐隐，避免固定亮环与暗环分割中心。\n" +
                "  float2 lightNormal = mix(n,lensNormal/max(1.0,length(lensNormal)),edgeSmoothness);\n" +
                "  float light = dot(lightNormal,float2(-0.6,-0.8));\n" +
                "  float rim = mix(shoulder*(0.55+0.45*smoothstep(0.0,0.24,u)),lensRim,edgeSmoothness);\n" +
                "  float inner = mix(4.0*shoulder*(1.0-shoulder),lensRim*0.45,edgeSmoothness);\n" +
                "  float glint = optics.w*(rim*(0.34+0.66*max(light,0.0))+fresnel*0.35)*(1.0+0.12*push);\n" +
                "  float shade = material.x*inner*(0.40+0.60*max(-light,0.0));\n" +
                "  // AGSL 输出预乘 alpha，保证轮廓抗锯齿及透明背景正确合成。\n" +
                "  half alpha = half(clamp(base.a+tint*(1.0-base.a),0.0,1.0));\n" +
                "  half3 rgb = base.rgb*half(1.0-shade);\n" +
                "  rgb = mix(rgb,half3(alpha),half(clamp(tint+glint,0.0,0.85)));\n" +
                "  return half4(clamp(rgb,half3(0.0),half3(alpha)),alpha)*half(coverage);\n" +
                "}\n";
        private final RuntimeShader shader = new RuntimeShader(AGSL);
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Matrix lastMatrix = new Matrix();
        private final Matrix textureMatrix = new Matrix();
        private Bitmap lastBitmap;
        private BitmapShader texture, softTexture;

        void draw(Canvas canvas, Backdrop background, Matrix matrix, RectF rect, float[] radii,
                  float bend, float tint, float pressure, float phase, float x, float y,
                  float bevel, float thickness, float ior, float highlight,
                  float shadow, float power, float pressDepth, float softness, float edgeSmoothness, int surfaceColor) {
            Bitmap bitmap = background.bitmap;
            if (bitmap != lastBitmap || !matrix.equals(lastMatrix)) {
                if (bitmap != lastBitmap) {
                    texture = new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                    softTexture = new BitmapShader(background.soft, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                    texture.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
                    softTexture.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
                }
                // 低分辨率动态纹理映射回面板原始坐标，不改变折射位移尺度。
                textureMatrix.set(matrix);
                textureMatrix.preScale((float) background.width / bitmap.getWidth(),
                        (float) background.height / bitmap.getHeight());
                texture.setLocalMatrix(textureMatrix);
                shader.setInputShader("backdrop", texture);
                softTexture.setLocalMatrix(textureMatrix);
                shader.setInputShader("softBackdrop", softTexture);
                lastBitmap = bitmap;
                lastMatrix.set(matrix);
            }
            shader.setFloatUniform("bounds", rect.left, rect.top, rect.right, rect.bottom);
            shader.setFloatUniform("radiiX", radii[0], radii[2], radii[4], radii[6]);
            shader.setFloatUniform("radiiY", radii[1], radii[3], radii[5], radii[7]);
            shader.setFloatUniform("bend", bend);
            shader.setFloatUniform("tint", tint);
            shader.setFloatUniform("pressure", pressure);
            shader.setFloatUniform("phase", phase);
            shader.setFloatUniform("touch", x, y);
            shader.setFloatUniform("optics", bevel, thickness, ior, highlight);
            shader.setFloatUniform("material", shadow, power, pressDepth, softness);
            shader.setFloatUniform("edgeSmoothness", edgeSmoothness);
            shader.setFloatUniform("surfaceColor", Color.red(surfaceColor) / 255f,
                    Color.green(surfaceColor) / 255f, Color.blue(surfaceColor) / 255f,
                    Color.alpha(surfaceColor) / 255f);
            paint.setShader(shader);
            // 轮廓由着色器覆盖率决定，不再叠加标准圆角裁剪。
            canvas.drawRect(rect.left - 1, rect.top - 1, rect.right + 1, rect.bottom + 1, paint);
        }
    }
}
