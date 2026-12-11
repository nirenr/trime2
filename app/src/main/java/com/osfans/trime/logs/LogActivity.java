/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.logs;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.format.Formatter;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ArrayAdapter;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import android.content.FileProvider;
import com.osfans.trime.Config;
import com.osfans.trime.core.RimeOperationLog;
import com.osfans.trime.core.RimeOperationNotifications;
import com.osfans.trime.dialog.RimeOperationActivity;
import com.osfans.trime.ui.EdgeToEdge;
import com.osfans.trime.ui.HomeAppearance;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Read-only log viewer. It never starts an engine operation or clears system log buffers. */
public final class LogActivity extends Activity {
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<RimeOperationLog.Snapshot> history = new ArrayList<>();
    private final List<File> files = new ArrayList<>();
    private final List<Object> displayed = new ArrayList<>();
    private final Button[] tabs = new Button[3];
    private HomeAppearance ui;
    private TextView info, code, empty;
    private EditText search;
    private Button copy, share;
    private LinearLayout levelControls;
    private Spinner levelPicker;
    private CheckBox highlighting;
    private RuntimeLogDocument.Level minimumLevel = RuntimeLogDocument.Level.ALL;
    private RuntimeLogDocument runtimeDocument = RuntimeLogDocument.parse("");
    private boolean highlightEnabled = true;
    private ListView list;
    private ScrollView console;
    private ArrayAdapter<Object> adapter;
    private File selectedFile, logDirectory;
    private String text = "", shownText = "";
    private int tab, generation;
    private boolean destroyed, loading;
    private Future<?> task;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state); requestWindowFeature(Window.FEATURE_NO_TITLE);
        ui = new HomeAppearance(this, false);
        if (state != null) {
            tab = Math.max(0, Math.min(2, state.getInt("tab", 0)));
            int level = Math.max(0, Math.min(RuntimeLogDocument.Level.values().length - 1, state.getInt("level", 0)));
            minimumLevel = RuntimeLogDocument.Level.values()[level];
            highlightEnabled = state.getBoolean("highlight", true);
        }
        build();
        if (state != null) search.setText(state.getString("query", ""));
        load();
    }

    private void build() {
        LinearLayout root = column(); root.setBackgroundColor(ui.page); root.setFocusableInTouchMode(true);
        LinearLayout header = row(); header.setPadding(ui.dp(6), ui.dp(6), ui.dp(10), ui.dp(4));
        header.addView(button("返回", this::back));
        TextView title = ui.text("查看日志", 20, ui.ink, true);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        header.addView(button("刷新", this::load)); root.addView(header);
        LinearLayout categories = row(); categories.setPadding(ui.dp(12), 0, ui.dp(12), 0);
        String[] names = {"运行日志", "部署与同步", "文件日志"};
        for (int i = 0; i < names.length; i++) {
            final int choice = i;
            tabs[i] = button(names[i], () -> {
                if (tab == choice) return;
                tab = choice; selectedFile = null; search.setText(""); load();
            });
            categories.addView(tabs[i], new LinearLayout.LayoutParams(0, ui.dp(46), 1));
        }
        root.addView(categories);
        info = ui.text("", 12, ui.muted, false); info.setPadding(ui.dp(16), ui.dp(10), ui.dp(16), ui.dp(8));
        root.addView(info);
        LinearLayout actions = row(); actions.setPadding(ui.dp(12), 0, ui.dp(8), ui.dp(8));
        search = new EditText(this); search.setSingleLine(true); search.setTextSize(14);
        search.setHint("筛选关键词"); search.setTextColor(ui.ink); search.setHintTextColor(ui.muted);
        search.setPadding(ui.dp(12), 0, ui.dp(12), 0); search.setBackground(ui.shape(ui.surface, 10, ui.outline));
        actions.addView(search, new LinearLayout.LayoutParams(0, ui.dp(44), 1));
        copy = button("复制", this::copy); share = button("分享", this::share);
        actions.addView(copy); actions.addView(share); root.addView(actions);
        levelControls = row(); levelControls.setPadding(ui.dp(16), 0, ui.dp(12), ui.dp(8));
        levelControls.addView(ui.text("日志级别", 13, ui.muted, false));
        levelPicker = new Spinner(this); levelPicker.setContentDescription("最低日志级别");
        levelPicker.setAdapter(new ArrayAdapter<RuntimeLogDocument.Level>(this,
                android.R.layout.simple_spinner_dropdown_item, RuntimeLogDocument.Level.values()) {
            @Override public View getView(int position, View recycled, ViewGroup parent) {
                TextView view = (TextView)super.getView(position, recycled, parent);
                view.setTextColor(ui.ink); view.setTextSize(13); return view;
            }
        });
        levelPicker.setSelection(minimumLevel.ordinal());
        levelControls.addView(levelPicker, new LinearLayout.LayoutParams(0, ui.dp(44), 1));
        highlighting = new CheckBox(this); highlighting.setText("高亮"); highlighting.setTextSize(13);
        highlighting.setTextColor(ui.ink); highlighting.setChecked(highlightEnabled);
        levelControls.addView(highlighting); root.addView(levelControls);
        FrameLayout body = new FrameLayout(this); root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        list = new ListView(this); list.setDivider(null); list.setPadding(ui.dp(12), 0, ui.dp(12), 0);
        adapter = new ArrayAdapter<Object>(this, android.R.layout.simple_list_item_1, displayed) {
            @Override public View getView(int position, View recycled, ViewGroup parent) {
                Object item = getItem(position);
                LinearLayout card = column(); card.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12));
                card.setBackground(ui.shape(ui.surface, 12, ui.outline));
                String title, description;
                int color = ui.ink;
                if (item instanceof RimeOperationLog.Snapshot) {
                    RimeOperationLog.Snapshot entry = (RimeOperationLog.Snapshot) item;
                    title = (entry.synchronization ? "用户词库同步" : "Rime 部署") + " · "
                            + (entry.active ? "进行中" : entry.success ? "已完成" : "未完成");
                    description = date(entry.startedAt) + " · 方案组：" + entry.group + "\n"
                            + (entry.active ? entry.stage : entry.summary) + " · " + entry.elapsed / 1000 + " 秒";
                    if (!entry.active && !entry.success) color = ui.dark ? 0xffffa4a4 : 0xffad3030;
                } else {
                    File file = (File) item; title = file.getName();
                    description = date(file.lastModified()) + " · " + Formatter.formatFileSize(LogActivity.this, file.length());
                }
                card.addView(ui.text(title, 15, color, true));
                TextView summary = ui.text(description, 12, ui.muted, false); summary.setPadding(0, ui.dp(5), 0, 0);
                card.addView(summary);
                LinearLayout wrapper = column(); wrapper.setPadding(0, 0, 0, ui.dp(8)); wrapper.addView(card);
                return wrapper;
            }
        };
        list.setAdapter(adapter); list.setOnItemClickListener((parent, view, position, id) -> {
            Object item = adapter.getItem(position);
            if (item instanceof File) readFile((File) item);
            else startActivity(new Intent(this, RimeOperationActivity.class).putExtra(
                    RimeOperationActivity.EXTRA_OPERATION_ID, ((RimeOperationLog.Snapshot) item).id));
        }); body.addView(list, new FrameLayout.LayoutParams(-1, -1));
        console = new ScrollView(this); console.setFillViewport(true); console.setBackgroundColor(ui.dark ? 0xff101720 : 0xfff7f9fd);
        HorizontalScrollView horizontal = new HorizontalScrollView(this); horizontal.setFillViewport(true);
        code = ui.text("", 12, ui.ink, false); code.setTypeface(Typeface.MONOSPACE); code.setTextIsSelectable(true);
        code.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(20)); code.setHorizontallyScrolling(true);
        horizontal.addView(code, new HorizontalScrollView.LayoutParams(-2, -2));
        console.addView(horizontal, new ScrollView.LayoutParams(-1, -2)); body.addView(console, new FrameLayout.LayoutParams(-1, -1));
        empty = ui.text("正在读取日志…", 14, ui.muted, false); empty.setGravity(Gravity.CENTER); empty.setPadding(ui.dp(20), 0, ui.dp(20), 0);
        body.addView(empty, new FrameLayout.LayoutParams(-1, -1));
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) { filter(); }
            public void afterTextChanged(Editable value) {}
        });
        levelPicker.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onNothingSelected(AdapterView<?> parent) {}
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                minimumLevel = RuntimeLogDocument.Level.values()[position]; filter();
            }
        });
        highlighting.setOnCheckedChangeListener((button, checked) -> { highlightEnabled = checked; filter(); });
        setContentView(root); EdgeToEdge.apply(this, root); root.requestFocus();
        if (android.os.Build.VERSION.SDK_INT >= 33) getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::back);
    }

    private int begin() {
        if (task != null) task.cancel(true);
        int requested = ++generation; loading = true; text = ""; runtimeDocument = RuntimeLogDocument.parse(""); displayed.clear();
        for (int i = 0; i < tabs.length; i++) tabs[i].setBackground(ui.shape(i == tab ? ui.soft : 0, 10, 0));
        info.setText("正在读取日志…"); filter(); return requested;
    }

    private boolean current(int requested) { return !destroyed && requested == generation; }

    private void load() {
        if (destroyed) return;
        if (tab == 2 && selectedFile != null) { readFile(selectedFile); return; }
        int requested = begin();
        if (tab == 1) {
            RimeOperationNotifications.listHistory(this, snapshots -> {
                if (!current(requested)) return;
                history.clear(); history.addAll(snapshots); loading = false;
                info.setText("最近的部署与同步记录 · 点击查看步骤和结果"); filter();
            }); return;
        }
        boolean runtime = tab == 0;
        task = io.submit(() -> {
            try {
                if (runtime) {
                    AppLogReader.RuntimeLog result = AppLogReader.runtime(android.os.Process.myUid(), android.os.Process.myPid());
                    RuntimeLogDocument document = RuntimeLogDocument.parse(result.text);
                    main.post(() -> {
                        if (!current(requested)) return;
                        text = result.text; runtimeDocument = document; loading = false; info.setText(result.source); filter();
                    });
                } else {
                    File directory = new File(Config.getDataDir(), "logs"); List<File> result = AppLogReader.files(directory);
                    main.post(() -> {
                        if (!current(requested)) return;
                        logDirectory = directory; files.clear(); files.addAll(result); loading = false;
                        info.setText("崩溃、部署与同步日志 · 合计最多保留 " + SavedLogStore.MAX_FILES
                                + " 个文件，自动清理旧日志\n" + directory.getAbsolutePath()); filter();
                    });
                }
            } catch (Exception e) { failed(requested, e); }
        });
    }

    private void readFile(File file) {
        selectedFile = file; int requested = begin();
        task = io.submit(() -> {
            try {
                String result = AppLogReader.read(logDirectory, file);
                main.post(() -> {
                    if (!current(requested)) return;
                    text = result; loading = false; info.setText(file.getName() + "\n返回可查看其他日志文件"); filter();
                });
            } catch (Exception e) { failed(requested, e); }
        });
    }

    private void failed(int requested, Exception failure) {
        main.post(() -> {
            if (!current(requested)) return;
            loading = false; info.setText("读取未完成：" + (failure.getMessage() == null ? failure.toString() : failure.getMessage()));
            filter();
        });
    }

    private void filter() {
        if (adapter == null) return;
        String keyword = search.getText().toString().trim();
        String query = keyword.toLowerCase(Locale.ROOT);
        boolean textPage = tab == 0 || selectedFile != null;
        levelControls.setVisibility(tab == 0 ? View.VISIBLE : View.GONE);
        list.setVisibility(textPage ? View.GONE : View.VISIBLE);
        console.setVisibility(textPage ? View.VISIBLE : View.GONE);
        if (tab == 0) {
            CharSequence output = RuntimeLogFormatter.format(runtimeDocument.filter(minimumLevel, keyword),
                    keyword, highlightEnabled, ui.dark, ui.ink);
            shownText = output.toString(); code.setText(output);
        } else if (textPage) {
            StringBuilder output = new StringBuilder();
            for (String line : text.split("\n", -1))
                if (query.isEmpty() || line.toLowerCase(Locale.ROOT).contains(query)) output.append(line).append('\n');
            shownText = output.toString().trim(); code.setText(shownText);
        } else {
            displayed.clear();
            if (!loading && tab == 1) for (RimeOperationLog.Snapshot item : history) {
                String label = (item.synchronization ? "同步" : "部署") + item.group + item.stage + item.summary + item.details + date(item.startedAt);
                if (label.toLowerCase(Locale.ROOT).contains(query)) displayed.add(item);
            }
            if (!loading && tab == 2) for (File file : files)
                if (file.getName().toLowerCase(Locale.ROOT).contains(query)) displayed.add(file);
            adapter.notifyDataSetChanged(); shownText = "";
        }
        boolean noRows = textPage ? shownText.isEmpty() : displayed.isEmpty();
        empty.setVisibility(noRows ? View.VISIBLE : View.GONE);
        empty.setText(loading ? "正在读取日志…" : !query.isEmpty() || (tab == 0 && minimumLevel != RuntimeLogDocument.Level.ALL) ? "没有匹配的日志"
                : tab == 0 ? "暂无可读取的运行日志" : tab == 1 ? "暂无部署或同步记录" : "暂无日志文件");
        copy.setEnabled(!loading && textPage && !shownText.isEmpty()); share.setEnabled(copy.isEnabled());
    }

    private void copy() {
        ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (clipboard == null) return;
        boolean truncated = shownText.length() > 100000;
        clipboard.setPrimaryClip(ClipData.newPlainText("软件日志", truncated ? shownText.substring(0, 100000) : shownText));
        Toast.makeText(this, truncated ? "已复制前 10 万字，完整日志请使用分享" : "已复制日志", Toast.LENGTH_SHORT).show();
    }

    private void share() {
        final String output = info.getText() + "\n\n" + shownText;
        final int requested = generation; share.setEnabled(false);
        io.submit(() -> {
            try {
                File directory = new File(getCacheDir(), "log-shares");
                if (!directory.isDirectory() && !directory.mkdirs()) throw new java.io.IOException("无法创建日志分享文件");
                File[] previous = directory.listFiles((dir, name) -> name.startsWith("trime-log-") && name.endsWith(".txt"));
                if (previous != null) for (File file : previous)
                    if (System.currentTimeMillis() - file.lastModified() > 24 * 60 * 60 * 1000L) file.delete();
                File file = File.createTempFile("trime-log-", ".txt", directory);
                try (FileOutputStream stream = new FileOutputStream(file)) { stream.write(output.getBytes(StandardCharsets.UTF_8)); }
                main.post(() -> {
                    if (!current(requested)) return;
                    share.setEnabled(true);
                    try {
                        android.net.Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", file);
                        Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri)
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        send.setClipData(ClipData.newRawUri("软件日志", uri));
                        startActivity(Intent.createChooser(send, "分享日志"));
                    }
                    catch (RuntimeException e) { Toast.makeText(this, "没有可分享日志的应用", Toast.LENGTH_SHORT).show(); }
                });
            } catch (Exception e) {
                main.post(() -> {
                    if (!current(requested)) return;
                    share.setEnabled(true); Toast.makeText(this, "分享失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void back() {
        if (selectedFile != null) { selectedFile = null; search.setText(""); load(); } else finish();
    }
    @Override public void onBackPressed() { back(); }
    @Override protected void onSaveInstanceState(Bundle state) {
        state.putInt("tab", tab); state.putInt("level", minimumLevel.ordinal());
        state.putBoolean("highlight", highlightEnabled); state.putString("query", search.getText().toString());
        super.onSaveInstanceState(state);
    }
    @Override protected void onDestroy() {
        destroyed = true; generation++; if (task != null) task.cancel(true); io.shutdownNow();
        main.removeCallbacksAndMessages(null); super.onDestroy();
    }
    private static String date(long time) { return new SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()).format(new Date(time)); }
    private LinearLayout column() { LinearLayout layout = new LinearLayout(this); layout.setOrientation(LinearLayout.VERTICAL); return layout; }
    private LinearLayout row() { LinearLayout layout = new LinearLayout(this); layout.setGravity(Gravity.CENTER_VERTICAL); return layout; }
    private Button button(String title, Runnable action) {
        Button button = new Button(this); button.setText(title); button.setTextSize(13); button.setAllCaps(false);
        button.setTextColor(ui.accent); button.setMinWidth(0); button.setMinimumWidth(0); button.setMinHeight(ui.dp(44));
        button.setPadding(ui.dp(10), 0, ui.dp(10), 0); button.setStateListAnimator(null);
        button.setOnClickListener(view -> action.run()); return button;
    }
}
