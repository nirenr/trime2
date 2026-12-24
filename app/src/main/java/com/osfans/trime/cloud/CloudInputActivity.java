/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.cloud;

import android.app.*;
import android.content.*;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.*;
import android.view.*;
import android.widget.*;
import com.osfans.trime.Config;
import com.osfans.trime.TrimeService;
import com.osfans.trime.core.Rime;
import com.osfans.trime.core.SchemaItem;
import com.osfans.trime.ui.EdgeToEdge;
import com.osfans.trime.ui.HomeAppearance;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** One place for cloud providers, the offline translator and its per-schema dictionary. */
public final class CloudInputActivity extends Activity {
    private static final int IMPORT = 31, EXPORT = 32;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final List<CloudHistoryDocument.Entry> entries = new ArrayList<>(), shown = new ArrayList<>();
    private final List<SchemaItem> schemas = new ArrayList<>();
    private HomeAppearance ui;
    private Spinner schemaPicker;
    private TextView status, groupLabel;
    private EditText search;
    private Switch cloud, aiCloud, history;
    private ListView list;
    private ArrayAdapter<CloudHistoryDocument.Entry> adapter;
    private Button add, importButton, exportButton, refresh;
    private String groupPath = "", selectedSchema = "", pendingGroup = "", pendingSchema = "";
    private boolean binding, busy, destroyed;
    private boolean resumed, historyRefreshPending;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable refreshHistory = () -> {
        if (!resumed || destroyed) return;
        if (busy) { historyRefreshPending = true; return; }
        historyRefreshPending = false;
        loadEntries();
    };
    private final Runnable historyChanged = () -> main.post(() -> {
        if (!resumed || destroyed) return;
        main.removeCallbacks(refreshHistory); main.postDelayed(refreshHistory, 100);
    });

    public static void open(Context context) {
        Intent intent = new Intent(context, CloudInputActivity.class);
        if (!(context instanceof Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(intent);
    }
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state); requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (state != null) {
            groupPath = state.getString("groupPath", "");
            selectedSchema = state.getString("schema", "");
            pendingGroup = state.getString("pendingGroup", "");
            pendingSchema = state.getString("pendingSchema", "");
        }
        ui = new HomeAppearance(this, false);
        LinearLayout root = column(); root.setBackgroundColor(ui.page);
        LinearLayout header = row(); header.setPadding(ui.dp(6), ui.dp(6), ui.dp(10), ui.dp(4));
        header.addView(button("返回", this::finish));
        header.addView(ui.text("云输入设置", 20, ui.ink, true), new LinearLayout.LayoutParams(0, -2, 1));
        refresh = button("刷新", this::loadSchemas); header.addView(refresh); root.addView(header);
        // A scrollable list header keeps the dictionary accessible in landscape
        // and with larger system fonts, without nesting scrolling containers.
        LinearLayout body = column();
        LinearLayout options = column(); options.setPadding(ui.dp(16), ui.dp(4), ui.dp(16), ui.dp(8));
        cloud = toggle(options, "云输入", "拼音查询 Google 输入工具", Config.isCloudInput(), value -> {
            Config.setCloudInput(value); TrimeService service = TrimeService.getInstance();
            if (service != null) service.setCloudInputEnabled(value);
        });
        aiCloud = toggle(options, "AI 云输入", "使用已配置的 AI；未配置时使用蓝心小 V", Config.isAiCloudInput(), value -> {
            Config.setAiCloudInput(value); TrimeService service = TrimeService.getInstance();
            if (service != null) service.setAiCloudInputEnabled(value);
        });
        history = toggle(options, "云输入翻译器", "记住在云候选区选中的词，按原始编码离线出词。关闭后保留词库。", Config.isCloudHistory(), value -> {
            Config.setCloudHistory(value); TrimeService service = TrimeService.getInstance();
            if (service != null) service.setCloudHistoryEnabled(value);
        });
        body.addView(options);
        groupLabel = ui.text("云词库", 16, ui.ink, true); groupLabel.setPadding(ui.dp(16), ui.dp(4), ui.dp(16), 0); body.addView(groupLabel);
        schemaPicker = new Spinner(this); schemaPicker.setContentDescription("云词库所属方案");
        LinearLayout pickerRow = row(); pickerRow.setPadding(ui.dp(12), 0, ui.dp(12), 0);
        pickerRow.addView(schemaPicker, new LinearLayout.LayoutParams(-1, ui.dp(48))); body.addView(pickerRow);
        LinearLayout actions = row(); actions.setPadding(ui.dp(12), 0, ui.dp(12), 0);
        add = button("新增", () -> edit(null)); importButton = button("导入", this::importFile); exportButton = button("导出", this::exportFile);
        for (Button button : new Button[]{add, importButton, exportButton}) actions.addView(button, new LinearLayout.LayoutParams(0, ui.dp(44), 1));
        body.addView(actions);
        search = new EditText(this); search.setTextSize(14); search.setSingleLine(true); search.setHint("搜索词条或原始编码");
        search.setTextColor(ui.ink); search.setHintTextColor(ui.muted); search.setPadding(ui.dp(12), 0, ui.dp(12), 0);
        search.setBackground(ui.shape(ui.surface, 10, ui.outline));
        LinearLayout query = row(); query.setPadding(ui.dp(16), ui.dp(6), ui.dp(16), 0);
        query.addView(search, new LinearLayout.LayoutParams(-1, ui.dp(42))); body.addView(query);
        status = ui.text("", 12, ui.muted, false); status.setPadding(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(6)); body.addView(status);
        list = new ListView(this); list.setDivider(null); list.setSelector(android.R.color.transparent); list.addHeaderView(body, null, false);
        ui.fastScroll(list);
        adapter = new ArrayAdapter<CloudHistoryDocument.Entry>(this, android.R.layout.simple_list_item_1, shown) {
            @Override public View getView(int position, View recycled, ViewGroup parent) {
                CloudHistoryDocument.Entry entry = getItem(position);
                LinearLayout card = column(); card.setPadding(ui.dp(14), ui.dp(10), ui.dp(14), ui.dp(10));
                card.addView(ui.text(entry.text, 17, ui.ink, true));
                TextView code = ui.text(entry.code + "    ·    " + entry.count + " 次", 13, ui.muted, false);
                code.setPadding(0, ui.dp(4), 0, 0); card.addView(code);
                LinearLayout wrapper = column(); wrapper.setPadding(ui.dp(16), 0, ui.dp(16), ui.dp(6)); wrapper.addView(ui.listCard(card, 12)); return wrapper;
            }
        };
        list.setAdapter(adapter); list.setOnItemClickListener((a, b, position, id) -> {
            int index = position - list.getHeaderViewsCount();
            if (!busy && index >= 0 && index < shown.size()) edit(shown.get(index));
        });
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root); EdgeToEdge.apply(this, root);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) { filter(); }
            public void afterTextChanged(Editable text) {}
        });
        schemaPicker.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onNothingSelected(AdapterView<?> parent) {}
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (binding || position < 0 || position >= schemas.size()) return;
                String schema = schemas.get(position).getId();
                if (!selectedSchema.equals(schema)) { selectedSchema = schema; loadEntries(); }
            }
        });
    }
    @Override protected void onResume() {
        super.onResume(); resumed = true; CloudHistoryUpdates.add(historyChanged); binding = true;
        cloud.setChecked(Config.isCloudInput()); aiCloud.setChecked(Config.isAiCloudInput()); history.setChecked(Config.isCloudHistory()); binding = false;
        if (!busy) loadSchemas();
    }
    @Override protected void onPause() {
        resumed = false; CloudHistoryUpdates.remove(historyChanged); main.removeCallbacksAndMessages(null);
        super.onPause();
    }
    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString("groupPath", groupPath);
        state.putString("schema", selectedSchema); state.putString("pendingGroup", pendingGroup); state.putString("pendingSchema", pendingSchema);
        super.onSaveInstanceState(state);
    }
    @Override protected void onDestroy() {
        destroyed = true; CloudHistoryUpdates.remove(historyChanged); main.removeCallbacksAndMessages(null);
        io.shutdown(); super.onDestroy();
    }
    private LinearLayout column() { LinearLayout view = new LinearLayout(this); view.setOrientation(LinearLayout.VERTICAL); return view; }
    private LinearLayout row() { LinearLayout view = new LinearLayout(this); view.setGravity(Gravity.CENTER_VERTICAL); return view; }
    private Button button(String text, Runnable work) {
        Button button = new Button(this); button.setText(text); button.setTextColor(ui.accent); button.setTextSize(14); button.setOnClickListener(v -> work.run()); return button;
    }
    private Switch toggle(LinearLayout parent, String title, String detail, boolean checked, Consumer<Boolean> change) {
        LinearLayout card = row(); card.setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(8)); card.setBackground(ui.shape(ui.surface, 12, ui.outline));
        LinearLayout labels = column(); labels.addView(ui.text(title, 15, ui.ink, true));
        labels.addView(ui.text(detail, 12, ui.muted, false)); card.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
        Switch control = new Switch(this); control.setContentDescription(title); control.setChecked(checked);
        control.setOnCheckedChangeListener((button, value) -> { if (!binding) change.accept(value); }); card.addView(control);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2); params.bottomMargin = ui.dp(6); parent.addView(card, params); return control;
    }
    private Rime engine() {
        TrimeService service = TrimeService.getInstance();
        if (service == null || service.getRime() == null || !service.getRime().isReady())
            throw new IllegalStateException("请先启用本输入法；部署切换或同步期间请稍后刷新");
        return service.getRime();
    }
    private void controls() {
        boolean ready = !busy && !selectedSchema.isEmpty();
        schemaPicker.setEnabled(!busy); refresh.setEnabled(!busy); add.setEnabled(ready); importButton.setEnabled(ready); exportButton.setEnabled(ready);
    }
    private <T> void work(String message, Callable<T> task, Consumer<T> done) {
        if (busy) return;
        busy = true; controls(); status.setText(message);
        io.execute(() -> {
            T result = null; Exception failure = null;
            try { result = task.call(); } catch (Exception e) { failure = e; }
            final T value = result; final Exception error = failure;
            runOnUiThread(() -> {
                if (destroyed) return;
                busy = false; controls();
                if (error == null) done.accept(value);
                else { status.setText(error.getMessage() == null ? error.toString() : error.getMessage()); toast(status.getText().toString()); }
                if (historyRefreshPending && resumed) { historyRefreshPending = false; main.post(refreshHistory); }
            });
        });
    }
    private void loadSchemas() {
        if (busy) return;
        String nextGroup = Config.getUserDataDir();
        if (!groupPath.equals(nextGroup)) { selectedSchema = ""; entries.clear(); shown.clear(); adapter.notifyDataSetChanged(); }
        groupPath = nextGroup; groupLabel.setText("云词库 · " + Config.getGroup());
        work("正在读取方案…", () -> engine().cloudHistorySchemas(nextGroup), values -> {
            binding = true; schemas.clear(); schemas.addAll(Arrays.asList(values));
            List<String> labels = new ArrayList<>(); int index = 0;
            for (int i = 0; i < schemas.size(); i++) {
                SchemaItem item = schemas.get(i); labels.add(item.getName().isEmpty() || item.getName().equals(item.getId()) ? item.getId() : item.getName() + " · " + item.getId());
                if (item.getId().equals(selectedSchema)) index = i;
            }
            schemaPicker.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, labels));
            if (!schemas.isEmpty()) { selectedSchema = schemas.get(index).getId(); schemaPicker.setSelection(index); }
            else selectedSchema = "";
            binding = false; controls(); loadEntries();
        });
    }
    private void loadEntries() {
        entries.clear(); shown.clear(); adapter.notifyDataSetChanged();
        if (selectedSchema.isEmpty()) { status.setText("当前方案组没有可管理的输入方案"); return; }
        String group = groupPath, schema = selectedSchema;
        work("正在读取云词库…", () -> engine().cloudHistoryEntries(group, schema), values -> { entries.addAll(values); filter(); });
    }
    private void filter() {
        String query = search.getText().toString().toLowerCase(Locale.ROOT); shown.clear();
        for (CloudHistoryDocument.Entry entry : entries)
            if (entry.text.toLowerCase(Locale.ROOT).contains(query) || entry.code.toLowerCase(Locale.ROOT).contains(query)) shown.add(entry);
        adapter.notifyDataSetChanged();
        if (!busy) status.setText(entries.isEmpty() ? "暂无云词。开启翻译器后，在云候选区点击选中的词会立即记录。" : "共 " + entries.size() + " 条 · 显示 " + shown.size() + " 条 · 点击词条编辑");
    }
    private void edit(CloudHistoryDocument.Entry before) {
        if (busy || selectedSchema.isEmpty()) return;
        String group = groupPath, schema = selectedSchema;
        LinearLayout form = column(); form.setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0);
        EditText text = new EditText(this); text.setHint("词条"); text.setSingleLine(true); if (before != null) text.setText(before.text); form.addView(text);
        EditText code = new EditText(this); code.setHint("原始编码（与输入时一致）"); code.setSingleLine(true); if (before != null) code.setText(before.code); form.addView(code);
        AlertDialog.Builder builder = new AlertDialog.Builder(this).setTitle(before == null ? "新增云词" : "编辑云词").setView(form).setNegativeButton("取消", null).setPositiveButton("保存", null);
        if (before != null) builder.setNeutralButton("删除", (dialog, which) -> new AlertDialog.Builder(this).setTitle("删除“" + before.text + "”？")
                .setNegativeButton("取消", null).setPositiveButton("删除", (a, b) -> save(group, schema, before, null)).show());
        AlertDialog dialog = builder.create(); dialog.setOnShowListener(a -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {
                CloudHistoryDocument.Entry after = new CloudHistoryDocument.Entry(code.getText().toString(), text.getText().toString(), before == null ? 1 : before.count);
                dialog.dismiss(); save(group, schema, before, after);
            } catch (IllegalArgumentException e) { code.setError(e.getMessage()); }
        })); dialog.show();
    }
    private void save(String group, String schema, CloudHistoryDocument.Entry before, CloudHistoryDocument.Entry after) {
        work("正在保存…", () -> {
            if (!engine().editCloudHistory(group, schema, before, after)) throw new IOException("保存失败，请确认引擎就绪、方案组未切换且存储空间充足");
            return true;
        }, value -> { toast(after == null ? "已删除" : "已保存"); loadEntries(); });
    }
    private void importFile() {
        pendingGroup = groupPath; pendingSchema = selectedSchema;
        try { startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), IMPORT); }
        catch (ActivityNotFoundException e) { toast("未找到文件选择器"); }
    }
    private void exportFile() {
        pendingGroup = groupPath; pendingSchema = selectedSchema;
        try { startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("text/plain")
                .putExtra(Intent.EXTRA_TITLE, "cloud-history-" + selectedSchema.replaceAll("[^\\p{L}\\p{N}_-]", "_") + ".txt"), EXPORT); }
        catch (ActivityNotFoundException e) { toast("未找到文件选择器"); }
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if ((request != IMPORT && request != EXPORT) || result != RESULT_OK || data == null || data.getData() == null) return;
        final android.net.Uri uri = data.getData(); String group = pendingGroup, schema = pendingSchema;
        work(request == IMPORT ? "正在导入…" : "正在导出…", () -> {
            if (schema.isEmpty()) throw new IOException("未选择词库所属方案");
            if (request == IMPORT) {
                CloudHistoryDocument document;
                try (InputStream input = getContentResolver().openInputStream(uri)) {
                    if (input == null) throw new IOException("无法读取文件");
                    document = CloudHistoryDocument.read(input);
                }
                if (!document.schema.isEmpty() && !document.schema.equals(schema))
                    throw new IOException("文件属于方案“" + document.schema + "”，请先选择对应方案再导入");
                if (!engine().importCloudHistory(group, schema, document.entries)) throw new IOException("导入失败，请确认引擎就绪且方案组未切换");
                return document.entries.size();
            }
            List<CloudHistoryDocument.Entry> values = engine().cloudHistoryEntries(group, schema);
            try (OutputStream output = getContentResolver().openOutputStream(uri, "wt")) {
                if (output == null) throw new IOException("无法写入文件");
                new CloudHistoryDocument(schema, values).write(output);
            }
            return values.size();
        }, count -> { toast((request == IMPORT ? "已合并 " : "已导出 ") + count + " 条"); loadEntries(); });
    }
    private void toast(String message) { Toast.makeText(this, message, Toast.LENGTH_LONG).show(); }
}
