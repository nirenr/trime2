/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.keyboard;

import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import com.osfans.trime.Event;
import com.osfans.trime.Key;
import com.osfans.trime.TrimeService;
import com.osfans.trime.theme.*;
import java.lang.reflect.*;
import java.util.*;
import org.luaj.*;
import org.luaj.lib.jse.JsePlatform;

/** Real Android dispatch/attachment regression for popup callbacks that rebuild a keyboard. */
public final class KeyboardTouchInstrumentation extends Instrumentation {
    Activity activity;
    FrameLayout host;
    Globals theme;
    int checks;
    boolean expectCrash;
    FakeService service;
    interface Step { void run() throws Exception; }
    void check(boolean value, String message) { checks++; if (!value) throw new AssertionError(message); }
    void ui(Step step) throws Exception {
        Throwable[] failure = {null};
        runOnMainSync(() -> { try { step.run(); } catch (Throwable error) { failure[0] = error; } });
        if (failure[0] != null) throw new AssertionError(failure[0]);
    }
    static void set(Object target, Class<?> type, String name, Object value) throws Exception {
        Field field = type.getDeclaredField(name); field.setAccessible(true); field.set(target, value);
    }
    static Object get(Object target, Class<?> type, String name) throws Exception {
        Field field = type.getDeclaredField(name); field.setAccessible(true); return field.get(target);
    }
    void size(View view, int width, int height) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
    }
    void event(View view, int action, float x, float y) {
        long now = SystemClock.uptimeMillis();
        MotionEvent event = MotionEvent.obtain(now, now, action, x, y, 0);
        try { view.dispatchTouchEvent(event); } finally { event.recycle(); }
    }
    class TestKey extends KeyView {
        int clicks;
        boolean pressedAtClick;
        Runnable action;
        TestKey() { super(activity, new KeyStyle(new LuaTable())); }
        TestKey(Key key) { super(activity, key); }
        @Override public boolean performClick() {
            clicks++; pressedAtClick = isPressed(); if (action != null) action.run(); return true;
        }
    }
    class TestKeyboard extends KeyboardView {
        final TestKey a = new TestKey(), b = new TestKey();
        TestKeyboard() {
            super(activity, theme); setKeySwipe(true);
            addView(a, new FrameLayout.LayoutParams(100, 100));
            FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(100, 100); params.leftMargin = 100;
            addView(b, params); host.addView(this, new FrameLayout.LayoutParams(300, 100)); size(this, 300, 100);
        }
    }
    static class FakeService extends TrimeService {
        Runnable action;
        int clicks;
        FakeService(Context context) { attachBaseContext(context); }
        @Override public int getWidth() { return 800; }
        @Override public void onEvent(Event event) { clicks++; if (action != null) action.run(); }
        @Override public void onUp(int code) {}
    }
    class PreviewHost extends FrameLayout implements KeyPreviewLayer.Host {
        final KeyboardView keyboard;
        final KeyPreviewLayer previews;
        PreviewHost() {
            super(activity); keyboard = new KeyboardView(activity, theme);
            addView(keyboard, new FrameLayout.LayoutParams(300, 100));
            previews = new KeyPreviewLayer(activity); addView(previews, new FrameLayout.LayoutParams(-1, -1));
        }
        @Override public KeyPreviewLayer keyPreviewLayer() { return previews; }
    }
    void initialize() throws Exception {
        theme = JsePlatform.standardGlobals();
        theme.set("preset_keys", new LuaTable());
        set(null, ThemeManager.class, "mGlobals", theme);
        Key.presetKeys = theme.get("preset_keys");
        LuaTable style = new LuaTable(), key = new LuaTable();
        key.set("background", 0xffeeeeee); key.set("text_color", 0xff111111);
        key.set("long_click_time", 10000); key.set("press_animation_duration", 0); key.set("release_animation_duration", 0);
        LuaTable preview = new LuaTable(); preview.set("width", 64); preview.set("height", 64);
        preview.set("background", 0xffffffff); preview.set("text_color", 0xff111111); key.set("preview", preview);
        style.set("key", key); set(null, ThemeManager.class, "mStyle", new Style(style));
        activity = startActivitySync(new Intent().setClassName(getTargetContext(), "com.osfans.trime.logs.LogActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        ui(() -> {
            service = new FakeService(activity); set(null, TrimeService.class, "sInstance", service);
            host = new FrameLayout(activity); activity.setContentView(host);
            set(null, KeyboardView.class, "mAm", null);
        });
        waitForIdleSync();
    }
    void detachOnClick() throws Exception { ui(() -> {
        TestKeyboard keyboard = new TestKeyboard();
        keyboard.a.action = () -> host.removeView(keyboard);
        event(keyboard, MotionEvent.ACTION_DOWN, 50, 50);
        check(keyboard.a.isPressed(), "key pressed before callback");
        if (expectCrash) {
            try { event(keyboard, MotionEvent.ACTION_UP, 50, 50); throw new AssertionError("Original crash did not reproduce"); }
            catch (NullPointerException expected) { check(expected.getStackTrace()[0].getClassName().equals(KeyboardView.class.getName()), "original NPE matches reported KeyboardView stack"); }
        } else {
            event(keyboard, MotionEvent.ACTION_UP, 50, 50);
            check(keyboard.a.clicks == 1, "callback removing entire keyboard runs once");
            check(!keyboard.a.isPressed(), "detached key released without dereferencing cleared state");
            check(get(keyboard, KeyboardView.class, "lastKey") == null, "detached keyboard has no active touch");
        }
    }); }
    void gestures() throws Exception { ui(() -> {
        TestKeyboard keyboard = new TestKeyboard();
        event(keyboard, MotionEvent.ACTION_DOWN, 50, 50);
        event(keyboard, MotionEvent.ACTION_MOVE, 150, 50);
        check(!keyboard.a.isPressed() && keyboard.b.isPressed(), "slide switches active key");
        event(keyboard, MotionEvent.ACTION_UP, 150, 50);
        check(keyboard.a.clicks == 0 && keyboard.b.clicks == 1, "slide commits only final key");
        check(keyboard.b.pressedAtClick && !keyboard.b.isPressed(), "click still precedes release");
        event(keyboard, MotionEvent.ACTION_UP, 150, 50);
        check(keyboard.b.clicks == 1, "repeated terminal event cannot commit twice");
        event(keyboard, MotionEvent.ACTION_DOWN, 50, 50);
        event(keyboard, MotionEvent.ACTION_CANCEL, 50, 50);
        check(!keyboard.a.isPressed() && keyboard.a.clicks == 0, "cancel releases without clicking");
        event(keyboard, MotionEvent.ACTION_DOWN, 50, 50);
        event(keyboard, MotionEvent.ACTION_MOVE, 250, 50);
        event(keyboard, MotionEvent.ACTION_UP, 250, 50);
        check(keyboard.a.clicks == 0 && !keyboard.a.isPressed(), "leaving keys without a target does not commit");
        for (int i = 0; i < 150; i++) {
            event(keyboard, MotionEvent.ACTION_DOWN, 50, 50); event(keyboard, MotionEvent.ACTION_UP, 50, 50);
        }
        check(keyboard.a.clicks == 150 && !keyboard.a.isPressed(), "150 rapid taps deliver exactly once and leave no pressed key");
        keyboard.a.action = () -> event(keyboard, MotionEvent.ACTION_UP, 50, 50);
        event(keyboard, MotionEvent.ACTION_DOWN, 50, 50); event(keyboard, MotionEvent.ACTION_UP, 50, 50);
        check(keyboard.a.clicks == 151, "callback reentry cannot click same gesture twice");
        keyboard.a.action = () -> event(keyboard, MotionEvent.ACTION_DOWN, 150, 50);
        event(keyboard, MotionEvent.ACTION_DOWN, 50, 50); event(keyboard, MotionEvent.ACTION_UP, 50, 50);
        check(get(keyboard, KeyboardView.class, "lastKey") == keyboard.b && keyboard.b.isPressed(), "callback starting new touch keeps new touch state");
        event(keyboard, MotionEvent.ACTION_UP, 150, 50);
        check(keyboard.b.clicks == 2 && !keyboard.b.isPressed(), "new touch commits normally");
        RuntimeException marker = new RuntimeException("test callback");
        keyboard.a.action = () -> { throw marker; };
        event(keyboard, MotionEvent.ACTION_DOWN, 50, 50);
        try { event(keyboard, MotionEvent.ACTION_UP, 50, 50); throw new AssertionError("callback exception swallowed"); }
        catch (RuntimeException error) { check(error == marker, "real callback errors still propagate"); }
        check(!keyboard.a.isPressed() && get(keyboard, KeyboardView.class, "lastKey") == null, "callback failure still releases key and clears touch");
        host.removeView(keyboard);
    }); }
    void popup(boolean externalLayer, boolean detachOwner, boolean cancel) throws Exception { ui(() -> {
        PreviewHost previewHost = new PreviewHost(); host.addView(previewHost, new FrameLayout.LayoutParams(400, 200)); size(previewHost, 400, 200);
        TestKey owner = new TestKey(); previewHost.keyboard.addView(owner, new FrameLayout.LayoutParams(100, 100)); size(previewHost.keyboard, 300, 100);
        FloatKeyboard popup = new FloatKeyboard(activity, theme, Arrays.asList("a"));
        set(owner, KeyView.class, "popupKeyboard", popup);
        if (externalLayer) {
            set(owner, KeyView.class, "previewLayer", previewHost.previews);
            previewHost.previews.show(owner, popup, popup.getRawWidth(), popup.getRawHeight(), Gravity.TOP | Gravity.LEFT);
        } else owner.addView(popup, new FrameLayout.LayoutParams(popup.getRawWidth(), popup.getRawHeight()));
        size(popup, popup.getRawWidth(), popup.getRawHeight());
        service.action = () -> { if (detachOwner) host.removeView(previewHost); };
        int before = service.clicks;
        MotionEvent move = MotionEvent.obtain(0, 0, MotionEvent.ACTION_MOVE, 20, 20, 0);
        try { owner.onTouchEvent(move); } finally { move.recycle(); }
        check(get(popup, KeyboardView.class, "lastKey") != null, "long press drag targets real FloatKeyboard key");
        MotionEvent up = MotionEvent.obtain(0, 0, cancel ? MotionEvent.ACTION_CANCEL : MotionEvent.ACTION_UP, 20, 20, 0);
        try { owner.onTouchEvent(up); } finally { up.recycle(); }
        check(service.clicks == before + (cancel ? 0 : 1), "popup commits once, cancel never commits");
        check(get(popup, KeyboardView.class, "lastKey") == null, "popup releases touch even if callback detaches owner");
        check(get(owner, KeyView.class, "popupKeyboard") == null, "owner popup reference cleared");
        check(popup.getParent() == null, "popup removed from its actual host");
        if (externalLayer) check(((Map<?, ?>)get(previewHost.previews, KeyPreviewLayer.class, "anchors")).isEmpty(), "preview layer anchors cleaned");
        host.removeView(previewHost); service.action = null;
    }); }
    void replacePopup(boolean externalLayer) throws Exception { ui(() -> {
        PreviewHost previewHost = new PreviewHost(); host.addView(previewHost, new FrameLayout.LayoutParams(400, 200)); size(previewHost, 400, 200);
        TestKey owner = new TestKey(); previewHost.keyboard.addView(owner, new FrameLayout.LayoutParams(100, 100)); size(previewHost.keyboard, 300, 100);
        FloatKeyboard oldPopup = new FloatKeyboard(activity, theme, Arrays.asList("a"));
        FloatKeyboard nextPopup = new FloatKeyboard(activity, theme, Arrays.asList("b"));
        set(owner, KeyView.class, "popupKeyboard", oldPopup);
        if (externalLayer) {
            set(owner, KeyView.class, "previewLayer", previewHost.previews);
            previewHost.previews.show(owner, oldPopup, oldPopup.getRawWidth(), oldPopup.getRawHeight());
        } else owner.addView(oldPopup, new FrameLayout.LayoutParams(oldPopup.getRawWidth(), oldPopup.getRawHeight()));
        size(oldPopup, oldPopup.getRawWidth(), oldPopup.getRawHeight());
        service.action = () -> {
            try { set(owner, KeyView.class, "popupKeyboard", nextPopup); } catch (Exception e) { throw new AssertionError(e); }
            if (externalLayer) previewHost.previews.show(owner, nextPopup, nextPopup.getRawWidth(), nextPopup.getRawHeight());
            else owner.addView(nextPopup, new FrameLayout.LayoutParams(nextPopup.getRawWidth(), nextPopup.getRawHeight()));
        };
        MotionEvent move = MotionEvent.obtain(0, 0, MotionEvent.ACTION_MOVE, 20, 20, 0), up = MotionEvent.obtain(0, 0, MotionEvent.ACTION_UP, 20, 20, 0);
        try { owner.onTouchEvent(move); owner.onTouchEvent(up); } finally { move.recycle(); up.recycle(); }
        check(get(owner, KeyView.class, "popupKeyboard") == nextPopup && nextPopup.isAttachedToWindow(), "callback-created popup survives old gesture cleanup");
        check(oldPopup.getParent() == null, "only old popup removed");
        MotionEvent cancel = MotionEvent.obtain(0, 0, MotionEvent.ACTION_CANCEL, 20, 20, 0);
        try { owner.onTouchEvent(cancel); } finally { cancel.recycle(); }
        check(get(owner, KeyView.class, "popupKeyboard") == null && nextPopup.getParent() == null, "replacement popup cleans up normally");
        host.removeView(previewHost); service.action = null;
    }); }
    void longPressPopupSurvivesKeyRelease() throws Exception { ui(() -> {
        PreviewHost previewHost = new PreviewHost(); host.addView(previewHost, new FrameLayout.LayoutParams(400, 300));
        size(previewHost, 400, 300); size(previewHost.keyboard, 300, 100);
        LuaTable spec = new LuaTable(), popupKeys = new LuaTable();
        spec.set("click", "a"); popupKeys.set(1, org.luaj.LuaValue.valueOf("web"));
        popupKeys.set(2, org.luaj.LuaValue.valueOf("note")); spec.set("popup", popupKeys);
        TestKey owner = new TestKey(new Key(spec));
        previewHost.keyboard.addView(owner, new FrameLayout.LayoutParams(100, 100));
        size(owner, 100, 100);
        event(owner, MotionEvent.ACTION_DOWN, 50, 50);
        check(owner.isPressed(), "long-press owner starts pressed and prepares its text preview");
        ((Runnable)get(owner, KeyView.class, "mLongClickRunnable")).run();
        FloatKeyboard popup = (FloatKeyboard)get(owner, KeyView.class, "popupKeyboard");
        check(popup != null, "real long-press runnable creates a popup keyboard");
        check(!owner.isPressed(), "popup creation releases the original key");
        Map<?, ?> anchors = (Map<?, ?>)get(previewHost.previews, KeyPreviewLayer.class, "anchors");
        List<?> active = (List<?>)get(previewHost.previews, KeyPreviewLayer.class, "active");
        Object anchor = anchors.get(owner);
        check(anchor != null && get(anchor, anchor.getClass(), "preview") == popup,
                "key release does not hide the replacement popup from the shared preview layer");
        check(active.contains(anchor) && popup.getVisibility() == View.VISIBLE,
                "popup remains active and visible after long-press key release");
        check(((View)get(owner, KeyView.class, "keyPreview")).getVisibility() != View.VISIBLE,
                "ordinary key preview remains hidden while its popup is visible");
        event(owner, MotionEvent.ACTION_CANCEL, 50, 50);
        check(get(owner, KeyView.class, "popupKeyboard") == null && anchors.isEmpty(),
                "cancelling the popup gesture removes the layer item and owner reference");
        host.removeView(previewHost);
    }); }
    @Override public void onCreate(Bundle arguments) { super.onCreate(arguments); expectCrash = "true".equals(arguments.getString("expectCrash")); start(); }
    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            initialize(); detachOnClick();
            if (!expectCrash) {
                gestures(); longPressPopupSurvivesKeyRelease();
                popup(true, true, false); popup(false, true, false);
                popup(true, false, false); popup(false, false, false); popup(true, false, true);
                replacePopup(true); replacePopup(false);
            }
            result.putString("stream", "PASS " + checks + (expectCrash ? " reproduced reported crash on original code" : " keyboard touch, real popup, detach, cancel and rapid tap checks") + "\n");
            finish(Activity.RESULT_OK, result);
        } catch (Throwable error) { result.putString("stream", "FAILED after " + checks + ": " + android.util.Log.getStackTraceString(error)); finish(Activity.RESULT_CANCELED, result); }
        finally { try { ui(() -> { if (activity != null) activity.finish(); set(null, TrimeService.class, "sInstance", null); }); } catch (Exception ignored) {} }
    }
}
