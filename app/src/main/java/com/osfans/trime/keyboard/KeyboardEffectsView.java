/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.keyboard;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import com.osfans.trime.Config;
import com.osfans.trime.theme.Style;
import com.osfans.trime.theme.ThemeManager;
import com.osfans.trime.ui.RoundedLayout;
import com.osfans.trime.ui.ViewCoordinates;

import java.util.EnumMap;
import java.util.Map;
import java.util.Random;

/** Window-sized, touch-transparent particle layer shared by all keyboard modes. */
public final class KeyboardEffectsView extends View {
    public enum Effect { SNOW, RAIN, STARLIGHT, METEOR, FIREFLY, SAKURA }
    private static final String[] TOGGLES = {
            "keyboard_effect_snow", "keyboard_effect_rain", "keyboard_effect_starlight",
            "keyboard_effect_meteor", "keyboard_effect_firefly", "keyboard_effect_sakura",
            "keyboard_effect_fullscreen"
    };
    private static final Effect[] EFFECTS = Effect.values();
    private static final String[] STYLE_NAMES = {"snow", "rain", "starlight", "meteor", "firefly", "sakura"};
    private static final int[] BASE_COUNTS = {44, 34, 22, 3, 18, 20};
    private static final int[] BASE_COLORS = KeyboardEffectConfig.COLORS;

    private static final class Particle {
        float x, y, size, phase, angle, angularSpeed, impulseX, impulseY;
        float age, wait, rippleAge = 2f, rippleX, rippleY;
    }
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path leaf = new Path();
    private final Path clipPath = new Path();
    private final Matrix globalToLayer = new Matrix(), viewportToLayer = new Matrix();
    private final Matrix transformScratch = new Matrix();
    private final RectF simulationBounds = new RectF(), lastBounds = new RectF();
    private final EnumMap<Effect, Particle[]> particles = new EnumMap<>(Effect.class);
    private final EnumMap<Effect, Integer> effectColors = new EnumMap<>(Effect.class);
    private final EnumMap<Effect, Float> effectSpeeds = new EnumMap<>(Effect.class);
    private final EnumMap<Effect, Float> effectSizes = new EnumMap<>(Effect.class);
    private final Random random = new Random(0x5452494dL);
    private View viewport;
    private boolean[] enabled = new boolean[Effect.values().length];
    private boolean fullscreen, disturbance, available = true, running;
    private float density = .55f, speed = 1f, wind, opacity = .7f;
    private float disturbanceRadius = 126f, disturbanceStrength = 145f;
    private int frameRate = 30;
    private long lastFrame, startedAt;
    private boolean disposed, boundsInitialized;

    public KeyboardEffectsView(Context context) {
        super(context);
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeWidth(px(1.4f));
        refreshStyle();
    }

    public static String[] toggleNames() { return TOGGLES.clone(); }
    public static boolean isToggle(String name) {
        if (name == null) return false;
        for (String value : TOGGLES) if (value.equals(name)) return true;
        return false;
    }
    public static boolean isParticleToggle(String name) { return isToggle(name) && !name.endsWith("fullscreen"); }

    public void setViewport(View view) { viewport = view; updateAnimation(); invalidate(); }

    public void setAvailable(boolean value) {
        if (available == value) return;
        available = value;
        updateAnimation();
        invalidate();
    }

    public void refreshStyle() {
        Style root = ThemeManager.getStyle().getStyle("keyboard_effects");
        fullscreen = Config.getKeyboardEffectEnabled("keyboard_effect_fullscreen", root.getBoolean("fullscreen", false));
        disturbance = root.getBoolean("touch_disturbance", true);
        disturbanceRadius = clamp(root.getFloat("touch_radius",126f),16f,360f);
        disturbanceStrength = clamp(root.getFloat("touch_strength",145f),0f,600f);
        density = clamp(root.getFloat("density", .55f), 0f, 2f);
        speed = clamp(root.getFloat("speed", 1f), .1f, 3f);
        wind = clamp(root.getFloat("wind", .10f), -1f, 1f);
        opacity = clamp(root.getFloat("opacity", .72f), 0f, 1f);
        frameRate = (int) clamp(root.getFloat("frame_rate", 30), 15, 45);
        for (int i = 0; i < EFFECTS.length; i++) {
            Effect effect = EFFECTS[i];
            Style face = root.getStyle(STYLE_NAMES[i]);
            enabled[i] = Config.getKeyboardEffectEnabled(TOGGLES[i], face.getBoolean("enabled", false));
            effectColors.put(effect, face.getColor("color", BASE_COLORS[i]));
            effectSpeeds.put(effect, clamp(face.getFloat("speed", 1f), .1f, 3f));
            effectSizes.put(effect, clamp(face.getFloat("size", defaultSize(effect)), .4f, 18f));
        }
        rebuildParticles();
        updateAnimation();
        invalidate();
    }

    private float defaultSize(Effect effect) {
        switch (effect) {
            case RAIN: return 2.2f;
            case STARLIGHT: return 2.2f;
            case METEOR: return 2.2f;
            case FIREFLY: return 3.2f;
            case SAKURA: return 6.4f;
            default: return 2.5f;
        }
    }
    private static float clamp(float value, float min, float max) {
        return Float.isNaN(value) || Float.isInfinite(value) ? min : Math.max(min, Math.min(max, value));
    }
    private float px(float value) { return value * getResources().getDisplayMetrics().density; }

    private void rebuildParticles() {
        particles.clear();
        int requested = 0;
        for(int i=0;i<EFFECTS.length;i++)if(enabled[i])requested+=Math.max(1,Math.round(BASE_COUNTS[i]*density));
        float budget = requested > 180 ? 180f/requested : 1f;
        for (int i = 0; i < EFFECTS.length; i++) {
            if (!enabled[i]) continue;
            Effect effect = EFFECTS[i];
            int count = Math.max(1,(int)(BASE_COUNTS[i]*density*budget));
            if (density <= 0f) count = 0;
            Particle[] set = new Particle[count];
            for (int j = 0; j < count; j++) {
                Particle p = new Particle();
                p.phase = random.nextFloat() * (float) (Math.PI * 2);
                p.angle = random.nextFloat() * 360f;
                p.angularSpeed = (random.nextFloat() - .5f) * 125f;
                p.size = px(effectSizes.get(effect))*(.75f+random.nextFloat()*.5f);
                if (effect == Effect.METEOR) p.wait = random.nextFloat() * 2.5f;
                set[j] = p;
            }
            particles.put(effect, set);
        }
        boundsInitialized = false;
        updateSimulationBounds(true);
    }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        if (width <= 0 || height <= 0) return;
        boundsInitialized = false;
        updateSimulationBounds(true);
    }

    private void randomize(Particle p, Effect effect, RectF bounds, boolean scatter) {
        p.x = bounds.left + random.nextFloat() * Math.max(1f, bounds.width());
        p.y = scatter ? bounds.top + random.nextFloat() * Math.max(1f, bounds.height())
                : bounds.top - random.nextFloat() * Math.max(px(10), bounds.height() * .25f);
        p.impulseX = p.impulseY = 0;
        p.phase = random.nextFloat() * (float) (Math.PI * 2);
        if(scatter)p.rippleAge = 2f;
        if (effect == Effect.METEOR) {
            p.age = -p.wait;
            p.x = bounds.left + bounds.width() * (.45f + random.nextFloat() * .65f);
            p.y = bounds.top - p.size * (2 + random.nextFloat() * 8);
        }
    }

    private boolean active() {
        if (disposed || particles == null || opacity <= 0 || !available || !isAttachedToWindow()
                || getWindowVisibility() != VISIBLE || !isShown()) return false;
        if (!fullscreen && (viewport == null || viewport.getVisibility() != VISIBLE || !viewport.isShown())) return false;
        for (Particle[] set : particles.values()) if (set.length > 0) return true;
        return false;
    }

    private void updateAnimation() {
        if (disposed || particles == null || frame == null) return;
        boolean shouldRun = active();
        if (!shouldRun) { running = false; removeCallbacks(frame); lastFrame = 0; return; }
        if (!running) { running = true; lastFrame = android.os.SystemClock.uptimeMillis(); startedAt = lastFrame; post(frame); }
    }
    private final Runnable frame = new Runnable() {
        @Override public void run() {
            if (!running || !active()) { updateAnimation(); return; }
            invalidate();
            postDelayed(this, Math.max(22, 1000 / frameRate));
        }
    };

    /** Called by the parent dispatcher as a passive observer; never consumes the event. */
    public void observeTouch(MotionEvent event) {
        if (!disturbance || disturbanceStrength <= 0 || !active()) return;
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_MOVE) {
            long now = android.os.SystemClock.uptimeMillis();
            if (action == MotionEvent.ACTION_MOVE && now - lastTouch < 42) return;
            if (!updateSimulationBounds(false)) return;
            int first = action == MotionEvent.ACTION_POINTER_DOWN ? event.getActionIndex() : 0;
            int end = action == MotionEvent.ACTION_MOVE ? event.getPointerCount() : first + 1;
            boolean changed = false;
            for (int i = first; i < end; i++) {
                float x = event.getX(i), y = event.getY(i);
                if (action == MotionEvent.ACTION_MOVE && event.getPointerCount() == 1
                        && Math.abs(x - lastTouchX) + Math.abs(y - lastTouchY) <= px(12)) continue;
                pushParticles(x, y, action == MotionEvent.ACTION_MOVE ? .72f : 1f);
                lastTouchX = x; lastTouchY = y;
                changed = true;
            }
            if (changed) { lastTouch = now; invalidate(); }
        }
    }
    private long lastTouch;
    private float lastTouchX, lastTouchY;

    /** One immediate radial impulse: the particles themselves are the touch feedback. */
    private void pushParticles(float x, float y, float scale) {
        float radius = px(disturbanceRadius);
        float maximumImpulse = px(disturbanceStrength) * 2f;
        for (Map.Entry<Effect, Particle[]> entry : particles.entrySet()) {
            for (Particle p : entry.getValue()) {
                if (entry.getKey() == Effect.METEOR && p.age < 0) continue;
                float dx = p.x - x, dy = p.y - y;
                float distance = (float) Math.hypot(dx, dy);
                if (distance >= radius) continue;
                float nx = distance > .001f ? dx / distance : (float) Math.cos(p.phase);
                float ny = distance > .001f ? dy / distance : (float) Math.sin(p.phase);
                float impulse = maximumImpulse * scale * (1f - distance / radius);
                p.x += nx * impulse * .05f;
                p.y += ny * impulse * .05f;
                p.impulseX += nx * impulse;
                p.impulseY += ny * impulse;
                float velocity = (float) Math.hypot(p.impulseX, p.impulseY);
                if (velocity > maximumImpulse) {
                    p.impulseX *= maximumImpulse / velocity;
                    p.impulseY *= maximumImpulse / velocity;
                }
            }
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!active()) return;
        long now = android.os.SystemClock.uptimeMillis();
        float dt = lastFrame == 0 ? .033f : clamp((now - lastFrame) / 1000f, 0f, .06f);
        lastFrame = now;
        int save = canvas.save();
        float width = getWidth(), height = getHeight();
        if (width <= 0 || height <= 0) { canvas.restoreToCount(save); return; }
        if (!updateSimulationBounds(false)) { canvas.restoreToCount(save); return; }
        if (!fullscreen && !clipToViewport(canvas)) { canvas.restoreToCount(save); return; }
        long elapsed = now - startedAt;
        for (Map.Entry<Effect, Particle[]> entry : particles.entrySet()) {
            Effect effect = entry.getKey();
            for (Particle p : entry.getValue()) {
                updateParticle(p, effect, dt, elapsed);
                if (effect != Effect.METEOR || p.age >= 0) drawParticle(canvas, p, effect, elapsed);
            }
        }
        canvas.restoreToCount(save);
    }

    private boolean updateSimulationBounds(boolean force) {
        if (getWidth() <= 0 || getHeight() <= 0) return false;
        simulationBounds.set(0, 0, getWidth(), getHeight());
        if (!fullscreen) {
            if (viewport == null || viewport.getVisibility() != VISIBLE || !viewport.isShown()) return false;
            ViewCoordinates.toGlobal(this, globalToLayer);
            if (!globalToLayer.invert(globalToLayer)) return false;
            ViewCoordinates.toGlobal(viewport, viewportToLayer);
            viewportToLayer.postConcat(globalToLayer);
            simulationBounds.set(0, 0, viewport.getWidth(), viewport.getHeight());
            viewportToLayer.mapRect(simulationBounds);
            if(!simulationBounds.intersect(0, 0, getWidth(), getHeight()))simulationBounds.setEmpty();
        }
        if (simulationBounds.isEmpty()) return false;
        boolean changed = force || !boundsInitialized || Math.abs(simulationBounds.left - lastBounds.left) > px(1)
                || Math.abs(simulationBounds.top - lastBounds.top) > px(1)
                || Math.abs(simulationBounds.right - lastBounds.right) > px(1)
                || Math.abs(simulationBounds.bottom - lastBounds.bottom) > px(1);
        if (changed) {
            for (Map.Entry<Effect, Particle[]> entry : particles.entrySet()) {
                for (Particle p : entry.getValue()) {
                    if(force||!boundsInitialized||lastBounds.isEmpty())randomize(p,entry.getKey(),simulationBounds,true);
                    else {
                        p.x=simulationBounds.left+(p.x-lastBounds.left)*simulationBounds.width()/lastBounds.width();
                        p.y=simulationBounds.top+(p.y-lastBounds.top)*simulationBounds.height()/lastBounds.height();
                    }
                }
            }
            lastBounds.set(simulationBounds); boundsInitialized = true;
        }
        return true;
    }

    private boolean clipToViewport(Canvas canvas) {
        if (viewport == null) return false;
        clipPath.reset(); clipPath.addRect(0, 0, viewport.getWidth(), viewport.getHeight(), Path.Direction.CW);
        clipPath.transform(viewportToLayer);
        if (!canvas.clipPath(clipPath)) return false;
        return RoundedLayout.clipAncestors(canvas, viewport, globalToLayer, clipPath, transformScratch);
    }

    private void updateParticle(Particle p, Effect effect, float dt, long elapsed) {
        float localSpeed = speed * effectSpeeds.get(effect);
        float size = p.size;
        float previousY = p.y;
        switch (effect) {
            case SNOW:
                p.x += (wind * px(50) + (float) Math.sin(elapsed / 900.0 + p.phase) * px(23)) * localSpeed * dt;
                p.y += (px(34) + size * 1.8f) * localSpeed * dt;
                p.angle += p.angularSpeed * dt;
                break;
            case RAIN:
                p.x += wind * px(55) * localSpeed * dt;
                p.y += px(240) * localSpeed * dt;
                p.rippleAge += dt;
                break;
            case STARLIGHT:
                break;
            case METEOR:
                if (p.age < 0) { p.age += dt; if (p.age >= 0) spawnMeteor(p); break; }
                p.x -= px(210) * localSpeed * dt;
                p.y += px(270) * localSpeed * dt;
                p.age += dt;
                if (p.x < simulationBounds.left - size * 12 || p.y > simulationBounds.bottom + size * 12 || p.age > 1.6f) {
                    p.wait = random.nextFloat() * 3.5f + .6f; p.age = -p.wait;
                }
                break;
            case FIREFLY:
                p.x += ((float) Math.sin(elapsed / (1700.0 / localSpeed) + p.phase) * px(17) + wind * px(15)) * localSpeed * dt;
                p.y += (float) Math.cos(elapsed / (2100.0 / localSpeed) + p.phase) * px(12) * localSpeed * dt;
                break;
            case SAKURA:
                p.x += (wind * px(35) + (float) Math.sin(elapsed / 800.0 + p.phase) * px(34)) * localSpeed * dt;
                p.y += px(45) * localSpeed * dt;
                p.angle += p.angularSpeed * localSpeed * dt;
                break;
        }
        p.impulseX *= Math.pow(.90, dt * 30); p.impulseY *= Math.pow(.90, dt * 30);
        p.x += p.impulseX * dt; p.y += p.impulseY * dt;
        if (effect == Effect.SNOW || effect == Effect.RAIN || effect == Effect.SAKURA) {
            if (effect == Effect.RAIN && previousY <= simulationBounds.bottom && p.y > simulationBounds.bottom) {
                p.rippleX = p.x; p.rippleY = simulationBounds.bottom-px(3); p.rippleAge = 0;
            }
            if (p.y > simulationBounds.bottom + size * 12 || p.x < simulationBounds.left - size * 14 || p.x > simulationBounds.right + size * 14)
                randomize(p, effect, simulationBounds, false);
        }
        if (effect == Effect.FIREFLY) { p.x = clamp(p.x, simulationBounds.left + px(4), Math.max(simulationBounds.left + px(4), simulationBounds.right - px(4))); p.y = clamp(p.y, simulationBounds.top + px(4), Math.max(simulationBounds.top + px(4), simulationBounds.bottom - px(4))); }
    }

    private void spawnMeteor(Particle p) {
        p.x = simulationBounds.left + simulationBounds.width() * (.45f + random.nextFloat() * .65f);
        p.y = simulationBounds.top - p.size * (2 + random.nextFloat() * 8);
        p.phase = random.nextFloat() * 4500;
        p.age = 0;
    }

    private void drawParticle(Canvas canvas, Particle p, Effect effect, long elapsed) {
        int base = effectColors.get(effect);
        float alpha = ((base >>> 24) & 255) / 255f * opacity;
        int color = base | 0xff000000;
        paint.setColor(color); paint.setStyle(Paint.Style.FILL); paint.setStrokeWidth(1);
        switch (effect) {
            case SNOW:
                paint.setAlpha(Math.round(220 * alpha)); canvas.drawCircle(p.x, p.y, p.size * .48f, paint); break;
            case RAIN:
                paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(Math.max(px(1), p.size * .55f));
                paint.setStrokeCap(Paint.Cap.ROUND); paint.setAlpha(Math.round(150 * alpha));
                canvas.drawLine(p.x, p.y, p.x - px(6) * speed, p.y + p.size * 5, paint);
                if (p.rippleAge <= 1.05f) {
                    float progress = p.rippleAge / 1.05f;
                    ringPaint.setColor(color); ringPaint.setAlpha(Math.round(100 * alpha * (1f - progress)));
                    canvas.drawOval(p.rippleX - px(2) - progress * px(12), p.rippleY - px(1) - progress * px(3),
                            p.rippleX + px(2) + progress * px(12), p.rippleY + px(1) + progress * px(3), ringPaint);
                }
                break;
            case STARLIGHT: {
                float pulse = .18f + .82f * (float) ((Math.sin(elapsed / (480.0 / effectSpeeds.get(effect)) + p.phase) + 1) * .5);
                paint.setAlpha(Math.round(190 * alpha * pulse)); canvas.drawCircle(p.x, p.y, p.size * pulse, paint);
                if (pulse > .72f) {
                    paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(px(.7f));
                    float ray = p.size * 2.2f; canvas.drawLine(p.x - ray, p.y, p.x + ray, p.y, paint); canvas.drawLine(p.x, p.y - ray, p.x, p.y + ray, paint);
                }
                break;
            }
            case METEOR:
                paint.setStyle(Paint.Style.STROKE); paint.setStrokeCap(Paint.Cap.ROUND); paint.setStrokeWidth(Math.max(px(1), p.size));
                paint.setAlpha(Math.round(190 * alpha)); canvas.drawLine(p.x, p.y, p.x + p.size * 9, p.y - p.size * 12, paint); break;
            case FIREFLY: {
                float pulse = .25f + .75f * (float) ((Math.sin(elapsed / (400.0 / effectSpeeds.get(effect)) + p.phase) + 1) * .5);
                paint.setAlpha(Math.round(52 * alpha * pulse)); canvas.drawCircle(p.x, p.y, p.size * 2.8f, paint);
                paint.setAlpha(Math.round(210 * alpha * pulse)); canvas.drawCircle(p.x, p.y, p.size * .48f, paint); break;
            }
            case SAKURA:
                canvas.save(); canvas.rotate(p.angle, p.x, p.y);
                leaf.reset(); leaf.moveTo(p.x, p.y + p.size); leaf.cubicTo(p.x - p.size * 1.1f, p.y + p.size * .2f, p.x - p.size * .65f, p.y - p.size, p.x, p.y - p.size);
                leaf.cubicTo(p.x + p.size * 1.3f, p.y - p.size * .6f, p.x + p.size * 1.2f, p.y + p.size * .5f, p.x, p.y + p.size); leaf.close();
                paint.setAlpha(Math.round(205 * alpha)); canvas.drawPath(leaf, paint);
                paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(Math.max(1, p.size * .12f)); paint.setAlpha(Math.round(110 * alpha)); canvas.drawLine(p.x, p.y + p.size * .65f, p.x, p.y - p.size * .65f, paint);
                canvas.restore(); break;
        }
    }

    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); updateAnimation(); }
    @Override protected void onDetachedFromWindow() { running = false; if (frame != null) removeCallbacks(frame); super.onDetachedFromWindow(); }
    @Override protected void onWindowVisibilityChanged(int visibility) { super.onWindowVisibilityChanged(visibility); updateAnimation(); }
    @Override protected void onVisibilityChanged(View changedView, int visibility) { super.onVisibilityChanged(changedView, visibility); updateAnimation(); }

    public void dispose() {
        disposed = true; running = false;
        if (frame != null) removeCallbacks(frame);
        particles.clear(); viewport = null;
    }
}
