/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.keyboard;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.text.Spanned;
import android.text.style.ImageSpan;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.InputConnection;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.osfans.trime.Event;
import com.osfans.trime.Key;
import com.osfans.trime.TrimeService;
import com.osfans.trime.candidate.CandidateView;
import com.osfans.trime.core.CandidateItem;
import com.osfans.trime.theme.KeyStyle;
import com.osfans.trime.theme.Style;
import com.osfans.trime.theme.ThemeManager;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import org.luaj.Globals;
import org.luaj.LuaTable;
import org.luaj.LuaValue;

/** Real Android candidate reuse and debounce checks; never sends handwriting to an AI service. */
public final class AiHandwritingInstrumentation extends Instrumentation {
    private Activity activity;
    private LinearLayout host;
    private CandidateView bar;
    private AiHandwritingView handwriting;
    private AiHandwritingView.InkCanvas ink;
    private FakeService service;
    private int checks, returns, automatic;
    private int deleted, entered, voiceStarts, voiceReleases;
    private int backspaceEvents;
    private int returnEvents;
    private Event lastEvent;
    private String actionLabel = "发送";
    private long touchDown;
    private final FakeCodes codes = new FakeCodes();
    private static final class CodeRequest {
        final List<String> words; final Consumer<List<CandidateItem>> done;
        CodeRequest(List<String> words, Consumer<List<CandidateItem>> done) { this.words = new ArrayList<>(words); this.done = done; }
        void finish(String... comments) {
            ArrayList<CandidateItem> items = new ArrayList<>();
            for (int i = 0; i < words.size(); i++) items.add(new CandidateItem(words.get(i), i < comments.length ? comments[i] : ""));
            done.accept(items);
        }
    }
    private static final class FakeCodes implements AiHandwritingView.CodeLookup {
        String key = "schema-A";
        final ArrayList<CodeRequest> requests = new ArrayList<>();
        public String context() { return key; }
        public void lookup(List<String> words, Consumer<List<CandidateItem>> done) { requests.add(new CodeRequest(words, done)); }
        CodeRequest latest() { return requests.get(requests.size() - 1); }
    }

    private final class FakeService extends TrimeService {
        private final InputConnection input;
        private String committed;
        private int hides;
        FakeService() { attachBaseContext(activity); input = new BaseInputConnection(new View(activity), false); }
        @Override public InputConnection getCurrentInputConnection() { return input; }
        @Override public void commitText(CharSequence text) { committed = text.toString(); }
        @Override public void commitTextAndClearComposition(CharSequence text) { committed = text.toString(); }
        @Override public void onKey(int keyCode, int mask) { if (keyCode == android.view.KeyEvent.KEYCODE_DEL) deleted++; if (keyCode == android.view.KeyEvent.KEYCODE_ENTER) entered++; }
        @Override public void startVoiceInput() { voiceStarts++; }
        @Override public void onUp(int keyCode) { if (keyCode == android.view.KeyEvent.KEYCODE_SPACE) voiceReleases++; }
        @Override public String getActionLabel() { return actionLabel; }
        @Override public void onEvent(Event event) {
            lastEvent = event;
            if (event.getCode() == android.view.KeyEvent.KEYCODE_DEL) backspaceEvents++;
            if (event.getCode() == android.view.KeyEvent.KEYCODE_ENTER) returnEvents++;
        }
        @Override public void requestHideSelf(int flags) { hides++; }
        @Override public boolean isRimeSwitcherMenu() { return false; }
    }
    interface Step { void run() throws Exception; }
    private void check(boolean value, String text) { checks++; if (!value) throw new AssertionError(text); }
    private void ui(Step work) throws Exception {
        Throwable[] error = {null};
        runOnMainSync(() -> { try { work.run(); } catch (Throwable e) { error[0] = e; } });
        waitForIdleSync();
        if (error[0] != null) throw new AssertionError(error[0]);
    }
    private static Object get(Object object, Class<?> type, String name) throws Exception {
        Field field = type.getDeclaredField(name); field.setAccessible(true); return field.get(object);
    }
    private static void set(Object object, Class<?> type, String name, Object value) throws Exception {
        Field field = type.getDeclaredField(name); field.setAccessible(true); field.set(object, value);
    }
    private void event(int action) {
        long now = SystemClock.uptimeMillis();
        if (action == MotionEvent.ACTION_DOWN) touchDown = now;
        long eventTime = Math.max(now, touchDown + 1);
        MotionEvent event = MotionEvent.obtain(touchDown, eventTime, action, 60, 60, 0);
        try { ink.dispatchTouchEvent(event); } finally { event.recycle(); }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) touchDown = 0;
    }
    private void longPress(View view) {
        long now = SystemClock.uptimeMillis(); MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 8, 8, 0);
        try { view.dispatchTouchEvent(down); } finally { down.recycle(); }
        view.performLongClick();
        MotionEvent up = MotionEvent.obtain(now, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, 8, 8, 0);
        try { view.dispatchTouchEvent(up); } finally { up.recycle(); }
    }
    private void words(String... words) throws Exception {
        Method method = AiHandwritingView.class.getDeclaredMethod("showCandidateWords", List.class);
        method.setAccessible(true); method.invoke(handwriting, Arrays.asList(words));
    }
    private View button(View view, String text) {
        if (view instanceof KeyView && ((KeyView) view).getText().toString().equals(text)) return view;
        if (view instanceof TextView && ((TextView) view).getText().toString().equals(text)) return view;
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
            View found = button(((ViewGroup) view).getChildAt(i), text); if (found != null) return found;
        }
        return null;
    }
    private String buttonText(String text) {
        View view = button(handwriting, text);
        if (view instanceof KeyView) return ((KeyView) view).getText().toString();
        if (view instanceof TextView) return ((TextView) view).getText().toString();
        return null;
    }
    private void initialize() throws Exception {
        check(getTargetContext().getPackageName().equals("com.nirenr.round"), "use an isolated package");
        Globals theme = new Globals();
        LuaTable presets = new LuaTable(), returnKey = new LuaTable(), backspaceKey = new LuaTable(), actionLabels = new LuaTable();
        returnKey.set("label", "action_labels"); returnKey.set("send", "Return");
        backspaceKey.set("label", " ⌫"); backspaceKey.set("description", "退格");
        backspaceKey.set("repeatable", LuaValue.TRUE); backspaceKey.set("send", "BackSpace");
        LuaTable handwritingKey = new LuaTable();
        handwritingKey.set("label", "AI手写");
        handwritingKey.set("send", "SETTINGS"); handwritingKey.set("option", "ai_handwriting");
        presets.set("AI_handwriting", handwritingKey);
        presets.set("Return", returnKey); theme.set("preset_keys", presets);
        presets.set("BackSpace", backspaceKey);
        actionLabels.set("none", "Default Enter"); actionLabels.set("send", "发送"); actionLabels.set("search", "搜索");
        theme.set("action_labels", actionLabels);
        set(null, ThemeManager.class, "mGlobals", theme); Key.presetKeys = presets;
        LuaTable style = new LuaTable(), key = new LuaTable(), enter = new LuaTable(), candidate = new LuaTable();
        key.set("text_color", 0xff172332); key.set("background", 0xfff4f7fa);
        enter.set("text_color", 0xffc21445); enter.set("background", 0xfffbe2e9); enter.set("text_size", 19);
        candidate.set("height", 48); candidate.set("text_size", 22); candidate.set("background", 0xffcceeff);
        style.set("key", key); style.set("enter", enter); style.set("candidate", candidate);
        LuaTable toolbar = new LuaTable(), toolbarKeys = new LuaTable(), reference = new LuaTable();
        reference.set("click", "AI_handwriting");
        toolbarKeys.set(1, "AI_handwriting"); toolbarKeys.set(2, reference);
        toolbarKeys.set(3, handwritingKey); toolbar.set("keys", toolbarKeys);
        LuaTable longText = new LuaTable();
        longText.set("label", "一个没有配图而且很长的工具栏文字按钮"); longText.set("send", "Control+v");
        toolbarKeys.set(4, longText);
        LuaTable customIcon = new LuaTable();
        customIcon.set("label", "一个使用自定义图标的工具栏按钮"); customIcon.set("icon", "主题");
        customIcon.set("send", "SETTINGS"); customIcon.set("option", "theme"); toolbarKeys.set(5, customIcon);
        LuaTable initialIcon = new LuaTable();
        initialIcon.set("label", "一个缺图时应当只显示首字的按钮"); initialIcon.set("icon_default", LuaValue.TRUE);
        initialIcon.set("send", "SETTINGS"); initialIcon.set("option", "tools"); toolbarKeys.set(6, initialIcon);
        LuaTable legacy = new LuaTable();
        legacy.set("label", "AI手写识别（测试）"); legacy.set("icon", "AI手写识别（测试）");
        legacy.set("send", "SETTINGS"); legacy.set("option", "ai_handwriting"); toolbarKeys.set(7, legacy);
        style.set("toolbar", toolbar);
        set(null, ThemeManager.class, "mStyle", new Style(style));
        activity = startActivitySync(new Intent().setClassName(getTargetContext(), "com.osfans.trime.logs.LogActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        ui(() -> {
            service = new FakeService(); set(null, TrimeService.class, "sInstance", service);
            host = new LinearLayout(activity); host.setOrientation(LinearLayout.VERTICAL);
            bar = new CandidateView(service); host.addView(bar, new LinearLayout.LayoutParams(-1, 100));
            handwriting = new AiHandwritingView(service, () -> returns++, bar, codes);
            host.addView(handwriting, new LinearLayout.LayoutParams(-1, 600));
            activity.setContentView(host); handwriting.resume();
            ink = (AiHandwritingView.InkCanvas) get(handwriting, AiHandwritingView.class, "ink");
        });
    }
    private void previewLabels() throws Exception {
        ui(() -> {
            LuaTable preview = new LuaTable(), keyStyle = new LuaTable(), palette = new LuaTable();
            keyStyle.set("preview", preview); palette.set("key", keyStyle); palette.set("style_inherit", LuaValue.TRUE);
            KeyStyle appearance = new KeyStyle(keyStyle);
            LuaTable definition = new LuaTable(); definition.set("click", "a"); definition.set("label", "原始标签");
            KeyView key = new KeyView(service, appearance);
            set(key, KeyView.class, "mKey", new Key(definition));
            host.addView(key, new LinearLayout.LayoutParams(120, 120));
            set(key, KeyView.class, "mInKeyboard", true);
            android.text.SpannableString icon = new android.text.SpannableString("原始标签");
            android.graphics.drawable.ColorDrawable image = new android.graphics.drawable.ColorDrawable(0xff112233);
            image.setBounds(0, 0, 20, 20);
            icon.setSpan(new ImageSpan(image), 0, icon.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            ((java.util.Map<String, CharSequence>) get(appearance, KeyStyle.class, "mSpanCache")).put("原始标签", icon);
            try {
                key.setClickText("原始标签"); key.setPressed(true);
                TextView popup = (TextView) get(key, KeyView.class, "keyPreview");
                check(popup.getText() instanceof Spanned, "unset preview option keeps the matched image span");
                key.setPressed(false);
                LuaTable basePreview = new LuaTable(), baseKey = new LuaTable(), base = new LuaTable(), theme = new LuaTable();
                basePreview.set("show_raw_label", LuaValue.TRUE); baseKey.set("preview", basePreview);
                base.set("key", baseKey); theme.set("style_base", base);
                com.osfans.trime.theme.StyleBase.apply(palette, theme);
                check(preview.get("show_raw_label").toboolean(), "preview option inherits from theme style_base");
                key.setPressed(true);
                check("原始标签".contentEquals(popup.getText()) && !(popup.getText() instanceof Spanned),
                        "raw preview strips the icon and displays its original label");
                check(key.getText() instanceof Spanned, "raw preview leaves the key face icon intact");
                key.setPressed(false);
                Method show = KeyView.class.getDeclaredMethod("showPreview", boolean.class, CharSequence.class);
                show.setAccessible(true);
                for (String label : new String[]{"长按文字", "上滑文字", "下滑文字", "左滑文字", "右滑文字"}) {
                    android.text.SpannableString gesture = new android.text.SpannableString(label);
                    gesture.setSpan(new ImageSpan(image), 0, label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    show.invoke(key, true, gesture);
                    check(label.contentEquals(popup.getText()) && !(popup.getText() instanceof Spanned),
                            "raw gesture preview uses its own text: " + label);
                }
                preview.set("show_raw_label", LuaValue.FALSE);
                com.osfans.trime.theme.StyleBase.apply(palette, theme);
                key.setPressed(true);
                check(popup.getText() instanceof Spanned, "explicit false overrides theme inheritance and restores the icon");
                key.setPressed(false); preview.set("show_raw_label", LuaValue.TRUE);
                key.setButtonIcon("missing-preview-image", "BackSpace", "删除"); key.setPressed(true);
                check("删除".contentEquals(popup.getText()), "native icon preview uses its label rather than the placeholder space");
                key.setPressed(false); key.setLabel("动态文字"); key.setPressed(true);
                check("动态文字".contentEquals(popup.getText()), "dynamic label updates also update the raw preview");
            } finally {
                key.setPressed(false); host.removeView(key);
            }
        });
    }
    private void toolbarHandwriting() throws Exception {
        ui(() -> {
            Object toolbar = bar.getToolbar();
            List<?> keys = (List<?>) get(toolbar, toolbar.getClass(), "mKeys");
            check(keys.size() == 7, "toolbar accepts handwriting, long text and custom icon entries");
            for (int index : new int[]{0, 1, 2, 6}) {
                KeyView key = (KeyView) keys.get(index);
                for (int refresh = 0; refresh < 2; refresh++) {
                    key.invalidateKey();
                    CharSequence label = key.getText();
                    check(label instanceof Spanned, "handwriting toolbar label stays an icon after refresh");
                    ImageSpan[] icons = ((Spanned) label).getSpans(0, label.length(), ImageSpan.class);
                    check(icons.length == 1 && icons[0].getDrawable().getBounds().width() > 0,
                            "handwriting toolbar renders one bounded icon instead of the long caption");
                }
                key.performClick();
                check(lastEvent.getCode() == android.view.KeyEvent.KEYCODE_SETTINGS
                                && "ai_handwriting".equals(lastEvent.getOption()),
                        "handwriting toolbar icon retains the original settings action");
                check("AI手写".contentEquals(key.getContentDescription()),
                        "handwriting toolbar icon keeps its accessible label");
            }
            MenuPanelUi menu = new MenuPanelUi(activity, new LuaTable(), null);
            Spanned menuIcon = (Spanned) menu.icon("AI手写", 0xff172332, 18).getText();
            ImageSpan[] menuImages = menuIcon.getSpans(0, menuIcon.length(), ImageSpan.class);
            Spanned toolbarIcon = (Spanned) ((KeyView) keys.get(0)).getText();
            ImageSpan[] toolbarImages = toolbarIcon.getSpans(0, toolbarIcon.length(), ImageSpan.class);
            check(menuImages[0].getDrawable().getClass() == toolbarImages[0].getDrawable().getClass(),
                    "menu and toolbar use the same native icon renderer");
            KeyView textKey = (KeyView) keys.get(3);
            textKey.invalidateKey();
            TextView text = (TextView) get(textKey, KeyView.class, "mClick");
            check(text.getMaxLines() == 1 && text.getEllipsize() == android.text.TextUtils.TruncateAt.END,
                    "long toolbar labels stay on one ellipsized line after refresh");
            check(text.getMaxWidth() <= ThemeManager.dp2px(160)
                            && text.getMeasuredWidth() <= text.getMaxWidth(),
                    "toolbar text width is bounded even inside a horizontal scroll view");
            check("一个没有配图而且很长的工具栏文字按钮".contentEquals(textKey.getContentDescription()),
                    "ellipsized text keeps the full accessible caption");
            for (int index : new int[]{4, 5}) {
                KeyView key = (KeyView) keys.get(index); key.invalidateKey();
                check(key.getText() instanceof Spanned, "custom and default-initial toolbar icons survive refresh");
            }
            check("ordinary label".contentEquals(ThemeManager.getStyle().getKeyStyle("key").getSpan("ordinary label")),
                    "missing unrelated toolbar images keep the existing text fallback");
        });
    }
    private void candidates() throws Exception {
        ui(() -> {
            check(get(handwriting, AiHandwritingView.class, "candidateView") == bar, "uses the original candidate view");
            check(bar.getParent() == host && bar.getToolbar().getParent() == bar, "toolbar and candidate bar stay in place");
            check(bar.getToolbar().isShown(), "empty handwriting shows the original toolbar");
            check("抬手 3 秒自动识别 · 也可点识别".contentEquals(
                    ((TextView) get(handwriting, AiHandwritingView.class, "status")).getText()),
                    "empty handwriting keeps the existing idle hint");
            check(button(handwriting, "键盘") instanceof KeyView
                    && button(handwriting, "␣") instanceof KeyView
                    && ((KeyView) get(handwriting, AiHandwritingView.class, "clear")).getText().toString().contains("⌫")
                    && "␣".equals(buttonText("␣"))
                    && "发送".equals(((KeyView) get(handwriting, AiHandwritingView.class, "recognize")).getText().toString()),
                    "all four bottom actions use KeyView and show the themed BackSpace icon");
            KeyView enter = (KeyView) get(handwriting, AiHandwritingView.class, "recognize");
            KeyStyle enterStyle = (KeyStyle) get(enter, KeyView.class, "mKeyStyle");
            check(enterStyle.getTextColor() == 0xffc21445 && "enter".equals(((Key) get(handwriting, AiHandwritingView.class, "enterDefinition")).getStyle()),
                    "Enter uses the standard KeyView and theme enter style");
            KeyView delete = (KeyView) get(handwriting, AiHandwritingView.class, "clear");
            Key deleteDefinition = (Key) get(delete, KeyView.class, "mKey");
            check(deleteDefinition.getEvent().isRepeatable(),
                    "delete uses the repeatable BackSpace preset like the main keyboard");
            delete.performClick();
            check(backspaceEvents == 1 && deleted == 0,
                    "empty delete key dispatches the standard BackSpace event");
            enter.performClick();
            check(returnEvents == 1 && lastEvent.getCode() == android.view.KeyEvent.KEYCODE_ENTER,
                    "empty Enter dispatches the standard Return preset event");
            actionLabel = "搜索"; enter.invalidateKey(); handwriting.refreshEnterLabel();
            check("搜索".equals(enter.getText().toString()), "Enter action label refreshes when the host action changes");
            actionLabel = "发送"; enter.invalidateKey(); handwriting.refreshEnterLabel();
            button(handwriting, "␣").performClick(); check(" ".equals(service.committed), "empty space key commits a space");
            longPress(button(handwriting, "␣"));
            check(voiceStarts == 1 && voiceReleases == 1,
                    "long pressing empty space starts speech and releasing stops the press-to-talk session");
        });
        ui(() -> {
            button(handwriting, "␣").performClick();
            check(" ".equals(service.committed), "a short space tap after voice input is not suppressed");
            set(ink, AiHandwritingView.InkCanvas.class, "current", new android.graphics.Path());
            check(!ink.isEmpty(), "a non-empty stroke activates handwriting actions");
            Method refreshActions = AiHandwritingView.class.getDeclaredMethod("updateActionLabels");
            refreshActions.setAccessible(true); refreshActions.invoke(handwriting);
            int dispatchedBefore = returnEvents;
            set(handwriting, AiHandwritingView.class, "active", false);
            button(handwriting, "识别").performClick();
            check(returnEvents == dispatchedBefore,
                    "attached Return KeyView keeps handwriting action instead of sending Return on non-empty ink");
            set(handwriting, AiHandwritingView.class, "active", true);
            words("手", "写", "识", "别", "字", "额外");
        });
        ui(() -> {
            KeyView undo = (KeyView) get(handwriting, AiHandwritingView.class, "undo");
            KeyView clear = (KeyView) get(handwriting, AiHandwritingView.class, "clear");
            KeyView recognize = (KeyView) get(handwriting, AiHandwritingView.class, "recognize");
            check("撤销".contentEquals(undo.getText()) && "清空".contentEquals(clear.getText())
                    && "识别".contentEquals(recognize.getText()),
                    "non-empty ink keeps the three operation keys as KeyView and switches their labels: " + undo.getText() + "/" + clear.getText() + "/" + recognize.getText());
            check(bar.getData().size() == 5, "five real candidates without engine pagination");
            check(!bar.getToolbar().isShown(), "results replace the toolbar");
            bar.showToolbarView(true); bar.show(); bar.update(); bar.show(0);
            ArrayList<CandidateItem> engine = new ArrayList<>(); engine.add(new CandidateItem("engine")); bar.setData(engine);
            check(bar.getData().size() == 5 && bar.getData().get(0).getText().equals("手"), "engine refreshes cannot replace handwriting candidates");
            check(!bar.getToolbar().isShown(), "engine status cannot cover handwriting results");
            bar.onClick(null); check(service.hides == 1, "candidate bar hide button hides the IME instead of expanding");
            ViewGroup list = (ViewGroup) get(bar, CandidateView.class, "mListView");
            Object holder = list.getClass().getMethod("findViewHolderForAdapterPosition", int.class).invoke(list, 0);
            check(holder != null, "uses actual RecyclerView candidate cards");
            ((View) holder.getClass().getField("itemView").get(holder)).performClick();
            check("手".equals(service.committed), "clicking the existing candidate card commits the selected word");
            check(bar.getData().isEmpty() && bar.getToolbar().isShown(), "commit clears candidates and restores toolbar");
            button(handwriting, "键盘").performClick(); check(returns == 1, "bottom keyboard button returns to main keyboard");
        });
    }
    private void reopen() throws Exception {
        ui(() -> {
            Object client = get(handwriting, AiHandwritingView.class, "client");
            Object toolbar = bar.getToolbar(); long started = SystemClock.elapsedRealtime();
            for (int i = 0; i < 20; i++) {
                event(MotionEvent.ACTION_DOWN); event(MotionEvent.ACTION_UP); words("旧");
                host.removeView(handwriting);
                check(ink.isEmpty(), "detach clears private ink");
                check(bar.getData().isEmpty(), "detach clears candidates");
                check(!(Boolean) get(handwriting, AiHandwritingView.class, "disposed"), "detach keeps reusable view alive");
                host.addView(handwriting, new LinearLayout.LayoutParams(-1, 600)); handwriting.resume();
                check(get(handwriting, AiHandwritingView.class, "client") == client, "reopening reuses the recognition client");
                check(bar.getToolbar() == toolbar && toolbar instanceof View && ((View) toolbar).getParent() == bar, "reopening never moves the toolbar");
                if (i == 0) {
                    int dispatchedBefore = returnEvents;
                    set(handwriting, AiHandwritingView.class, "active", false);
                    button(handwriting, "发送").performClick();
                    check(returnEvents == dispatchedBefore,
                            "reattaching Return KeyView restores the handwriting action listener");
                    set(handwriting, AiHandwritingView.class, "active", true);
                }
            }
            getBundle().putLong("twenty_reopens_ms", SystemClock.elapsedRealtime() - started);
            check(!(Boolean) get(client, client.getClass(), "closed"), "temporary hiding does not close reusable networking");
        });
    }
    private void candidateCodes() throws Exception {
        ui(() -> {
            event(MotionEvent.ACTION_DOWN); event(MotionEvent.ACTION_UP); words("你", "好", "你好", "𠮷", "?");
            check(bar.getData().get(0).getComment().isEmpty(), "handwriting text is immediately available before code lookup completes");
            codes.latest().finish("ni", "hao", "ni hao", "ji", "");
            check(bar.getData().get(2).getText().equals("你好") && bar.getData().get(2).getComment().equals("ni hao"),
                    "handwriting candidates show current-schema codes in the existing comment field");
            check(bar.getData().get(4).getText().equals("?") && bar.getData().get(4).getComment().isEmpty(),
                    "a candidate without a code remains selectable");
        });
        ui(() -> {
            ViewGroup list = (ViewGroup) get(bar, CandidateView.class, "mListView");
            Object holder = list.getClass().getMethod("findViewHolderForAdapterPosition", int.class).invoke(list, 0);
            check(holder != null, "annotated handwriting uses the original candidate cards");
            ((View) holder.getClass().getField("itemView").get(holder)).performClick();
            check("你".equals(service.committed), "selecting an annotated candidate commits only its text");
            event(MotionEvent.ACTION_DOWN); event(MotionEvent.ACTION_UP); words("旧"); CodeRequest old = codes.latest();
            event(MotionEvent.ACTION_DOWN); event(MotionEvent.ACTION_UP); words("新");
            old.finish("old-code");
            check(bar.getData().get(0).getText().equals("新") && bar.getData().get(0).getComment().isEmpty(),
                    "new ink rejects a late code response from previous candidates");
            CodeRequest schemaA = codes.latest(); codes.key = "schema-B"; handwriting.refreshCandidateCodes();
            schemaA.finish("schema-A-code");
            check(bar.getData().get(0).getComment().isEmpty(), "schema changes reject old-schema codes");
            codes.latest().finish("schema-B-code");
            check(bar.getData().get(0).getComment().equals("schema-B-code"), "schema changes refresh codes for the same candidate text");
            codes.key = "schema-C"; handwriting.refreshCandidateCodes();
            check(bar.getData().get(0).getComment().isEmpty(), "schema refresh removes old annotations while querying");
            CodeRequest hidden = codes.latest(); handwriting.pause(); handwriting.resume(); hidden.finish("late");
            check(bar.getData().isEmpty(), "closing handwriting rejects late code callbacks");
        });
    }
    private final Bundle metrics = new Bundle();
    private Bundle getBundle() { return metrics; }
    private void debounce() throws Exception {
        ui(() -> {
            set(handwriting, AiHandwritingView.class, "autoRecognize", (Runnable) () -> automatic++);
            event(MotionEvent.ACTION_DOWN); event(MotionEvent.ACTION_UP);
            check("3秒后开始自动识别，继续书写可重置".contentEquals(
                    ((TextView) get(handwriting, AiHandwritingView.class, "status")).getText()),
                    "lifting starts a visible three-second countdown");
        });
        SystemClock.sleep(1700);
        ui(() -> { event(MotionEvent.ACTION_DOWN); event(MotionEvent.ACTION_UP); });
        SystemClock.sleep(1200);
        ui(() -> check(((TextView) get(handwriting, AiHandwritingView.class, "status")).getText()
                        .toString().startsWith("2秒后开始自动识别") && automatic == 0,
                "countdown changes to two seconds after a second stroke resets the deadline"));
        SystemClock.sleep(1000);
        ui(() -> check(((TextView) get(handwriting, AiHandwritingView.class, "status")).getText()
                        .toString().startsWith("1秒后开始自动识别") && automatic == 0,
                "countdown changes to one second before recognition"));
        SystemClock.sleep(1200);
        ui(() -> {
            check(automatic == 1, "exactly one automatic task fires after lifting for three seconds");
            event(MotionEvent.ACTION_DOWN); event(MotionEvent.ACTION_UP);
            Handler handler = (Handler) get(handwriting, AiHandwritingView.class, "autoRecognizeHandler");
            Runnable task = (Runnable) get(handwriting, AiHandwritingView.class, "countdownTick");
            check(handler.hasCallbacks(task), "lifting schedules recognition");
            event(MotionEvent.ACTION_DOWN); check(!handler.hasCallbacks(task), "touching down cancels recognition before lifting");
            event(MotionEvent.ACTION_UP); button(handwriting, "撤销").performClick();
            check(!handler.hasCallbacks(task), "undo cancels pending recognition");
            event(MotionEvent.ACTION_DOWN); event(MotionEvent.ACTION_UP); button(handwriting, "清空").performClick();
            check(!handler.hasCallbacks(task), "clear cancels pending recognition");
            event(MotionEvent.ACTION_DOWN); event(MotionEvent.ACTION_UP); handwriting.pause();
            check(!handler.hasCallbacks(task) && ink.isEmpty(), "hiding cancels pending recognition and clears ink");
            handwriting.resume(); handwriting.dispose();
            Object client = get(handwriting, AiHandwritingView.class, "client");
            check((Boolean) get(client, client.getClass(), "closed"), "final disposal releases networking");
        });
    }
    @Override public void onCreate(Bundle arguments) { super.onCreate(arguments); start(); }
    @Override public void onStart() {
        try {
            metrics.putInt("native_code_checks", HandwritingCodesNativeRegression.run(getTargetContext()));
            initialize(); previewLabels(); toolbarHandwriting(); candidates(); candidateCodes(); reopen(); debounce();
            metrics.putString("stream", "PASS " + checks + " handwriting, key preview, candidate reuse, codes, commit, reopen and debounce checks; "
                    + metrics.getInt("native_code_checks") + " native schema code checks; 20 reopens: " + metrics.getLong("twenty_reopens_ms") + " ms\n");
            finish(Activity.RESULT_OK, metrics);
        } catch (Throwable error) {
            metrics.putString("stream", "FAILED after " + checks + ": " + android.util.Log.getStackTraceString(error)); finish(Activity.RESULT_CANCELED, metrics);
        } finally {
            try { ui(() -> { if (handwriting != null) handwriting.dispose(); if (activity != null) activity.finish(); set(null, TrimeService.class, "sInstance", null); }); } catch (Exception ignored) {}
        }
    }
}
