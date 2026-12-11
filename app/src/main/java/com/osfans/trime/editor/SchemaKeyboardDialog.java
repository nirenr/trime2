package com.osfans.trime.editor;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.*;
import android.widget.*;
import com.androlua.LuaEditor;
import com.osfans.trime.Config;
import com.osfans.trime.KeyboardState;
import com.osfans.trime.R;
import com.osfans.trime.TrimeService;
import com.osfans.trime.core.DataManager;
import com.osfans.trime.theme.KeyboardCatalog;
import com.osfans.trime.theme.SchemaKeyboardConfig;
import java.io.File;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

/** One editor for both the launcher's advanced entry and a theme editor's linked node. */
public final class SchemaKeyboardDialog extends Dialog {
    private final File theme;
    private final KeyboardState state;
    private final Runnable changed, returnToPicker;
    private final String draftBase, draftPatch;
    private final java.util.function.Consumer<String> draftChanged;
    private final EditorAppearance ui;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private LinearLayout root, rows;
    private FrameLayout body;
    private Toolbar toolbar;
    private TextView status;
    private LuaEditor code;
    private boolean closed, busy, customized;
    private String baseline = "", query = "", parseError;
    private SchemaKeyboardConfig.Document document;
    private List<KeyboardCatalog.Item> keyboards = Collections.emptyList();
    private List<SchemaKeyboardSchemes.Item> schemes = Collections.emptyList();
    private Runnable unregisterBack;

    public SchemaKeyboardDialog(Context context, File theme, KeyboardState state, Runnable changed, Runnable returnToPicker) {
        this(context, theme, state, changed, returnToPicker, null, null, null);
    }
    public SchemaKeyboardDialog(Context context, File theme, KeyboardState state, String base, String patch, java.util.function.Consumer<String> changed) {
        this(context, theme, state, null, null, base, patch, changed);
    }
    private SchemaKeyboardDialog(Context context, File theme, KeyboardState state, Runnable changed, Runnable returnToPicker,
                                 String base, String patch, java.util.function.Consumer<String> draftChanged) {
        super(context, Build.VERSION.SDK_INT >= 29 ? android.R.style.Theme_DeviceDefault_DayNight : android.R.style.Theme_DeviceDefault);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        this.theme = theme; this.state = state; this.changed = changed; this.returnToPicker = returnToPicker;
        draftBase = base; draftPatch = patch; this.draftChanged = draftChanged;
        ui = new EditorAppearance(context);
        root = column(); root.setBackgroundColor(ui.surface);
        toolbar = new Toolbar(context); toolbar.setTitle("高级选项"); toolbar.setTitleTextColor(ui.ink);
        toolbar.setNavigationIcon(R.drawable.ic_baseline_arrow_back_24);
        if (toolbar.getNavigationIcon() != null) toolbar.getNavigationIcon().setTint(ui.ink);
        toolbar.setNavigationContentDescription("返回"); toolbar.setNavigationOnClickListener(v -> onBackPressed());
        toolbar.setBackgroundColor(ui.surface); root.addView(toolbar, new LinearLayout.LayoutParams(-1, dp(56)));
        body = new FrameLayout(context); root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        com.osfans.trime.ui.EdgeToEdge.apply(getWindow(), root);
        toolbar.setOnMenuItemClickListener(item -> {
            if (busy) return true;
            if (item.getItemId() == 1) { if (code == null) dismiss(); else saveSource(); }
            else if (item.getItemId() == 2) { if (code == null) showSource(); else leaveSource(); }
            else if (item.getItemId() == 3) { if (code != null) code.search(); }
            else if (item.getItemId() == 4) { if (code != null) code.undo(); }
            else if (item.getItemId() == 5) { if (code != null) code.redo(); }
            return true;
        });
        setOnDismissListener(dialog -> release());
        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) {}
            @Override public void onViewDetachedFromWindow(View view) { release(); }
        });
        menu();
        TextView loading = ui.label("正在扫描所有方案组…", 14, ui.muted, false); loading.setPadding(dp(24), dp(24), dp(24), 0); body.addView(loading);
        load();
    }
    private void release() {
        if (closed) return;
        closed = true; if (unregisterBack != null) unregisterBack.run();
        if (code != null) code.cancelSpanning(); main.removeCallbacksAndMessages(null); worker.shutdownNow();
        if (draftChanged != null && !baseline.equals(draftPatch)) draftChanged.accept(baseline);
    }
    public void show(IBinder token) {
        Window window = getWindow();
        if (window != null && token != null) {
            WindowManager.LayoutParams attributes = window.getAttributes();
            attributes.type = WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG; attributes.token = token;
            window.setAttributes(attributes);
        }
        show();
    }
    @Override protected void onStart() {
        super.onStart();
        Window window = getWindow();
        if (window != null) {
            window.setLayout(-1, -1); window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
            window.setStatusBarColor(ui.surface); window.setNavigationBarColor(ui.surface);
            if (Build.VERSION.SDK_INT >= 23 && Build.VERSION.SDK_INT < 30 && ui.ink == 0xff202938) window.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | (Build.VERSION.SDK_INT >= 26 ? View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR : 0));
        }
        if (Build.VERSION.SDK_INT >= 33) unregisterBack = Api33.register(this);
    }
    private static final class Api33 {
        static Runnable register(SchemaKeyboardDialog dialog) {
            android.window.OnBackInvokedDispatcher dispatcher = dialog.getOnBackInvokedDispatcher();
            android.window.OnBackInvokedCallback callback = dialog::onBackPressed;
            dispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
            return () -> dispatcher.unregisterOnBackInvokedCallback(callback);
        }
    }
    private int dp(float value) { return ui.dp(value); }
    private LinearLayout column() { LinearLayout layout = new LinearLayout(getContext()); layout.setOrientation(LinearLayout.VERTICAL); return layout; }
    private void menu() {
        toolbar.getMenu().clear();
        toolbar.getMenu().add(0, 1, 0, code == null ? "完成" : "保存").setEnabled(!busy).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        toolbar.getMenu().add(0, 2, 1, code == null ? "编辑主题补丁" : "返回可视化").setEnabled(!busy);
        if (code != null) { toolbar.getMenu().add(0, 3, 2, "查找"); toolbar.getMenu().add(0, 4, 3, "撤销"); toolbar.getMenu().add(0, 5, 4, "重做"); }
    }
    private void load() {
        busy = true; menu();
        worker.execute(() -> {
            try {
                File custom = new File(theme, SchemaKeyboardConfig.FILE_NAME);
                boolean exists = draftChanged == null ? custom.isFile() : !draftPatch.isEmpty();
                String source = draftChanged == null ? custom.isFile() ? SchemaKeyboardConfig.readText(custom) : "" : draftPatch;
                String base = draftChanged == null ? SchemaKeyboardConfig.readText(new File(theme, "main.lua")) : draftBase;
                SchemaKeyboardConfig.Document parsed = null; String failure = null;
                try { parsed = SchemaKeyboardConfig.preview(theme, base, source, exists); }
                catch (Exception e) { failure = e.getMessage(); parsed = SchemaKeyboardConfig.sourceDocument(base, source, exists); }
                List<KeyboardCatalog.Item> choices = KeyboardCatalog.read(theme);
                List<SchemaKeyboardSchemes.Item> found = SchemaKeyboardSchemes.scan(new File(Config.getDataDir(), "schemas"), DataManager.getSharedDataDir());
                final SchemaKeyboardConfig.Document next = parsed; final String error = failure;
                main.post(() -> { if (closed) return; baseline = source; customized = exists; document = next; parseError = error; keyboards = choices; schemes = found; busy = false; showList(); });
            } catch (Exception e) { main.post(() -> { if (!closed) { busy = false; menu(); error(e); } }); }
        });
    }
    private void showList() {
        if (code != null) { code.cancelSpanning(); code = null; }
        body.removeAllViews(); toolbar.setTitle("高级选项"); toolbar.setSubtitle(null); menu();
        LinearLayout content = column(); content.setPadding(dp(20), dp(12), dp(20), dp(24));
        TextView title = ui.label("方案默认键盘", 24, ui.ink, true); content.addView(title);
        TextView scope = ui.label(theme.getName() + " · " + state.label, 13, ui.muted, false); scope.setPadding(0, dp(8), 0, dp(18)); content.addView(scope);
        EditText search = new EditText(getContext()); search.setSingleLine(true); search.setTextSize(15); search.setTextColor(ui.ink); search.setHintTextColor(ui.muted);
        search.setHint("搜索方案名称或 ID"); search.setContentDescription("搜索所有方案组的方案"); search.setPadding(dp(14), dp(10), dp(14), dp(10)); search.setBackground(ui.shape(ui.page, 12, ui.outline)); search.setText(query); content.addView(search, new LinearLayout.LayoutParams(-1, dp(48)));
        rows = column(); content.addView(rows);
        status = ui.label(parseError == null ? draftChanged == null ? "选择后自动保存" : "修改后在主题编辑器中保存" : parseError + "。可从菜单编辑 Lua 修复。", 12, ui.muted, false); status.setGravity(Gravity.CENTER); status.setPadding(0, dp(20), 0, dp(3)); content.addView(status);
        TextView note = ui.label("按主题和外观模式分别保存；同一方案 ID 共用设置", 11, ui.muted, false); note.setGravity(Gravity.CENTER); content.addView(note);
        ScrollView scroll = new ScrollView(getContext()); scroll.setFillViewport(true); scroll.addView(content); body.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) { query = s.toString(); renderRows(); }
            public void afterTextChanged(Editable editable) {}
        });
        renderRows();
    }
    private void renderRows() {
        rows.removeAllViews();
        String filter = query.trim().toLowerCase(Locale.ROOT), group = null; int count = 0;
        TextView heading = ui.label("全部方案组", 14, ui.ink, true); heading.setPadding(0, dp(20), 0, dp(4)); rows.addView(heading);
        for (SchemaKeyboardSchemes.Item scheme : schemes) {
            if (!(scheme.name + " " + scheme.id + " " + scheme.group).toLowerCase(Locale.ROOT).contains(filter)) continue;
            if (!scheme.group.equals(group)) {
                group = scheme.group;
                TextView label = ui.label("default".equals(group) ? "默认方案组" : group, 12, ui.muted, false); label.setPadding(0, dp(15), 0, dp(5)); rows.addView(label);
            }
            LinearLayout row = new LinearLayout(getContext()); row.setGravity(Gravity.CENTER_VERTICAL); row.setPadding(0, dp(8), 0, dp(8));
            TextView avatar = ui.label(scheme.name.isEmpty() ? "方" : scheme.name.substring(0, scheme.name.offsetByCodePoints(0, 1)), 16, ui.accent, true);
            avatar.setGravity(Gravity.CENTER); avatar.setBackground(ui.shape(ui.soft, 10, 0)); row.addView(avatar, new LinearLayout.LayoutParams(dp(34), dp(34)));
            LinearLayout text = column(); text.setPadding(dp(10), 0, dp(6), 0); text.addView(ui.label(scheme.name, 14, ui.ink, true)); text.addView(ui.label(scheme.id, 11, ui.muted, false)); row.addView(text, new LinearLayout.LayoutParams(0, -2, 1));
            TextView value = ui.label(summary(scheme.id), 12, ui.accent, false); value.setGravity(Gravity.RIGHT); value.setMaxWidth(dp(100)); row.addView(value); TextView chevron = ui.label(" ›", 20, ui.muted, false); row.addView(chevron);
            ui.clickable(row, ui.surface, 10, 0); row.setOnClickListener(v -> pick(scheme)); row.setMinimumHeight(dp(64)); row.setContentDescription(scheme.name + "，" + scheme.group + "，" + summary(scheme.id));
            row.setEnabled(!busy && parseError == null); rows.addView(row, new LinearLayout.LayoutParams(-1, -2)); count++;
        }
        if (count == 0) { TextView empty = ui.label(schemes.isEmpty() ? "未找到本地方案，请先导入方案" : "没有找到匹配的方案", 14, ui.muted, false); empty.setPadding(0, dp(24), 0, dp(24)); rows.addView(empty); }
    }
    private String summary(String id) {
        if (parseError != null) return "配置无效";
        String value = document.resolve(id, state);
        if (value == null) return "未指定";
        if (value.isEmpty()) return "自动匹配";
        for (KeyboardCatalog.Item item : keyboards) if (item.id.equals(value)) return item.name;
        return value + "（不可用）";
    }
    private void pick(SchemaKeyboardSchemes.Item scheme) {
        if (document == null || busy) return;
        List<String> labels = new ArrayList<>(), ids = new ArrayList<>();
        labels.add(state.fallback() == null ? "未指定 · 使用原有设置" : "继承" + state.fallback().label + "键盘"); ids.add(null);
        labels.add("自动匹配"); ids.add("");
        for (KeyboardCatalog.Item item : keyboards) { labels.add(item.title()); ids.add(item.id); }
        String current = document.hasOverride(scheme.id, state) ? document.resolve(scheme.id, state) : null;
        int checked = ids.indexOf(current);
        LinearLayout title = column(); title.setPadding(dp(24), dp(20), dp(24), dp(10));
        title.addView(ui.label("选择默认键盘", 20, ui.ink, true));
        TextView subtitle = ui.label(scheme.name + " · " + scheme.id + "\n" + theme.getName() + " · " + state.label, 12, ui.muted, false); subtitle.setPadding(0, dp(8), 0, 0); title.addView(subtitle);
        new AlertDialog.Builder(getContext(), Config.getDialogTheme()).setCustomTitle(title)
                .setSingleChoiceItems(labels.toArray(new String[0]), checked, (dialog, which) -> { dialog.dismiss(); saveMapping(scheme, ids.get(which)); })
                .setNegativeButton("取消", null).show();
    }
    private void saveMapping(SchemaKeyboardSchemes.Item scheme, String keyboard) {
        if (busy) return;
        SchemaKeyboardConfig.Document next = document.with(scheme.id, state, keyboard);
        save(null, next, () -> { if (draftChanged == null) Config.clearKeyboard(theme.getName(), scheme.id, state); renderRows(); status.setText((draftChanged == null ? "已保存：" : "已修改：") + scheme.name + " → " + summary(scheme.id)); });
    }
    private void save(String source, Runnable after) {
        save(source, null, after);
    }
    private void save(String source, SchemaKeyboardConfig.Document desired, Runnable after) {
        if (busy) return;
        busy = true; menu();
        worker.execute(() -> {
            try {
                String patch = desired == null ? source : SchemaKeyboardConfig.editMappings(theme, document, desired).source;
                SchemaKeyboardConfig.Document saved = draftChanged == null ? SchemaKeyboardConfig.writeSource(theme, document, patch)
                        : SchemaKeyboardConfig.preview(theme, draftBase, patch, !patch.isEmpty());
                main.post(() -> {
                    if (closed) return; busy = false; document = saved; baseline = saved.source; customized = saved.customized; parseError = null; menu();
                    after.run(); if (draftChanged == null) refreshActiveTheme(); if (changed != null) changed.run();
                });
            } catch (Exception e) { main.post(() -> { if (!closed) { busy = false; menu(); error(e); } }); }
        });
    }
    private void refreshActiveTheme() {
        if (!theme.getAbsolutePath().equals(new File(Config.getThemeDir(Config.getTheme())).getAbsolutePath())) return;
        TrimeService service = TrimeService.getInstance();
        if (service != null && service.getRootView() != null) service.reloadTheme(true);
    }
    private void showSource() {
        body.removeAllViews(); code = new LuaEditor(getContext()); code.setText(baseline); code.setWordWrap(false);
        toolbar.setTitle("方案默认键盘"); toolbar.setSubtitle(theme.getName() + " / " + SchemaKeyboardConfig.FILE_NAME);
        body.addView(code, new FrameLayout.LayoutParams(-1, -1)); menu();
    }
    private void saveSource() { final String source = code.getText().toString(); save(source, () -> Toast.makeText(getContext(), draftChanged == null ? "主题补丁已保存" : "已更新主题草稿", Toast.LENGTH_SHORT).show()); }
    private void leaveSource() {
        if (code == null) return;
        if (baseline.equals(code.getText().toString())) { showList(); return; }
        new AlertDialog.Builder(getContext(), Config.getDialogTheme()).setMessage("有未保存的 Lua 修改")
                .setNegativeButton("继续编辑", null).setNeutralButton("放弃", (dialog, which) -> showList())
                .setPositiveButton("保存", (dialog, which) -> save(code.getText().toString(), this::showList)).show();
    }
    @Override public void onBackPressed() {
        if (busy) return;
        if (code != null) { leaveSource(); return; }
        dismiss(); if (returnToPicker != null) returnToPicker.run();
    }
    private void error(Exception e) { new AlertDialog.Builder(getContext(), Config.getDialogTheme()).setTitle("方案默认键盘").setMessage(e.getMessage()).setPositiveButton("确定", null).show(); }
}
