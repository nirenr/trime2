/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.dialog;

import android.app.AlertDialog;
import android.content.Context;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.Gravity;
import android.widget.*;
import com.osfans.trime.Config;
import com.osfans.trime.KeyboardState;
import com.osfans.trime.R;
import com.osfans.trime.TrimeService;
import com.osfans.trime.core.Rime;
import com.osfans.trime.editor.SchemaKeyboardDialog;
import com.osfans.trime.theme.KeyboardCatalog;
import com.osfans.trime.theme.SchemaKeyboardConfig;
import com.osfans.trime.theme.ThemeManager;
import com.osfans.trime.ui.HomeAppearance;
import java.io.File;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Immediate current-schema selection, plus the theme-local advanced editor. */
public class KeyboardDialog {
    private final Context context;
    private final KeyboardState state;
    private final Runnable saved;
    private final File theme;
    private final String schema;
    private final HomeAppearance ui;
    private final AlertDialog dialog;
    private final LinearLayout options;
    private final LinearLayout advanced;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean closed, busy;
    private IBinder token;

    public KeyboardDialog(Context context) { this(context, Config.getKeyboardState()); }
    public KeyboardDialog(Context context, KeyboardState state) { this(context, state, null); }
    public KeyboardDialog(Context context, KeyboardState state, Runnable saved) {
        this.context = context; this.state = state; this.saved = saved;
        theme = new File(Config.getThemeDir(Config.getTheme(state)));
        schema = Rime.getCurrentRimeSchema(); ui = new HomeAppearance(context, false);
        LinearLayout content = column(); content.setPadding(dp(16), dp(4), dp(16), dp(4));
        options = column(); TextView loading = ui.text("正在读取键盘…", 14, ui.muted, false); options.addView(loading);
        ScrollView scroll = new ScrollView(context) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int maximum = Math.min(dp(430), context.getResources().getDisplayMetrics().heightPixels / 2);
                super.onMeasure(widthSpec, android.view.View.MeasureSpec.makeMeasureSpec(maximum, android.view.View.MeasureSpec.AT_MOST));
            }
        }; scroll.addView(options);
        content.addView(scroll, new LinearLayout.LayoutParams(-1, -2));
        advanced = new LinearLayout(context); advanced.setGravity(Gravity.CENTER_VERTICAL); advanced.setPadding(dp(12), dp(12), dp(12), dp(12));
        ImageView icon = new ImageView(context); icon.setImageResource(R.drawable.ic_baseline_tune_24); icon.setColorFilter(ui.accent); advanced.addView(icon, new LinearLayout.LayoutParams(dp(24), dp(24)));
        LinearLayout copy = column(); copy.setPadding(dp(12), 0, dp(6), 0); copy.addView(ui.text("高级选项", 14, ui.ink, true)); copy.addView(ui.text("为其他方案指定默认键盘", 12, ui.muted, false)); advanced.addView(copy, new LinearLayout.LayoutParams(0, -2, 1)); advanced.addView(ui.text("›", 22, ui.accent, false));
        ui.clickable(advanced, ui.soft, 12, 0, view -> openAdvanced());
        LinearLayout.LayoutParams entry = new LinearLayout.LayoutParams(-1, -2); entry.topMargin = dp(12); content.addView(advanced, entry);
        dialog = new AlertDialog.Builder(context, ThemeManager.getDialogTheme()).setTitle("选择默认键盘 · " + state.label)
                .setView(content).setNegativeButton("取消", null).create();
        dialog.setOnDismissListener(ignored -> release());
        content.addOnAttachStateChangeListener(new android.view.View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(android.view.View view) {}
            @Override public void onViewDetachedFromWindow(android.view.View view) { release(); }
        });
        load();
    }
    private void release() { if (closed) return; closed = true; worker.shutdownNow(); main.removeCallbacksAndMessages(null); }
    private int dp(float value) { return Math.round(value * context.getResources().getDisplayMetrics().density); }
    private LinearLayout column() { LinearLayout view = new LinearLayout(context); view.setOrientation(LinearLayout.VERTICAL); return view; }
    private void openAdvanced() {
        dialog.dismiss();
        new SchemaKeyboardDialog(context, theme, state, saved,
                () -> new KeyboardDialog(context, state, saved).show(token)).show(token);
    }
    private void load() {
        worker.execute(() -> {
            try {
                List<KeyboardCatalog.Item> keyboards = KeyboardCatalog.read(theme);
                SchemaKeyboardConfig.Document document = SchemaKeyboardConfig.read(theme);
                String current = Config.getKeyboard(theme.getName(), schema, state);
                boolean inherited = state.fallback() != null && !document.hasOverride(schema, state)
                        && (document.resolve(schema, state) != null || !Config.hasKeyboardOverride(schema, state));
                main.post(() -> {
                    if (closed) return; options.removeAllViews();
                    if (!SchemaKeyboardConfig.validId(schema)) { options.addView(ui.text("请先选择输入方案，也可以从高级选项设置其他方案。", 14, ui.muted, false)); return; }
                    options.addView(ui.text("当前方案：" + schema, 12, ui.muted, false));
                    if (state.fallback() != null) option("继承" + state.fallback().label + "键盘", null, inherited, document);
                    option("自动匹配", "", !inherited && current.isEmpty(), document);
                    for (KeyboardCatalog.Item keyboard : keyboards) option(keyboard.title(), keyboard.id, !inherited && keyboard.id.equals(current), document);
                });
            } catch (Exception e) { main.post(() -> { if (!closed) { options.removeAllViews(); options.addView(ui.text(e.getMessage() + "。请从高级选项编辑 Lua 修复。", 13, ui.muted, false)); } }); }
        });
    }
    private void option(String name, String keyboard, boolean checked, SchemaKeyboardConfig.Document document) {
        RadioButton button = new RadioButton(context); button.setText(name); button.setTextSize(14); button.setTextColor(ui.ink); button.setChecked(checked); button.setPadding(dp(6), dp(10), dp(6), dp(10));
        button.setOnClickListener(view -> {
            if (busy) return; busy = true; dialog.setCancelable(false); advanced.setEnabled(false); dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(false);
            worker.execute(() -> {
                try {
                    SchemaKeyboardConfig.writeMappings(theme, document, document.with(schema, state, keyboard));
                    Config.clearKeyboard(theme.getName(), schema, state);
                    main.post(() -> {
                        if (closed) return; dialog.dismiss();
                        TrimeService service = TrimeService.getInstance();
                        if (service != null && theme.getAbsolutePath().equals(new File(Config.getThemeDir(Config.getTheme())).getAbsolutePath())) service.reloadTheme(true);
                        if (saved != null) saved.run();
                    });
                } catch (Exception e) { main.post(() -> { if (!closed) { busy = false; dialog.setCancelable(true); advanced.setEnabled(true); dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(true); button.setChecked(checked); new AlertDialog.Builder(context).setMessage(e.getMessage()).setPositiveButton("确定", null).show(); } }); }
            });
        });
        options.addView(button, new LinearLayout.LayoutParams(-1, -2));
    }
    public void show() { show(null); }
    public void show(IBinder token) { this.token = token; AppearanceDialogSupport.show(dialog, token); }
}
