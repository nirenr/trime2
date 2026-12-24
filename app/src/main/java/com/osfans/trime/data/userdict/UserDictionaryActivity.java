/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.data.userdict;

import android.app.*;
import android.content.*;
import android.os.Bundle;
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

/** Manage the current group's native Rime user dictionaries without reopening locked databases. */
public final class UserDictionaryActivity extends Activity {
    private static final int IMPORT = 31, EXPORT = 32;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final List<UserDictionaryDocument.Entry> entries = new ArrayList<>(), shown = new ArrayList<>();
    private final List<SchemaItem> dictionaries = new ArrayList<>();
    private HomeAppearance ui;
    private Spinner dictionaryPicker;
    private TextView status, groupLabel;
    private EditText search;
    private ListView list;
    private ArrayAdapter<UserDictionaryDocument.Entry> adapter;
    private Button add, importButton, exportButton, refresh;
    private String groupPath = "", selectedDictionary = "", pendingGroup = "", pendingDictionary = "";
    private boolean binding, busy, destroyed;
    public static void open(Context context) {
        Intent intent = new Intent(context, UserDictionaryActivity.class);
        if (!(context instanceof Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(intent);
    }
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state); requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (state != null) {
            groupPath = state.getString("groupPath", "");
            selectedDictionary = state.getString("dictionary", "");
            pendingGroup = state.getString("pendingGroup", "");
            pendingDictionary = state.getString("pendingDictionary", "");
        }
        ui = new HomeAppearance(this, false);
        LinearLayout root = column(); root.setBackgroundColor(ui.page);
        LinearLayout header = row(); header.setPadding(ui.dp(6), ui.dp(6), ui.dp(10), ui.dp(4));
        header.addView(button("返回", this::finish));
        header.addView(ui.text("用户词库管理", 20, ui.ink, true), new LinearLayout.LayoutParams(0, -2, 1));
        refresh = button("刷新", this::loadDictionaries); header.addView(refresh); root.addView(header);
        // A scrollable list header keeps the dictionary accessible in landscape
        // and with larger system fonts, without nesting scrolling containers.
        LinearLayout body = column();
        groupLabel = ui.text("用户词库", 16, ui.ink, true); groupLabel.setPadding(ui.dp(16), ui.dp(4), ui.dp(16), 0); body.addView(groupLabel);
        dictionaryPicker = new Spinner(this); dictionaryPicker.setContentDescription("选择用户词库");
        LinearLayout pickerRow = row(); pickerRow.setPadding(ui.dp(12), 0, ui.dp(12), 0);
        pickerRow.addView(dictionaryPicker, new LinearLayout.LayoutParams(-1, ui.dp(48))); body.addView(pickerRow);
        TextView help = ui.text("多个方案可能共用同一词库。编码为 Rime 保存的词库编码；双拼等方案通常使用完整拼音音节，以空格分隔。", 12, ui.muted, false);
        help.setPadding(ui.dp(16), 0, ui.dp(16), ui.dp(6)); body.addView(help);
        LinearLayout actions = row(); actions.setPadding(ui.dp(12), 0, ui.dp(12), 0);
        add = button("新增", () -> edit(null)); importButton = button("导入", this::importFile); exportButton = button("导出", this::exportFile);
        for (Button button : new Button[]{add, importButton, exportButton}) actions.addView(button, new LinearLayout.LayoutParams(0, ui.dp(44), 1));
        body.addView(actions);
        search = new EditText(this); search.setTextSize(14); search.setSingleLine(true); search.setHint("搜索词条或词库编码");
        search.setTextColor(ui.ink); search.setHintTextColor(ui.muted); search.setPadding(ui.dp(12), 0, ui.dp(12), 0);
        search.setBackground(ui.shape(ui.surface, 10, ui.outline));
        LinearLayout query = row(); query.setPadding(ui.dp(16), ui.dp(6), ui.dp(16), 0);
        query.addView(search, new LinearLayout.LayoutParams(-1, ui.dp(42))); body.addView(query);
        status = ui.text("", 12, ui.muted, false); status.setPadding(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(6)); body.addView(status);
        list = new ListView(this); list.setDivider(null); list.setSelector(android.R.color.transparent); list.addHeaderView(body, null, false);
        ui.fastScroll(list);
        adapter = new ArrayAdapter<UserDictionaryDocument.Entry>(this, android.R.layout.simple_list_item_1, shown) {
            @Override public View getView(int position, View recycled, ViewGroup parent) {
                UserDictionaryDocument.Entry entry = getItem(position);
                LinearLayout card = column(); card.setPadding(ui.dp(14), ui.dp(10), ui.dp(14), ui.dp(10));
                card.addView(ui.text(entry.text, 17, ui.ink, true));
                TextView code = ui.text(entry.displayCode() + (entry.isConstructed() ? " · 自动造词" : "") + "    ·    " + entry.count + " 次", 13, ui.muted, false);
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
        dictionaryPicker.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onNothingSelected(AdapterView<?> parent) {}
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (binding || position < 0 || position >= dictionaries.size()) return;
                String dictionary = dictionaries.get(position).getId();
                if (!selectedDictionary.equals(dictionary)) { selectedDictionary = dictionary; loadEntries(); }
            }
        });
    }
    @Override protected void onResume() {
        super.onResume();
        if (!busy) loadDictionaries();
    }
    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString("groupPath", groupPath);
        state.putString("dictionary", selectedDictionary); state.putString("pendingGroup", pendingGroup); state.putString("pendingDictionary", pendingDictionary);
        super.onSaveInstanceState(state);
    }
    @Override protected void onDestroy() {
        destroyed = true;
        io.shutdown(); super.onDestroy();
    }
    private LinearLayout column() { LinearLayout view = new LinearLayout(this); view.setOrientation(LinearLayout.VERTICAL); return view; }
    private LinearLayout row() { LinearLayout view = new LinearLayout(this); view.setGravity(Gravity.CENTER_VERTICAL); return view; }
    private Button button(String text, Runnable work) {
        Button button = new Button(this); button.setText(text); button.setTextColor(ui.accent); button.setTextSize(14); button.setOnClickListener(v -> work.run()); return button;
    }
    private Rime engine() {
        TrimeService service = TrimeService.getInstance();
        if (service == null || service.getRime() == null || !service.getRime().isReady())
            throw new IllegalStateException("请先启用本输入法；部署切换或同步期间请稍后刷新");
        return service.getRime();
    }
    private void controls() {
        boolean ready = !busy && !selectedDictionary.isEmpty();
        dictionaryPicker.setEnabled(!busy); refresh.setEnabled(!busy); add.setEnabled(ready); importButton.setEnabled(ready); exportButton.setEnabled(ready);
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
            });
        });
    }
    private void loadDictionaries() {
        if (busy) return;
        String nextGroup = Config.getUserDataDir();
        if (!groupPath.equals(nextGroup)) { selectedDictionary = ""; entries.clear(); shown.clear(); adapter.notifyDataSetChanged(); }
        groupPath = nextGroup; groupLabel.setText("用户词库 · " + Config.getGroup());
        work("正在读取用户词库列表…", () -> engine().userDictionaries(nextGroup), values -> {
            binding = true; dictionaries.clear(); dictionaries.addAll(Arrays.asList(values));
            List<String> labels = new ArrayList<>(); int index = 0;
            for (int i = 0; i < dictionaries.size(); i++) {
                SchemaItem item = dictionaries.get(i); labels.add(item.getName().isEmpty() || item.getName().equals(item.getId()) ? item.getId() : item.getName() + " · " + item.getId());
                if (item.getId().equals(selectedDictionary)) index = i;
            }
            dictionaryPicker.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, labels));
            if (!dictionaries.isEmpty()) { selectedDictionary = dictionaries.get(index).getId(); dictionaryPicker.setSelection(index); }
            else selectedDictionary = "";
            binding = false; controls(); loadEntries();
        });
    }
    private void loadEntries() {
        entries.clear(); shown.clear(); adapter.notifyDataSetChanged();
        if (selectedDictionary.isEmpty()) { status.setText("当前方案组没有可管理的用户词库"); return; }
        String group = groupPath, dictionary = selectedDictionary;
        work("正在读取用户词库…", () -> engine().userDictionaryEntries(group, dictionary), values -> { entries.addAll(values); filter(); });
    }
    private void filter() {
        String query = search.getText().toString().toLowerCase(Locale.ROOT); shown.clear();
        for (UserDictionaryDocument.Entry entry : entries)
            if (entry.text.toLowerCase(Locale.ROOT).contains(query) || entry.code.toLowerCase(Locale.ROOT).contains(query)) shown.add(entry);
        adapter.notifyDataSetChanged();
        if (!busy) status.setText(entries.isEmpty() ? "暂无用户词条。可新增或导入；日常输入学习的词条也保存在这里。" : "共 " + entries.size() + " 条 · 显示 " + shown.size() + " 条 · 点击词条编辑");
    }
    private void edit(UserDictionaryDocument.Entry before) {
        if (busy || selectedDictionary.isEmpty()) return;
        String group = groupPath, dictionary = selectedDictionary;
        LinearLayout form = column(); form.setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0);
        EditText text = new EditText(this); text.setHint("词条"); text.setSingleLine(true); if (before != null) text.setText(before.text); form.addView(text);
        EditText code = new EditText(this); code.setHint("词库编码（拼音使用空格分隔的完整音节）"); code.setSingleLine(true); if (before != null) code.setText(before.displayCode()); form.addView(code);
        AlertDialog.Builder builder = new AlertDialog.Builder(this).setTitle(before == null ? "新增词条" : "编辑词条").setView(form).setNegativeButton("取消", null).setPositiveButton("保存", null);
        if (before != null) builder.setNeutralButton("删除", (dialog, which) -> new AlertDialog.Builder(this).setTitle("删除“" + before.text + "”？")
                .setNegativeButton("取消", null).setPositiveButton("删除", (a, b) -> save(group, dictionary, before, null)).show());
        AlertDialog dialog = builder.create(); dialog.setOnShowListener(a -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {
                String storedCode = code.getText().toString();
                if (before != null && before.isConstructed()) storedCode = UserDictionaryDocument.CONSTRUCTED_PREFIX + storedCode;
                UserDictionaryDocument.Entry after = new UserDictionaryDocument.Entry(storedCode, text.getText().toString(), before == null ? 1 : before.count);
                dialog.dismiss(); save(group, dictionary, before, after);
            } catch (IllegalArgumentException e) { code.setError(e.getMessage()); }
        })); dialog.show();
    }
    private void save(String group, String dictionary, UserDictionaryDocument.Entry before, UserDictionaryDocument.Entry after) {
        work("正在保存…", () -> {
            if (!engine().editUserDictionary(group, dictionary, before, after)) throw new IOException("保存失败，请确认引擎就绪、方案组未切换且存储空间充足");
            return true;
        }, value -> { toast(after == null ? "已删除" : "已保存"); loadEntries(); });
    }
    private void importFile() {
        pendingGroup = groupPath; pendingDictionary = selectedDictionary;
        try { startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), IMPORT); }
        catch (ActivityNotFoundException e) { toast("未找到文件选择器"); }
    }
    private void exportFile() {
        pendingGroup = groupPath; pendingDictionary = selectedDictionary;
        try { startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("text/plain")
                .putExtra(Intent.EXTRA_TITLE, "user-dictionary-" + selectedDictionary.replaceAll("[^\\p{L}\\p{N}_-]", "_") + ".txt"), EXPORT); }
        catch (ActivityNotFoundException e) { toast("未找到文件选择器"); }
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if ((request != IMPORT && request != EXPORT) || result != RESULT_OK || data == null || data.getData() == null) return;
        final android.net.Uri uri = data.getData(); String group = pendingGroup, dictionary = pendingDictionary;
        work(request == IMPORT ? "正在导入…" : "正在导出…", () -> {
            if (dictionary.isEmpty()) throw new IOException("未选择用户词库");
            if (request == IMPORT) {
                UserDictionaryDocument document;
                try (InputStream input = getContentResolver().openInputStream(uri)) {
                    if (input == null) throw new IOException("无法读取文件");
                    document = UserDictionaryDocument.read(input);
                }
                if (!document.dictionary.isEmpty() && !document.dictionary.equals(dictionary))
                    throw new IOException("文件属于词库“" + document.dictionary + "”，请先选择对应词库再导入");
                if (!engine().importUserDictionary(group, dictionary, document.entries)) throw new IOException("导入失败，请确认引擎就绪且方案组未切换");
                return document.entries.size();
            }
            List<UserDictionaryDocument.Entry> values = engine().userDictionaryEntries(group, dictionary);
            try (OutputStream output = getContentResolver().openOutputStream(uri, "wt")) {
                if (output == null) throw new IOException("无法写入文件");
                new UserDictionaryDocument(dictionary, values).write(output);
            }
            return values.size();
        }, count -> { toast((request == IMPORT ? "已合并 " : "已导出 ") + count + " 条"); loadEntries(); });
    }
    private void toast(String message) { Toast.makeText(this, message, Toast.LENGTH_LONG).show(); }
}
