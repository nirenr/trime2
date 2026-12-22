/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.keyboard;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.PixelCopy;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.osfans.trime.theme.Style;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import org.luaj.Globals;
import org.luaj.LuaTable;
import org.luaj.LuaValue;
import org.luaj.lib.jse.JsePlatform;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Real GPU pixels, the legacy renderer and the shipped Lua test palette. */
public final class ColorGlassInstrumentation extends Instrumentation {
    private Activity activity;
    private FrameLayout panel;
    private LiquidGlassFrameLayout lens;
    private int checks;
    private Globals palette;
    private static final int BASE = 0xff808080;
    interface Step { void run() throws Exception; }
    private void check(boolean value, String message) { checks++; if (!value) throw new AssertionError(message); }
    private void ui(Step step) {
        Throwable[] error = {null};
        runOnMainSync(() -> { try { step.run(); } catch (Throwable e) { error[0] = e; } });
        waitForIdleSync();
        if (error[0] != null) throw new AssertionError(error[0]);
    }
    private static Object field(Object owner, String name) throws Exception {
        Field f = owner.getClass().getDeclaredField(name); f.setAccessible(true); return f.get(owner);
    }
    private LuaTable material(int color, Integer pressed) {
        LuaTable table = new LuaTable();
        table.set("background", LuaValue.valueOf(color & 0xffffffffL));
        table.set("corner_radius", 16); table.set("glass_refraction", 0);
        for (String name : new String[]{"glass_tint", "glass_highlight", "glass_inner_shadow", "glass_softness", "glass_rest_inset"}) table.set(name, 0);
        table.set("press_animation_duration", 0); table.set("release_animation_duration", 0);
        if (pressed != null) {
            LuaTable down = new LuaTable(); down.set("background", LuaValue.valueOf(pressed & 0xffffffffL)); table.set("pressed", down);
        }
        return table;
    }
    private void configure(LuaTable table) {
        lens.resetGlass(); Style style = new Style(table);
        lens.configure(style); lens.setBackground(style.getBackground(0)); lens.invalidate();
    }
    private Bitmap capture(View view) throws Exception {
        SystemClock.sleep(100); waitForIdleSync();
        Bitmap screenshot = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        CountDownLatch copied = new CountDownLatch(1); int[] status = {-1};
        ui(() -> {
            int[] at = new int[2]; view.getLocationInWindow(at);
            Rect bounds = new Rect(at[0], at[1], at[0]+view.getWidth(), at[1]+view.getHeight());
            PixelCopy.request(activity.getWindow(), bounds, screenshot, result -> { status[0]=result; copied.countDown(); }, new Handler(Looper.getMainLooper()));
        });
        check(copied.await(3, TimeUnit.SECONDS) && status[0] == PixelCopy.SUCCESS, "hardware window pixels copied: " + status[0]);
        return screenshot;
    }
    private int pixel(View view, float x, float y) throws Exception {
        Bitmap screenshot = capture(view); int color = screenshot.getPixel(Math.round(x), Math.round(y)); screenshot.recycle(); return color;
    }
    private int center(View view) throws Exception { return pixel(view, view.getWidth() / 2f, view.getHeight() / 2f); }
    private void expected(int actual, int source, String message) {
        expected(actual, source, 0, message);
    }
    private void expected(int actual, int source, float white, String message) {
        float alpha = Color.alpha(source) / 255f;
        int red = Math.round(Color.red(source) * alpha + 128 * (1 - alpha));
        int green = Math.round(Color.green(source) * alpha + 128 * (1 - alpha));
        int blue = Math.round(Color.blue(source) * alpha + 128 * (1 - alpha));
        red = Math.round(red * (1-white) + 255 * white);
        green = Math.round(green * (1-white) + 255 * white);
        blue = Math.round(blue * (1-white) + 255 * white);
        check(Math.abs(Color.red(actual) - red) <= 3 && Math.abs(Color.green(actual) - green) <= 3
                && Math.abs(Color.blue(actual) - blue) <= 3, message + ": " + Integer.toHexString(actual));
    }
    private void verify() throws Exception {
        palette = JsePlatform.standardGlobals();
        try (InputStream input = getTargetContext().getAssets().open("themes/default/main.lua")) { palette.load(input, "theme", "bt", palette).call(); }
        try (InputStream input = getTargetContext().getAssets().open("themes/default/styles/liquid_glass_color_test/main.lua")) { palette.load(input, "color glass", "bt", palette).call(); }
        check(palette.get("name").tojstring().equals("彩虹试色 · 液体玻璃"), "test style loads with its display name");
        for (String key : new String[]{"key", "space", "functional", "enter", "enter2"}) {
            LuaValue face = palette.get(key);
            check(face.get("liquid_glass").toboolean(), key + " keeps liquid glass enabled");
            check(Color.alpha(face.get("background").toint()) > 0 && Color.alpha(face.get("background").toint()) < 255, key + " uses a translucent color");
            check(face.get("pressed").get("background").toint() != face.get("background").toint(), key + " has an independent pressed color");
        }
        check(palette.get("key").get("pressed") != palette.get("functional").get("pressed"), "functional pressed colors do not mutate letter keys");
        for (String image : new String[]{"lens_keyboard.png", "lens_bar.png", "shared_background.png"})
            try (InputStream input = getTargetContext().getAssets().open("themes/default/styles/liquid_glass_color_test/images/" + image)) { check(input.read() >= 0, "style image exists: " + image); }
        activity = startActivitySync(new Intent().setClassName(getTargetContext(), "com.osfans.trime.logs.LogActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        ui(() -> {
            panel = new FrameLayout(activity); panel.setBackgroundColor(BASE);
            LiquidGlassFrameLayout.configureBackdrop(panel, new Style(new LuaTable()));
            lens = new LiquidGlassFrameLayout(activity);
            panel.addView(lens, new FrameLayout.LayoutParams(240, 180, Gravity.CENTER));
            activity.setContentView(panel); configure(material(Color.TRANSPARENT, null));
        });
        SystemClock.sleep(500); waitForIdleSync();
        expected(center(lens), Color.TRANSPARENT, "transparent background preserves original sampled glass");
        ui(() -> check(lens.isHardwareAccelerated() && !((Boolean) field(lens, "shaderFailed")), "GPU shader compiled without fallback"));
        int blue = 0x806020f0, orange = 0x80f08020;
        ui(() -> configure(material(blue, orange))); expected(center(lens), blue, "GPU color overlays the refracted image");
        ui(() -> lens.setGlassPressed(true)); expected(center(lens), orange, "pressed background changes the glass color");
        ui(() -> lens.setGlassPressed(false)); expected(center(lens), blue, "release restores normal color");
        ui(() -> { lens.setHighlightOnly(true); lens.setSelected(true); });
        expected(center(lens), orange, .06f, "selected highlight retains its active color and existing white highlight");
        ui(() -> { lens.setSelected(false); lens.setHighlightOnly(false); configure(material(0x406020f0, null)); });
        expected(center(lens), 0x406020f0, "alpha controls color strength");
        ui(() -> lens.setGlassPressed(true)); expected(center(lens), 0x406020f0, "missing pressed background keeps normal color");
        ui(() -> {
            LuaTable table = material(blue, null); table.set("background", "unchanged.png");
            lens.resetGlass(); lens.configure(new Style(table)); lens.setBackground(null);
        });
        expected(center(lens), 0, "image background is not coerced into a color");
        ui(() -> configure(material(0xff35b978, null))); expected(center(lens), 0xff35b978, "opaque color follows the supplied alpha");
        ui(() -> configure(material(blue, orange)));
        check(pixel(lens, 0, 0) == BASE, "rounded glass corners remain outside the colored surface");
        ui(() -> {
            LuaTable table = material(0x8050bb80, null);
            LiquidGlassFrameLayout.GlassPreview preview = new LiquidGlassFrameLayout.GlassPreview(activity, new Style(table));
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(240, 140, Gravity.TOP | Gravity.CENTER_HORIZONTAL); lp.topMargin = 30;
            panel.addView(preview, lp);
        });
        View preview = panel.getChildAt(1); expected(center(preview), 0x8050bb80, "preview uses its own translucent background color");
        ui(() -> check(!((Boolean) field(preview, "failed")), "preview shader compiled without fallback"));
        ui(this::compatibility);
        ui(this::showPalette);
        SystemClock.sleep(150); waitForIdleSync();
        Bitmap screenshot = capture(activity.getWindow().getDecorView());
        try (FileOutputStream output = new FileOutputStream(new File(getTargetContext().getExternalFilesDir(null), "color-glass-preview.png"))) { screenshot.compress(Bitmap.CompressFormat.PNG, 100, output); }
        finally { screenshot.recycle(); }
    }
    private void compatibility() throws Exception {
        FrameLayout backdrop = new FrameLayout(activity); backdrop.setBackgroundColor(BASE);
        backdrop.measure(View.MeasureSpec.makeMeasureSpec(128, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(96, View.MeasureSpec.EXACTLY)); backdrop.layout(0, 0, 128, 96);
        Method snapshot = LiquidGlassFrameLayout.class.getDeclaredMethod("createBackdrop", View.class, Drawable.class, long.class); snapshot.setAccessible(true);
        Object background = snapshot.invoke(null, backdrop, backdrop.getBackground(), SystemClock.uptimeMillis());
        Class<?> type = Class.forName("com.osfans.trime.keyboard.LiquidGlassFrameLayout$CompatGlassRenderer");
        Constructor<?> constructor = type.getDeclaredConstructor(); constructor.setAccessible(true); Object renderer = constructor.newInstance();
        Method draw = null; for (Method method : type.getDeclaredMethods()) if (method.getName().equals("draw")) draw = method;
        draw.setAccessible(true);
        for (int color : new int[]{0, 0x406020f0, 0x806020f0, 0x80f08020, 0xff35b978}) {
            Bitmap bitmap = Bitmap.createBitmap(128, 96, Bitmap.Config.ARGB_8888);
            draw.invoke(renderer, new Canvas(bitmap), background, new Matrix(), new RectF(0, 0, 128, 96), new float[]{16,16,16,16,16,16,16,16},
                    0f, 0f, 0f, 64f, 48f, 6f, 8f, 1.46f, 0f, 0f, 0f, 0f, 0f, color);
            expected(bitmap.getPixel(64, 48), color, "legacy renderer composes ARGB color");
            check(Color.alpha(bitmap.getPixel(0, 0)) == 0, "legacy renderer clips colored rounded corners"); bitmap.recycle();
        }
    }
    private void showPalette() {
        LinearLayout page = new LinearLayout(activity); page.setOrientation(LinearLayout.VERTICAL); page.setPadding(24, 48, 24, 24); page.setBackgroundColor(0xffeaf0f8);
        TextView title = new TextView(activity); title.setText("彩虹试色 · 液体玻璃"); title.setTextSize(22); title.setTextColor(0xff253752); page.addView(title);
        TextView note = new TextView(activity); note.setText("background 半透明染色 · 按下加深\n蓝色字母 / 紫色功能 / 青绿空格 / 暖橙回车"); note.setTextSize(14); note.setTextColor(0xff47566c); page.addView(note);
        FrameLayout keyboard = new FrameLayout(activity);
        try { keyboard.setBackground(Drawable.createFromStream(getTargetContext().getAssets().open("themes/default/styles/liquid_glass_color_test/images/shared_background.png"), null)); }
        catch (Exception error) { throw new AssertionError(error); }
        LiquidGlassFrameLayout.configureBackdrop(keyboard, new Style(palette.get("keyboard")));
        page.addView(keyboard, new LinearLayout.LayoutParams(-1, 680));
        String[][] rows = {{"Q","W","E","R","T","Y","U","I","O","P"},{"A","S","D","F","G","H","J","K","L"},{"⇧","Z","X","C","V","B","N","M","⌫"},{"123","符号","空格","回车"}};
        int width = activity.getResources().getDisplayMetrics().widthPixels - 48;
        for (int row = 0; row < rows.length; row++) for (int col = 0; col < rows[row].length; col++) {
            String label = rows[row][col];
            String kind = label.equals("空格") ? "space" : label.equals("回车") ? "enter" : label.equals("⇧") || label.equals("⌫") || row == 3 ? "functional" : "key";
            LuaValue face = palette.get(kind); Style style = new Style(face);
            LiquidGlassFrameLayout glass = new LiquidGlassFrameLayout(activity); glass.configure(style); glass.setBackground(style.getBackground(0));
            TextView text = new TextView(activity); text.setText(label); text.setTextColor(0xff20344f); text.setTextSize(17); text.setGravity(Gravity.CENTER); glass.addView(text, new FrameLayout.LayoutParams(-1,-1));
            int cell = width / rows[row].length;
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(cell - 4, 126); lp.leftMargin=col*cell+2; lp.topMargin=36+row*150; keyboard.addView(glass,lp);
        }
        activity.setContentView(page);
    }
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }
    @Override public void onStart() {
        Bundle result = new Bundle();
        try { verify(); result.putString("stream", "PASS " + checks + " colored glass GPU pixels, legacy renderer, pressed state, preview and Lua style checks\n"); }
        catch (Throwable e) { android.util.Log.e("ColorGlassTest", "FAILED after " + checks, e); result.putString("stream", "FAILED after " + checks + ": " + android.util.Log.getStackTraceString(e)); }
        finally { if (activity != null) ui(() -> activity.finish()); }
        finish(result.getString("stream").startsWith("PASS") ? Activity.RESULT_OK : Activity.RESULT_CANCELED, result);
    }
}
