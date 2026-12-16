/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.share;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.content.FileProvider;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckedTextView;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toolbar;
import android.widget.Toast;

import com.androlua.LuaApplication;
import com.osfans.trime.Config;
import com.osfans.trime.R;
import com.osfans.trime.TrimeService;
import com.osfans.trime.core.DataManager;
import com.osfans.trime.core.Rime;
import com.osfans.trime.editor.OnlineRecipeYaml;
import com.osfans.trime.editor.SchemaDocument;
import com.osfans.trime.editor.EditorActivity;
import com.osfans.trime.ui.EdgeToEdge;
import com.osfans.trime.ui.HomeAppearance;
import com.osfans.trime.ui.HomeCardView;
import com.osfans.trime.util.Function;
import com.osfans.trime.share.ResourceArchive.ImportFile;
import com.osfans.trime.share.ResourceArchive.ImportPlan;
import com.osfans.trime.share.ResourceArchive.ImportStatus;
import com.osfans.trime.share.ResourceArchive.Type;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** 独立资源管理页面。网络、Rime 引擎和现有编辑器不参与打包过程。 */
public final class ResourceShareActivity extends Activity {
    public static final String EXTRA_DYNAMIC_COLOR = "dynamic_color";
    public static final String EXTRA_MODE = "resource_mode";
    public static final String EXTRA_ONLINE_ARCHIVE = "online_archive";
    static final String EXTRA_DEPLOY_REQUESTED = "deploy_requested";
    static final String EXTRA_DEPLOY_STARTED = "deploy_started";
    static final String EXTRA_DEPLOY_CONFIG_ERROR = "deploy_config_error";
    public static final String EXTRA_MANAGED_FILE = "managed_file";
    public static final String EXTRA_MANAGED_CATEGORY = "managed_category";
    public static final String EXTRA_MANAGED_STYLE_THEME = "managed_style_theme";
    public static final String MODE_EXPORT = "export";
    public static final String MODE_IMPORT = "import";
    public static final String MODE_HISTORY = "history";
    public static final String MODE_MANAGE = "manage";
    private static final int REQUEST_IMPORT = 100;
    private static final int REQUEST_SAVE = 101;
    private static final int REQUEST_EDITOR = 102;
    private static final long CACHE_LIFETIME = 24L * 60 * 60 * 1000;
    private static final Type[] EXPORT_TYPES = {Type.THEME, Type.TOOL, Type.SCHEMA, Type.GROUP};
    private static final String PRIVACY_NOTICE = "资源包保留源码和补丁，可能包含 API Key、私人词表或其他个人配置。分享前请检查这些内容。";
    private static final String TRUST_NOTICE = "主题、工具和输入方案可能包含可执行 Lua 脚本。仅导入可信来源；导入不会自动执行脚本或启用资源。";

    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> new Thread(r, "resource-archive"));
    private Future<?> currentTask;
    private volatile boolean destroyed;
    private boolean busy;
    private File cacheDirectory;
    private File exportFile;
    private volatile ResourceArchive.PackageData pendingImport;
    private HomeAppearance appearance;
    private HomeCardView importCard, exportCard, recentCard;
    private String mode;
    private ImportHistory importHistory;
    private ListView historyList;
    private int manageCategory;
    // 非空时显示指定主题下的配色列表，返回键恢复主题列表。
    private String managedStyleTheme;
    private String themeSearch = "";
    private String pendingManagedFile;
    private ThemeMediaDialog mediaDialog;

    private ThemeMediaDialog mediaDialog() {
        if (mediaDialog == null) {
            mediaDialog = new ThemeMediaDialog(this, new ThemeMediaDialog.Tasks() {
                @Override public <T> void run(String message, Callable<T> work,
                                               ThemeMediaDialog.Callback<T> result) {
                    runTask(message, work, result::accept);
                }
            });
        }
        return mediaDialog;
    }
    private boolean manageLoaded, awaitingSave;
    private TextView manageCategoryView;
    private EditText manageSearch;
    private ListView manageList;
    private ArrayAdapter<ManageRow> manageAdapter;
    private final List<ManageRow> managedRows = new ArrayList<>();
    private TextView statusView;
    private ProgressBar progress;
    private Runnable unregisterBackCallback;

    private interface Result<T> { void accept(T result); }
    private interface Failure { void accept(Exception error); }

    private static final class DeploySchema {
        final String id, label;
        boolean selected;
        DeploySchema(String id, String label, boolean selected) {
            this.id = id; this.label = label; this.selected = selected;
        }
    }

    private static final class InstallOutcome {
        final ResourceArchive.InstallResult result;
        final boolean deploymentStarted;
        final String selectionError;
        InstallOutcome(ResourceArchive.InstallResult result, boolean deploymentStarted, String selectionError) {
            this.result = result; this.deploymentStarted = deploymentStarted; this.selectionError = selectionError;
        }
    }

    // ==================== 页面及生命周期 ====================

    @Override protected void onCreate(Bundle state) {
        setTheme(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                ? android.R.style.Theme_DeviceDefault_DayNight : android.R.style.Theme_DeviceDefault);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        super.onCreate(state);
        cacheDirectory = new File(getCacheDir(), "resource-share");
        importHistory = new ImportHistory(new File(getFilesDir(), "resource-import-history"));
        mode = getIntent().getStringExtra(EXTRA_MODE);
        if (state != null) {
            String path = state.getString("export_file");
            if (path != null) exportFile = new File(path);
            manageCategory = Math.max(0, Math.min(MANAGE_CATEGORIES.length - 1, state.getInt("manage_category", 0)));
            awaitingSave = state.getBoolean("awaiting_save", false);
            managedStyleTheme = state.getString("managed_style_theme");
            themeSearch = state.getString("theme_search", "");
            pendingManagedFile = state.getString("pending_managed_file");
        } else if (MODE_MANAGE.equals(mode)) {
            // 编辑器传入的是资源路径。只在实际目录索引中匹配，不直接信任外部路径。
            readManagedTarget(getIntent());
        }
        buildPage();
        if (Build.VERSION.SDK_INT >= 33) unregisterBackCallback = Api33Back.register(this);
        // 文件选择器可能在 Activity 重建后立即返回结果，此处不启动会拦截结果的任务。
        statusView.setText("请选择要进行的操作");
        if (MODE_MANAGE.equals(mode)) {
            manageCategoryView.setText(manageCategoryLabel());
            if (state != null) manageSearch.setText(state.getString("manage_query", ""));
            // 文件选择器返回结果可能早于 onResume；等待保存结果，避免目录加载占用工作队列。
            if (!awaitingSave) loadManagedResources();
            else statusView.setText("等待选择保存位置…");
        } else if (MODE_HISTORY.equals(mode)) {
            loadHistory();
        } else if (state == null) {
            // 从首页入口直接进入对应流程，取消选择后仍可在本页重新操作。
            if (MODE_EXPORT.equals(mode)) chooseExportType();
            else if (MODE_IMPORT.equals(mode)) {
                String online=getIntent().getStringExtra(EXTRA_ONLINE_ARCHIVE);
                if(online!=null)readOnlineImport(online);else pickImport();
            }
        }
    }

    private void readManagedTarget(Intent intent) {
        pendingManagedFile = intent.getStringExtra(EXTRA_MANAGED_FILE);
        if (pendingManagedFile != null) {
            manageCategory = Math.max(0, Math.min(3, intent.getIntExtra(EXTRA_MANAGED_CATEGORY, 0)));
            managedStyleTheme = intent.getStringExtra(EXTRA_MANAGED_STYLE_THEME);
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (exportFile != null) state.putString("export_file", exportFile.getAbsolutePath());
        state.putInt("manage_category", manageCategory);
        state.putString("managed_style_theme", managedStyleTheme);
        state.putString("theme_search", themeSearch);
        state.putString("pending_managed_file", pendingManagedFile);
        state.putBoolean("awaiting_save", awaitingSave);
        if (manageSearch != null) state.putString("manage_query", manageSearch.getText().toString());
    }

    @Override protected void onStop() {
        if (mediaDialog != null) mediaDialog.stopPlayback();
        super.onStop();
    }

    @Override protected void onDestroy() {
        if (mediaDialog != null) mediaDialog.stopPlayback();
        destroyed = true;
        if (unregisterBackCallback != null) unregisterBackCallback.run();
        if (currentTask != null) currentTask.cancel(true);
        // 等正在执行的任务退出后再清理解压目录，不能在主线程删除大型资源包。
        worker.execute(this::closePendingImport);
        worker.shutdown();
        super.onDestroy();
    }

    // 与现有编辑器使用相同的返回事件适配，避免 Android 13+ 绕过退出确认。
    private static final class Api33Back {
        static Runnable register(ResourceShareActivity activity) {
            android.window.OnBackInvokedDispatcher dispatcher = activity.getOnBackInvokedDispatcher();
            android.window.OnBackInvokedCallback callback = activity::requestExit;
            dispatcher.registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
            return () -> dispatcher.unregisterOnBackInvokedCallback(callback);
        }
    }

    @Override public void onBackPressed() { requestExit(); }

    private void requestExit() {
        if (!busy) {
            if (MODE_MANAGE.equals(mode) && managedStyleTheme != null) {
                leaveStyleManagement();
                return;
            }
            finish();
            return;
        }
        dialog().setTitle("操作尚未完成")
                .setMessage(MODE_MANAGE.equals(mode)
                        ? "退出会尝试取消当前操作。已完成的移动或永久删除不会自动撤销，建议等待操作结束。"
                        : MODE_HISTORY.equals(mode)
                        ? "退出会尝试取消当前操作，已经删除的文件无法恢复。建议等待撤销结束。"
                        : "退出会尝试取消当前操作。导入中创建的新文件将尽量回滚。")
                .setNegativeButton("继续等待", null)
                .setPositiveButton("退出", (d, w) -> finish()).show();
    }

    private void buildPage() {
        appearance = new HomeAppearance(this, getIntent().getBooleanExtra(EXTRA_DYNAMIC_COLOR, false));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(appearance.page);
        Toolbar toolbar = new Toolbar(this);
        String title = "资源分享与导入";
        if (MODE_EXPORT.equals(mode)) title = "导出资源";
        else if (MODE_IMPORT.equals(mode)) title = "导入资源";
        else if (MODE_HISTORY.equals(mode)) title = "导入记录";
        else if (MODE_MANAGE.equals(mode)) title = "资源管理";
        toolbar.setTitle(title);
        toolbar.setTitleTextColor(appearance.ink);
        toolbar.setBackgroundColor(appearance.surface);
        toolbar.setNavigationIcon(R.drawable.ic_baseline_arrow_back_24);
        toolbar.setNavigationContentDescription("返回");
        toolbar.setNavigationOnClickListener(v -> requestExit());
        root.addView(toolbar, new LinearLayout.LayoutParams(-1, appearance.dp(56)));

        ScrollView scroll = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(appearance.dp(16), appearance.dp(16), appearance.dp(16), appearance.dp(16));
        if (MODE_MANAGE.equals(mode)) {
            buildManageList(root, toolbar);
            root.addView(content, new LinearLayout.LayoutParams(-1, -2));
        } else if (MODE_HISTORY.equals(mode)) {
            historyList = new ListView(this);
            historyList.setPadding(appearance.dp(12), 0, appearance.dp(12), 0);
            root.addView(historyList, new LinearLayout.LayoutParams(-1, 0, 1));
            root.addView(content, new LinearLayout.LayoutParams(-1, -2));
        } else {
            scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
            root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

            if (!MODE_IMPORT.equals(mode)) {
                exportCard = new HomeCardView(this, appearance, R.drawable.home_export, appearance.accent,
                        "导出 / 分享资源", false, "主题、工具、输入方案、方案组", v -> chooseExportType());
                addCard(content, exportCard);
                recentCard = new HomeCardView(this, appearance, R.drawable.home_document, appearance.accent,
                        "上次导出的 ZIP", false, "", v -> showExportResult());
                addCard(content, recentCard);
            }
            if (!MODE_EXPORT.equals(mode)) {
                importCard = new HomeCardView(this, appearance, R.drawable.home_import, appearance.accent,
                        "导入 ZIP 资源", false, "自动识别类型，检查冲突并选择文件", v -> pickImport());
                addCard(content, importCard);
            }
            TextView note = appearance.text("导出包含原始配置、补丁及资源文件，不包含常见用户数据库、部署缓存和备份。导入前检查同名文件，可选择新增资源，不覆盖已有文件。", 14, appearance.muted, false);
            note.setPadding(0, appearance.dp(12), 0, appearance.dp(12));
            content.addView(note, new LinearLayout.LayoutParams(-1, -2));
        }
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true);
        content.addView(progress, new LinearLayout.LayoutParams(-1, appearance.dp(8)));
        statusView = appearance.text("", 14, appearance.muted, false);
        statusView.setPadding(0, appearance.dp(8), 0, 0);
        content.addView(statusView, new LinearLayout.LayoutParams(-1, -2));
        setContentView(root);
        EdgeToEdge.apply(this, root);
        refreshControls();
    }

    private void addCard(LinearLayout parent, View card) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = appearance.dp(10);
        parent.addView(card, params);
    }

    private void refreshControls() {
        if (importCard != null) {
            importCard.setEnabled(!busy);
            importCard.setAlpha(busy ? .55f : 1f);
        }
        if (exportCard != null) {
            exportCard.setEnabled(!busy);
            exportCard.setAlpha(busy ? .55f : 1f);
        }
        if (recentCard != null) {
            recentCard.setEnabled(!busy);
            recentCard.setVisibility(exportFile == null ? View.GONE : View.VISIBLE);
            if (exportFile != null) recentCard.setValue(exportFile.getName());
        }
        if (historyList != null) historyList.setEnabled(!busy);
        if (manageList != null) {
            manageList.setEnabled(!busy);
            manageCategoryView.setEnabled(!busy);
        }
        progress.setVisibility(busy ? View.VISIBLE : View.GONE);
    }

    private AlertDialog.Builder dialog() {
        return new AlertDialog.Builder(this, Config.getDialogTheme());
    }

    private void setBusy(boolean value, String message) {
        busy = value;
        statusView.setText(message);
        refreshControls();
    }

    // 所有目录扫描、ZIP I/O、校验和安装串行执行，避免主线程卡顿或两个导入任务相互冲突。
    private <T> void runTask(String message, Callable<T> work, Result<T> result) {
        runTask(message, work, result, this::showError);
    }

    private <T> void runTask(String message, Callable<T> work, Result<T> result, Failure failure) {
        if (busy || destroyed) return;
        setBusy(true, message);
        currentTask = worker.submit(() -> {
            try {
                T value = work.call();
                runOnUiThread(() -> {
                    if (destroyed || isFinishing()) return;
                    setBusy(false, "操作完成");
                    result.accept(value);
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    if (destroyed || isFinishing()) return;
                    setBusy(false, "操作未完成");
                    failure.accept(error);
                });
            }
        });
    }

    private void showError(Exception error) {
        String message = error.getMessage();
        if (message == null || message.isEmpty()) message = error.getClass().getSimpleName();
        dialog().setTitle("资源操作失败").setMessage(message)
                .setPositiveButton("确定", null).show();
    }

    // ==================== 资源目录与导出 ====================

    private File resourceRoot(Type type) {
        switch (type) {
            case THEME: return new File(Config.getThemeDir());
            case TOOL: return new File(LuaApplication.getInstance().getLuaExtDir("tools"));
            default: return new File(Config.getDataDir(), "schemas");
        }
    }

    private static List<String> resourceNames(File root, boolean requiresLua) throws IOException {
        List<String> result = new ArrayList<>();
        File canonicalRoot = root.getCanonicalFile();
        File[] directories = canonicalRoot.listFiles();
        if (directories == null) {
            if (canonicalRoot.exists()) throw new IOException("无法读取资源目录：" + canonicalRoot);
            return result;
        }
        for (File directory : directories) {
            if (Thread.currentThread().isInterrupted()) throw new IOException("操作已取消");
            if (!directory.isDirectory() || !directory.getCanonicalFile().equals(directory.getAbsoluteFile())) continue;
            try { ResourceArchive.validateName(directory.getName()); }
            catch (IOException ignored) { continue; }
            if (requiresLua && !new File(directory, "main.lua").isFile()) continue;
            result.add(directory.getName());
        }
        Collections.sort(result, String.CASE_INSENSITIVE_ORDER);
        return result;
    }

    private void chooseExportType() {
        if (busy) return;
        String[] labels = new String[EXPORT_TYPES.length];
        for (int i = 0; i < labels.length; i++) labels[i] = EXPORT_TYPES[i].label;
        dialog().setTitle("选择导出资源类型").setItems(labels, (d, index) -> chooseResource(EXPORT_TYPES[index]))
                .setNegativeButton("取消", null).show();
    }

    private void chooseResource(Type type) {
        runTask("正在读取资源列表…", () -> resourceNames(resourceRoot(type), type == Type.THEME || type == Type.TOOL), names -> {
            if (names.isEmpty()) {
                Toast.makeText(this, "没有可导出的" + type.label, Toast.LENGTH_SHORT).show();
                return;
            }
            String title = type == Type.SCHEMA ? "选择方案所在组" : "选择" + type.label;
            String[] items = names.toArray(new String[0]);
            dialog().setTitle(title).setItems(items, (d, index) -> {
                String name = items[index];
                if (type == Type.SCHEMA) chooseSchema(name);
                else if (type == Type.GROUP) chooseGroupExportOptions(name);
                else loadDirectoryForExport(type, name, false);
            }).setNegativeButton("取消", null).show();
        });
    }

    private void chooseGroupExportOptions(String name) {
        // 方案组本身不会包含共享目录。用户可以额外打包共享词典和 OpenCC 等资源。
        boolean[] includeShared = {false};
        dialog().setTitle("方案组：" + name)
                .setMultiChoiceItems(new String[]{"附带共享目录中的配置、词典及资源"}, includeShared,
                        (d, which, checked) -> includeShared[0] = checked)
                .setPositiveButton("下一步", (d, w) -> loadDirectoryForExport(Type.GROUP, name, includeShared[0]))
                .setNegativeButton("取消", null).show();
    }

    private Map<String, File> groupFiles(String group, boolean includeShared) throws IOException {
        ResourceArchive.validateName(group);
        Map<String, File> files = new TreeMap<>();
        if (includeShared) files.putAll(ResourceArchive.collect(DataManager.getSharedDataDir()));
        // 与实际 Rime 加载方式一致：用户组中的同名文件优先于共享目录。
        files.putAll(ResourceArchive.collect(ResourceArchive.resourceDirectory(resourceRoot(Type.GROUP), group)));
        return files;
    }

    private void loadDirectoryForExport(Type type, String name, boolean includeShared) {
        runTask("正在收集资源文件…", () -> {
            ResourceArchive.validateName(name);
            return type == Type.GROUP ? groupFiles(name, includeShared)
                    : ResourceArchive.collect(ResourceArchive.resourceDirectory(resourceRoot(type), name));
        }, files -> confirmExport(type, name, files));
    }

    private void chooseSchema(String group) {
        runTask("正在读取方案及依赖…", () -> groupFiles(group, true), files -> {
            List<String> ids = ResourceArchive.schemaIds(files);
            if (ids.isEmpty()) {
                Toast.makeText(this, "该方案组没有可导出的方案源码", Toast.LENGTH_SHORT).show();
                return;
            }
            String[] items = ids.toArray(new String[0]);
            dialog().setTitle("选择输入方案 · " + group)
                    .setItems(items, (d, index) -> prepareDependencies(items[index], files))
                    .setNegativeButton("取消", null).show();
        });
    }

    private void prepareDependencies(String id, Map<String, File> files) {
        runTask("正在识别常见依赖…", () -> ResourceArchive.suggestedSchemaFiles(files, id),
                suggested -> chooseDependencies(id, files, suggested));
    }

    private static String topLevel(String path) {
        int slash = path.indexOf('/');
        return slash < 0 ? path : path.substring(0, slash);
    }

    private void chooseDependencies(String id, Map<String, File> files, Set<String> suggested) {
        Map<String, Integer> counts = new TreeMap<>();
        for (String path : files.keySet()) {
            String top = topLevel(path);
            Integer count = counts.get(top);
            counts.put(top, count == null ? 1 : count + 1);
        }
        // 按顶层文件/目录展示，避免大型词典资源目录产生过多选择项。
        Set<String> suggestedTop = new HashSet<>();
        for (String path : suggested) suggestedTop.add(topLevel(path));
        String main = id + ".schema.yaml";
        String[] paths = counts.keySet().toArray(new String[0]);
        String[] labels = new String[paths.length];
        boolean[] checked = new boolean[paths.length];
        for (int i = 0; i < paths.length; i++) {
            String path = paths[i];
            labels[i] = path + (path.equals(main) ? "（必选）" : counts.get(path) > 1 ? "（" + counts.get(path) + " 个文件）" : "");
            checked[i] = path.equals(main) || suggestedTop.contains(path);
        }
        AlertDialog choices = dialog().setTitle("选择依赖文件 · " + id)
                .setMultiChoiceItems(labels, checked, (d, which, enabled) -> {
                    checked[which] = enabled || paths[which].equals(main);
                    if (paths[which].equals(main)) ((AlertDialog) d).getListView().setItemChecked(which, true);
                })
                .setNeutralButton("全选", null)
                .setNegativeButton("取消", null)
                .setPositiveButton("下一步", (d, w) -> {
                    Set<String> selected = new HashSet<>();
                    for (int i = 0; i < paths.length; i++) if (checked[i]) selected.add(paths[i]);
                    Map<String, File> chosen = new TreeMap<>();
                    for (Map.Entry<String, File> entry : files.entrySet()) {
                        if (selected.contains(topLevel(entry.getKey()))) chosen.put(entry.getKey(), entry.getValue());
                    }
                    confirmExport(Type.SCHEMA, id, chosen);
                }).create();
        choices.setOnShowListener(d -> choices.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            for (int i = 0; i < checked.length; i++) {
                checked[i] = true;
                choices.getListView().setItemChecked(i, true);
            }
        }));
        choices.show();
    }

    private void confirmExport(Type type, String name, Map<String, File> files) {
        String message = type.label + "：" + name + "\n共 " + files.size() + " 个文件。\n\n" + PRIVACY_NOTICE;
        if (type == Type.SCHEMA) message += "\n\n已预选同名文件和常见静态依赖，请确认动态 Lua、复杂引用及其他依赖是否完整。";
        dialog().setTitle("确认导出").setMessage(message).setNegativeButton("取消", null)
                .setNeutralButton("文件列表", (d, w) -> showExportFiles(type, name, files))
                .setPositiveButton("生成 ZIP", (d, w) -> createExport(type, name, files)).show();
    }

    private void showExportFiles(Type type, String name, Map<String, File> files) {
        String[] paths = files.keySet().toArray(new String[0]);
        dialog().setTitle("待导出文件 · " + files.size())
                .setItems(paths, (d, index) -> confirmExport(type, name, files))
                .setPositiveButton("返回", (d, w) -> confirmExport(type, name, files))
                .setOnCancelListener(d -> confirmExport(type, name, files)).show();
    }

    private void createExport(Type type, String name, Map<String, File> files) {
        runTask("正在生成 ZIP，请勿关闭页面…", () -> {
            pruneCache();
            File directory = ResourceArchive.temporaryDirectory(cacheDirectory, "export-");
            File output = new File(directory, ResourceArchive.validateName(name) + ".zip");
            try {
                ResourceArchive.writeZip(type, name, files, output);
                return output;
            } catch (Exception e) {
                ResourceArchive.deleteTree(directory);
                throw e;
            }
        }, file -> {
            exportFile = file;
            statusView.setText("ZIP 已生成，可分享或另存为");
            refreshControls();
            showExportResult();
        });
    }

    // ==================== 通过 Android 系统分享及另存为 ====================

    private void showExportResult() {
        if (busy || exportFile == null) return;
        dialog().setTitle("资源包已生成").setMessage(exportFile.getName() + "\n\n选择分享或保存到手机目录。")
                .setNegativeButton("关闭", null)
                .setNeutralButton("另存为", (d, w) -> pickSave())
                .setPositiveButton("分享 ZIP", (d, w) -> shareZip()).show();
    }

    private void shareZip() {
        try {
            // 仅授权本次 ZIP 的 content URI；不暴露文件目录或 file:// 路径。
            if (!validExport(exportFile)) throw new IOException("临时 ZIP 已失效，请重新导出");
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", exportFile);
            Intent send = new Intent(Intent.ACTION_SEND).setType("application/zip");
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.setClipData(ClipData.newRawUri(exportFile.getName(), uri));
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(send, "分享中文兔资源包"));
        } catch (Exception e) { showError(e); }
    }

    private void pickSave() {
        if (exportFile == null) return;
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/zip");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.putExtra(Intent.EXTRA_TITLE, exportFile.getName());
        awaitingSave = true;
        try { startActivityForResult(intent, REQUEST_SAVE); }
        catch (ActivityNotFoundException e) {
            awaitingSave = false;
            showError(e);
        }
    }

    private void saveZip(Uri uri) {
        final File file = exportFile;
        runTask("正在保存 ZIP…", () -> {
            if (!validExport(file)) throw new IOException("临时 ZIP 已失效，请重新导出");
            OutputStream stream = getContentResolver().openOutputStream(uri, "wt");
            if (stream == null) throw new IOException("无法打开保存位置");
            try (OutputStream output = new BufferedOutputStream(stream);
                 InputStream input = new BufferedInputStream(new FileInputStream(file))) {
                ResourceArchive.copy(input, output, ResourceArchive.MAX_ARCHIVE_BYTES, null);
            }
            return null;
        }, result -> {
            statusView.setText("ZIP 已保存到所选位置");
            Toast.makeText(this, "保存成功", Toast.LENGTH_SHORT).show();
            if (MODE_MANAGE.equals(mode) && !manageLoaded) loadManagedResources();
        }, error -> {
            if (MODE_MANAGE.equals(mode) && !manageLoaded) loadManagedResources();
            showError(error);
        });
    }

    // ==================== 导入、资源类型确认与安装 ====================

    private void pickImport() {
        if (busy) return;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        // 某些文件管理器把 ZIP 标记成 octet-stream；按实际内容校验，不依赖 MIME 类型。
        try { startActivityForResult(intent, REQUEST_IMPORT); }
        catch (ActivityNotFoundException e) { showError(e); }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == ThemeMediaDialog.REQUEST_MEDIA) {
            mediaDialog().onActivityResult(requestCode, resultCode, data);
            return;
        }
        if (requestCode == REQUEST_EDITOR) {
            if (resultCode == RESULT_OK && data != null) {
                readManagedTarget(data);
                if (manageSearch != null) manageSearch.setText("");
                if (!busy) loadManagedResources();
            }
            return;
        }
        if (requestCode == REQUEST_SAVE) {
            awaitingSave = false;
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                saveZip(data.getData());
            } else if (MODE_MANAGE.equals(mode) && !manageLoaded) {
                loadManagedResources();
            }
            return;
        }
        if (resultCode == RESULT_OK && data != null && data.getData() != null
                && requestCode == REQUEST_IMPORT) readImport(data.getData());
    }

    private void readImport(Uri uri) {
        runTask("正在读取、解压并校验 ZIP…", () -> {
            closePendingImport();
            pruneCache();
            File directory = ResourceArchive.temporaryDirectory(cacheDirectory, "incoming-");
            try {
                File archive = new File(directory, "resource.zip");
                InputStream stream = getContentResolver().openInputStream(uri);
                if (stream == null) throw new IOException("无法读取所选文件");
                try (InputStream input = new BufferedInputStream(stream);
                     OutputStream output = new BufferedOutputStream(new FileOutputStream(archive))) {
                    ResourceArchive.copy(input, output, ResourceArchive.MAX_ARCHIVE_BYTES, null);
                }
                pendingImport = ResourceArchive.inspect(archive, cacheDirectory, suggestedName(uri));
                return pendingImport;
            } finally {
                ResourceArchive.deleteTree(directory);
            }
        }, data -> {
            if (data.type == Type.LUA_RESOURCE) chooseLegacyLuaType(data);
            else confirmImport(data, data.type, data.type == Type.SCHEMA ? Config.getGroup() : data.name);
        });
    }

    /** Only accepts packages staged inside this app's online cache. */
    private void readOnlineImport(String path){
        runTask("正在检查下载的方案包…",()->{
            closePendingImport();File root=new File(getCacheDir(),"online-schemas").getCanonicalFile(),archive=new File(path).getCanonicalFile();
            if(!root.equals(archive.getParentFile())||!archive.getName().matches("schema-.*\\.zip")||!archive.isFile())throw new IOException("下载的方案包已失效，请重新准备导入");
            pendingImport=ResourceArchive.inspect(archive,cacheDirectory,"在线方案");
            if(pendingImport.type!=Type.GROUP){closePendingImport();throw new IOException("下载内容不是方案组");}
            return pendingImport;
        },data->confirmImport(data,Type.GROUP,uniqueOnlineGroup(data.name)));
    }
    private String uniqueOnlineGroup(String name){
        File root=resourceRoot(Type.GROUP);String candidate=name;for(int i=2;new File(root,candidate).exists();i++)candidate=name+" ("+i+")";return candidate;
    }

    private String suggestedName(Uri uri) {
        String name = "导入资源";
        try (Cursor cursor = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) name = cursor.getString(0);
        } catch (RuntimeException ignored) { }
        if (name.toLowerCase(Locale.ROOT).endsWith(".zip")) name = name.substring(0, name.length() - 4);
        try { return ResourceArchive.validateName(name); }
        catch (IOException ignored) { return "导入资源"; }
    }

    private void chooseLegacyLuaType(ResourceArchive.PackageData data) {
        dialog().setTitle("旧资源包类型需要确认")
                .setItems(new String[]{"导入为主题", "导入为工具"}, (d, which) -> {
                    Type type = which == 0 ? Type.THEME : Type.TOOL;
                    confirmImport(data, type, data.name);
                }).setNegativeButton("取消", (d, w) -> discardImport())
                .setOnCancelListener(d -> discardImport()).show();
    }

    private void confirmImport(ResourceArchive.PackageData data, Type type, String suggested) {
        if (pendingImport != data) return;
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(appearance.dp(24), appearance.dp(8), appearance.dp(24), 0);
        TextView info = appearance.text("识别类型：" + type.label + (data.legacy ? "（旧格式 ZIP）" : "")
                + "\n资源名称：" + data.name + "\n文件数量：" + data.fileCount
                + " · " + android.text.format.Formatter.formatFileSize(this, data.size)
                + "\n\n" + TRUST_NOTICE, 14, appearance.ink, false);
        content.addView(info);
        // 预览来自 ZIP 内的源码及补丁，与用户选择的目标目录无关。
        if (!getIntent().hasExtra(EXTRA_ONLINE_ARCHIVE) && (type == Type.THEME || type == Type.SCHEMA || type == Type.GROUP) && !data.metadata.isEmpty()) {
            TextView metadataTitle = appearance.text("资源信息", 15, appearance.ink, true);
            metadataTitle.setPadding(0, appearance.dp(12), 0, appearance.dp(4));
            content.addView(metadataTitle);
            TextView metadata = appearance.text(android.text.TextUtils.join("\n", data.metadata),
                    14, appearance.ink, false);
            metadata.setTextIsSelectable(true);
            content.addView(metadata);
        }
        TextView label = appearance.text(getIntent().hasExtra(EXTRA_ONLINE_ARCHIVE)?"目标方案组名称":type == Type.SCHEMA ? "目标方案组（已有或新名称）" : "导入后的目录名称", 14, appearance.muted, true);
        label.setPadding(0, appearance.dp(12), 0, 0);
        content.addView(label);
        EditText name = new EditText(this);
        name.setSingleLine(true);
        name.setText(suggested);
        name.setSelectAllOnFocus(true);
        content.addView(name, new LinearLayout.LayoutParams(-1, -2));
        TextView note = appearance.text(getIntent().hasExtra(EXTRA_ONLINE_ARCHIVE)?"将创建独立方案组并完整导入所需文件，安装后可选择启用并部署。":type == Type.SCHEMA
                ? "可选择已有组或新建组。下一步检查目标和共享目录中的同名文件，再选择导入内容。"
                : "可以新建目录，也可以向同名资源目录添加缺少的文件，已有文件不会覆盖。", 12, appearance.muted, false);
        content.addView(note);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        AlertDialog confirmation = dialog().setTitle("选择导入目标").setView(scroll)
                .setNegativeButton("取消", (d, w) -> discardImport())
                .setPositiveButton("检查冲突", null).setOnCancelListener(d -> discardImport()).create();
        if (type == Type.SCHEMA) {
            // 默认使用当前方案组，也可直接输入其他组名或在列表中选择。
            confirmation.setButton(AlertDialog.BUTTON_NEUTRAL, "选择已有组", (d, w) -> {});
        }
        confirmation.setOnShowListener(d -> {
            confirmation.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String destination;
                try { destination = ResourceArchive.validateName(name.getText().toString()); }
                catch (IOException e) { name.setError(e.getMessage()); return; }
                if(getIntent().hasExtra(EXTRA_ONLINE_ARCHIVE)&&new File(resourceRoot(Type.GROUP),destination).exists()){
                    name.setError("请选择未使用的方案组名称");return;
                }
                confirmation.dismiss();
                reviewImport(data, type, destination, null);
            });
            if (type == Type.SCHEMA) {
                confirmation.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                    String current = name.getText().toString();
                    confirmation.dismiss();
                    chooseImportGroup(data, current);
                });
            }
        });
        confirmation.show();
    }

    private void chooseImportGroup(ResourceArchive.PackageData data, String current) {
        runTask("正在读取方案组…", () -> resourceNames(resourceRoot(Type.GROUP), false), groups -> {
            if (groups.isEmpty()) {
                confirmImport(data, Type.SCHEMA, current);
                return;
            }
            String[] names = groups.toArray(new String[0]);
            dialog().setTitle("选择目标方案组").setItems(names, (d, index) -> confirmImport(data, Type.SCHEMA, names[index]))
                    .setNegativeButton("返回", (d, w) -> confirmImport(data, Type.SCHEMA, current))
                    .setOnCancelListener(d -> confirmImport(data, Type.SCHEMA, current)).show();
        }, error -> confirmImport(data, Type.SCHEMA, current));
    }

    // 目标名称改变后重新预检，不能沿用其他目录的冲突状态。
    private void reviewImport(ResourceArchive.PackageData data, Type type, String destination,
                              Set<String> previousSelection) {
        if (pendingImport != data) return;
        runTask("正在检查文件内容及导入冲突…", () -> {
            File shared = type == Type.SCHEMA || type == Type.GROUP ? DataManager.getSharedDataDir() : null;
            return ResourceArchive.inspectImport(data, type, resourceRoot(type), destination, shared);
        }, plan -> showImportFiles(data, type, destination, plan, previousSelection), error -> {
            dialog().setTitle("无法检查导入目标").setMessage(error.getMessage())
                    .setNegativeButton("取消", (d, w) -> discardImport())
                    .setPositiveButton("更换目标", (d, w) -> confirmImport(data, type, destination))
                    .setOnCancelListener(d -> discardImport()).show();
        });
    }

    private void showImportFiles(ResourceArchive.PackageData data, Type type, String destination,
                                 ImportPlan plan, Set<String> previousSelection) {
        if (pendingImport != data) return;
        Set<String> selected = new HashSet<>();
        Map<ImportStatus, Integer> counts = new EnumMap<>(ImportStatus.class);
        for (ImportFile file : plan.files) {
            Integer count = counts.get(file.status);
            counts.put(file.status, count == null ? 1 : count + 1);
            boolean checked = previousSelection == null ? (getIntent().hasExtra(EXTRA_ONLINE_ARCHIVE)?file.status.selectable():file.status.selectedByDefault())
                    : previousSelection.contains(file.path);
            if (file.status.selectable() && checked) selected.add(file.path);
        }

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(appearance.dp(16), appearance.dp(8), appearance.dp(16), 0);
        StringBuilder message = new StringBuilder("目标：").append(destination)
                .append(plan.existing ? "（已有目录）" : "（新目录）")
                .append("\n共 ").append(plan.files.size()).append(" 个文件");
        for (ImportStatus status : ImportStatus.values()) {
            Integer count = counts.get(status);
            if (count != null && count > 0) message.append(" · ").append(status.label).append(' ').append(count);
        }
        content.addView(appearance.text(message.toString(), 14, appearance.ink, true));
        String noticeText = "已有文件不覆盖；目标冲突项保留原文件。";
        if (counts.containsKey(ImportStatus.SHARED_CONFLICT)) {
            noticeText += "共享冲突需手动勾选，导入后本组优先读取新文件。";
        }
        noticeText += "\n新建资源需包含入口文件，请确认依赖完整。";
        TextView notice = appearance.text(noticeText, 12, appearance.muted, false);
        notice.setPadding(0, appearance.dp(6), 0, appearance.dp(4));
        content.addView(notice);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        Button selectAll = new Button(this);
        selectAll.setAllCaps(false);
        selectAll.setText("全选安全项");
        Button clear = new Button(this);
        clear.setAllCaps(false);
        clear.setText("取消全选");
        actions.addView(selectAll, new LinearLayout.LayoutParams(0, -2, 1));
        actions.addView(clear, new LinearLayout.LayoutParams(0, -2, 1));
        content.addView(actions);
        TextView selection = appearance.text("", 13, appearance.accent, true);
        content.addView(selection);

        // 使用可复用的 ListView 行控件，大型资源包不会一次创建所有复选框。
        AlertDialog.Builder builder = dialog();
        ArrayAdapter<ImportFile> adapter = new ArrayAdapter<ImportFile>(builder.getContext(),
                android.R.layout.simple_list_item_multiple_choice, plan.files) {
            @Override public boolean areAllItemsEnabled() { return false; }

            @Override public boolean isEnabled(int position) {
                return getItem(position).status.selectable();
            }

            @Override public View getView(int position, View convertView, ViewGroup parent) {
                CheckedTextView row = (CheckedTextView) super.getView(position, convertView, parent);
                ImportFile file = getItem(position);
                row.setSingleLine(false);
                row.setTextSize(14);
                row.setMinimumHeight(appearance.dp(60));
                row.setText(file.path + (plan.isEntryFile(file.path) ? "（入口文件）" : "")
                        + "\n" + file.status.label + " · "
                        + android.text.format.Formatter.formatFileSize(ResourceShareActivity.this, file.size)
                        + "\n" + file.detail);
                row.setEnabled(file.status.selectable());
                row.setChecked(selected.contains(file.path));
                return row;
            }
        };
        ListView list = new ListView(builder.getContext());
        list.setAdapter(adapter);
        int availableHeight = getResources().getConfiguration().screenHeightDp;
        int listHeight = Math.max(96, Math.min(360, availableHeight / 2 - 64));
        content.addView(list, new LinearLayout.LayoutParams(-1, appearance.dp(listHeight)));

        AlertDialog choices = builder.setTitle("选择导入文件").setView(content)
                .setNeutralButton("更换目标", (d, w) -> confirmImport(data, type, destination))
                .setNegativeButton("取消", (d, w) -> discardImport())
                .setPositiveButton("导入所选", null)
                .setOnCancelListener(d -> discardImport()).create();
        Runnable updateSelection = () -> {
            selection.setText("已选 " + selected.size() + " 个文件（未选 "
                    + (plan.files.size() - selected.size()) + " 个）");
            Button button = choices.getButton(AlertDialog.BUTTON_POSITIVE);
            if (button != null) button.setEnabled(!selected.isEmpty());
        };
        list.setOnItemClickListener((parent, view, position, id) -> {
            ImportFile file = adapter.getItem(position);
            if (!file.status.selectable()) return;
            if (!selected.add(file.path)) selected.remove(file.path);
            ((CheckedTextView) view).setChecked(selected.contains(file.path));
            updateSelection.run();
        });
        selectAll.setOnClickListener(v -> {
            // 不自动选择会遮盖共享文件的项目，已手动勾选的项目仍保留。
            for (ImportFile file : plan.files) {
                if (getIntent().hasExtra(EXTRA_ONLINE_ARCHIVE)?file.status.selectable():file.status.selectedByDefault()) selected.add(file.path);
            }
            adapter.notifyDataSetChanged();
            updateSelection.run();
        });
        clear.setOnClickListener(v -> {
            selected.clear();
            adapter.notifyDataSetChanged();
            updateSelection.run();
        });
        choices.setOnShowListener(d -> {
            updateSelection.run();
            choices.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                if (selected.isEmpty()) return;
                Set<String> chosen = new HashSet<>(selected);
                choices.dismiss();
                confirmSelectedFiles(data, type, destination, plan, chosen);
            });
        });
        choices.show();
    }

    private void confirmSelectedFiles(ResourceArchive.PackageData data, Type type, String destination,
                                      ImportPlan plan, Set<String> selected) {
        if(getIntent().hasExtra(EXTRA_ONLINE_ARCHIVE)&&selected.size()!=plan.files.size()){
            dialog().setTitle("请完整导入方案包").setMessage("启用方案已在下载页面选择。词库、反查和脚本可能互相依赖，请保留方案包中的全部文件。")
                    .setPositiveButton("返回文件列表",(d,w)->showImportFiles(data,type,destination,plan,selected)).show();return;
        }
        int sharedConflicts = 0;
        for (ImportFile file : plan.files) {
            if (file.status == ImportStatus.SHARED_CONFLICT && selected.contains(file.path)) sharedConflicts++;
        }
        String message = "目标：" + destination + "\n将写入 " + selected.size() + " 个文件，保留或跳过 "
                + (plan.files.size() - selected.size()) + " 个文件。不会覆盖目标目录中的已有文件。";
        if (sharedConflicts > 0) message += "\n\n已选择 " + sharedConflicts
                + " 个与共享目录内容不同的文件，导入后本组将优先使用新文件。";
        if (selected.size() < plan.files.size()) message += "\n\n部分导入可能需要补充依赖或检查版本兼容性。";
        AlertDialog.Builder confirmation = dialog().setTitle("确认导入所选文件").setMessage(message)
                .setNegativeButton("返回列表", (d, w) -> showImportFiles(data, type, destination, plan, selected))
                .setPositiveButton("确认导入", (d, w) -> install(data, type, destination, plan, selected, false, null))
                .setOnCancelListener(d -> showImportFiles(data, type, destination, plan, selected));
        if (type == Type.SCHEMA || type == Type.GROUP) {
            confirmation.setNeutralButton("导入并部署", (d, w) -> chooseDeploySchemas(data, type, destination, plan, selected));
        }
        confirmation.show();
    }

    private void chooseDeploySchemas(ResourceArchive.PackageData data, Type type, String destination,
                                     ImportPlan plan, Set<String> selectedFiles) {
        runTask("正在读取可用方案…", () -> deploySchemas(data, destination, plan, selectedFiles), choices -> {
            if (choices.isEmpty()) {
                dialog().setTitle("没有可部署的方案")
                        .setMessage("导入所选文件后没有找到可用的 .schema.yaml 方案。")
                        .setPositiveButton("返回文件列表", (d, w) -> showImportFiles(data, type, destination, plan, selectedFiles))
                        .show();
                return;
            }
            showDeploySchemaChoices(data, type, destination, plan, selectedFiles, choices);
        });
    }

    private List<DeploySchema> deploySchemas(ResourceArchive.PackageData data, String destination,
                                              ImportPlan plan, Set<String> selectedFiles) throws IOException {
        File target = new File(resourceRoot(Type.GROUP), destination);
        Map<String, File> packageFiles = data.sourceFiles();
        Set<String> available = new java.util.TreeSet<>();
        addSchemaFiles(available, target);
        addSchemaFiles(available, DataManager.getSharedDataDir());
        for (String path : selectedFiles) {
            if (path.indexOf('/') < 0 && path.endsWith(".schema.yaml"))
                available.add(path.substring(0, path.length() - ".schema.yaml".length()));
        }
        List<String> defaults = null;
        File packageCustom = packageFiles.get("default.custom.yaml");
        ImportFile customStatus = importFile(plan, "default.custom.yaml");
        if (packageCustom != null && customStatus != null && selectedFiles.contains("default.custom.yaml")
                && customStatus.status.selectable()) {
            defaults = readSchemaList(packageCustom, true);
        }
        if (defaults == null) defaults = readSchemaList(new File(target, "default.custom.yaml"), true);
        if (defaults == null) {
            File packageDefault = packageFiles.get("default.yaml");
            ImportFile defaultStatus = importFile(plan, "default.yaml");
            defaults = readSchemaList(new File(target, "default.yaml"), false);
            if (packageDefault != null && defaultStatus != null && selectedFiles.contains("default.yaml")
                    && defaultStatus.status.selectable()) {
                List<String> packageDefaults = readSchemaList(packageDefault, false);
                if (packageDefaults != null) defaults = packageDefaults;
            }
        }
        if (defaults == null) defaults = readSchemaList(new File(DataManager.getSharedDataDir(), "default.yaml"), false);
        Set<String> chosenByDefault = new LinkedHashSet<>();
        if (defaults != null) chosenByDefault.addAll(defaults);
        // A standalone imported schema is offered by default alongside the group's current choices.
        if (packageCustom == null || customStatus == null || !selectedFiles.contains("default.custom.yaml")
                || !customStatus.status.selectable()) {
            for (String path : selectedFiles) {
                if (path.indexOf('/') < 0 && path.endsWith(".schema.yaml"))
                    chosenByDefault.add(path.substring(0, path.length() - ".schema.yaml".length()));
            }
        }
        if (chosenByDefault.isEmpty()) chosenByDefault.addAll(available);
        LinkedHashSet<String> displayOrder = new LinkedHashSet<>();
        if (defaults != null) for (String id : defaults) if (available.contains(id)) displayOrder.add(id);
        displayOrder.addAll(available);
        List<DeploySchema> result = new ArrayList<>();
        for (String id : displayOrder) {
            if (!id.matches("[A-Za-z0-9_.-]+")) continue;
            File schema = new File(target, id + ".schema.yaml");
            if (!schema.isFile() && selectedFiles.contains(id + ".schema.yaml"))
                schema = packageFiles.get(id + ".schema.yaml");
            if (!schema.isFile()) schema = new File(DataManager.getSharedDataDir(), id + ".schema.yaml");
            String label = id;
            try { label = SchemaDocument.readMetadata(schema, null).getOrDefault("name", id); }
            catch (RuntimeException ignored) { }
            result.add(new DeploySchema(id, label + " · " + id, chosenByDefault.contains(id)));
        }
        if (result.stream().noneMatch(item -> item.selected) && !result.isEmpty()) result.get(0).selected = true;
        return result;
    }

    private static ImportFile importFile(ImportPlan plan, String path) {
        for (ImportFile file : plan.files) if (file.path.equals(path)) return file;
        return null;
    }

    private static void addSchemaFiles(Set<String> ids, File directory) {
        File[] files = directory.listFiles();
        if (files == null) return;
        for (File file : files) {
            String name = file.getName();
            if (!name.endsWith(".schema.yaml") || !file.isFile()) continue;
            try {
                if (file.getAbsoluteFile().equals(file.getCanonicalFile()))
                    ids.add(name.substring(0, name.length() - ".schema.yaml".length()));
            } catch (IOException ignored) { }
        }
    }

    private static List<String> readSchemaList(File file, boolean custom) {
        if (!file.isFile() || file.length() > 1024 * 1024) return null;
        try (InputStream input = new FileInputStream(file)) {
            byte[] bytes = new byte[(int) file.length()];
            int offset = 0, read;
            while (offset < bytes.length && (read = input.read(bytes, offset, bytes.length - offset)) != -1) offset += read;
            Object root = OnlineRecipeYaml.read(new String(bytes, java.nio.charset.StandardCharsets.UTF_8));
            if (!(root instanceof Map)) return null;
            Object base = custom ? ((Map<?, ?>) root).get("patch") : root;
            if (!(base instanceof Map)) return null;
            Object schemas = ((Map<?, ?>) base).get("schema_list");
            if (!(schemas instanceof List)) return null;
            List<String> ids = new ArrayList<>();
            for (Object item : (List<?>) schemas) {
                if (!(item instanceof Map)) continue;
                Object id = ((Map<?, ?>) item).get("schema");
                if (id instanceof String && ((String) id).matches("[A-Za-z0-9_.-]+") && !ids.contains(id)) ids.add((String) id);
            }
            return ids;
        } catch (IOException | RuntimeException ignored) {
            return null;
        }
    }

    private void showDeploySchemaChoices(ResourceArchive.PackageData data, Type type, String destination,
                                         ImportPlan plan, Set<String> selectedFiles, List<DeploySchema> schemas) {
        String[] labels = new String[schemas.size()];
        boolean[] checked = new boolean[schemas.size()];
        for (int i = 0; i < schemas.size(); i++) {
            labels[i] = schemas.get(i).label;
            checked[i] = schemas.get(i).selected;
        }
        AlertDialog choices = dialog().setTitle("选择启用并部署的方案")
                .setMessage("选中的方案会写入目标方案组的启用列表；部署完成后可在方案管理中调整。")
                .setMultiChoiceItems(labels, checked, (d, which, selected) -> schemas.get(which).selected = selected)
                .setNegativeButton("返回", (d, w) -> confirmSelectedFiles(data, type, destination, plan, selectedFiles))
                .setPositiveButton("导入并部署", null).create();
        choices.setOnShowListener(d -> choices.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            List<String> selectedSchemas = new ArrayList<>();
            for (DeploySchema schema : schemas) if (schema.selected) selectedSchemas.add(schema.id);
            if (selectedSchemas.isEmpty()) {
                Toast.makeText(this, "请至少选择一个要启用的方案", Toast.LENGTH_SHORT).show();
                return;
            }
            choices.dismiss();
            install(data, type, destination, plan, selectedFiles, true, selectedSchemas);
        }));
        choices.show();
    }

    private void install(ResourceArchive.PackageData data, Type type, String destination,
                         ImportPlan plan, Set<String> selected, boolean deployAfter, List<String> deploySchemas) {
        boolean online = getIntent().hasExtra(EXTRA_ONLINE_ARCHIVE);
        String importedSchema = type == Type.SCHEMA && deploySchemas != null && deploySchemas.contains(data.name)
                && (selected.contains(data.name + ".schema.yaml")
                || new File(plan.directory, data.name + ".schema.yaml").isFile()) ? data.name : null;
        runTask("正在复核并安装所选文件…", () -> {
            ResourceArchive.InstallResult result = ResourceArchive.installSelected(plan, selected, importHistory);
            closePendingImport();
            if (!deployAfter) return new InstallOutcome(result, false, null);
            try {
                importHistory.updateSchemaList(result.historyId, result.directory, deploySchemas);
            } catch (IOException error) {
                return new InstallOutcome(result, false, error.getMessage());
            }
            // Request deployment as soon as the import transaction commits, even if the screen closes.
            return new InstallOutcome(result, startBackgroundDeployment(result.directory, importedSchema), null);
        }, outcome -> {
            ResourceArchive.InstallResult result = outcome.result;
            statusView.setText("导入成功：" + destination);
            if (online) {
                setResult(RESULT_OK, new Intent().putExtra("installed_group", destination)
                        .putExtra(EXTRA_DEPLOY_REQUESTED, deployAfter)
                        .putExtra(EXTRA_DEPLOY_STARTED, outcome.deploymentStarted)
                        .putExtra(EXTRA_DEPLOY_CONFIG_ERROR, outcome.selectionError == null ? "" : outcome.selectionError));
            }
            String next;
            if (deployAfter) {
                next = outcome.selectionError != null
                        ? "方案文件已导入，但启用列表更新失败。" + outcome.selectionError
                        : outcome.deploymentStarted ? "已启动目标方案组的后台部署，可在通知栏查看进度。"
                        : "引擎忙或尚未就绪，部署未启动。可稍后重试部署，文件已导入。";
            } else if (type == Type.THEME) {
                next = "返回首页，在键盘主题中选择主题。";
            } else if (type == Type.TOOL) {
                next = "返回首页，打开工具管理即可查看。";
            } else {
                next = online ? "返回下载页后可选择启用方案组。"
                        : "请在首页选择目标方案组，进入管理方案启用所需方案，再部署。";
            }
            AlertDialog.Builder installed = dialog().setTitle("导入成功")
                    .setMessage("目标：" + destination + "\n新增 " + result.added + " 个文件，未导入 "
                            + (plan.files.size() - result.added) + " 个文件。\n可在导入记录中查看或撤销本次导入。\n\n" + next)
                    .setPositiveButton("完成", (d, w) -> { if (online) finish(); });
            if (online) installed.setOnCancelListener(d -> finish());
            if (deployAfter && (!outcome.deploymentStarted || outcome.selectionError != null)) {
                installed.setNeutralButton(outcome.selectionError == null ? "重试部署" : "重试更新", null);
            }
            AlertDialog receipt = installed.show();
            if (deployAfter && (!outcome.deploymentStarted || outcome.selectionError != null)) {
                receipt.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                    runTask("正在更新方案启用列表并启动部署…", () -> {
                        importHistory.updateSchemaList(result.historyId, result.directory, deploySchemas);
                        return startBackgroundDeployment(result.directory, importedSchema);
                    }, started -> {
                        if (started) receipt.setMessage("方案组：" + destination + "\n后台部署已启动，可在通知栏查看进度。");
                        else Toast.makeText(this, "请先启用输入法，待引擎就绪或维护结束后重试", Toast.LENGTH_LONG).show();
                    }, error -> Toast.makeText(this, "更新方案启用列表失败：" + error.getMessage(), Toast.LENGTH_LONG).show());
                });
            }
        }, error -> {
            // 保留解压结果；重新预检并尽量恢复勾选项，避免冲突状态过期或重复解压。
            dialog().setTitle("导入未完成").setMessage(error.getMessage())
                    .setNegativeButton("取消", (d, w) -> discardImport())
                    .setNeutralButton("更换目标", (d, w) -> confirmImport(data, type, destination))
                    .setPositiveButton("重新检查", (d, w) -> reviewImport(data, type, destination, selected))
                    .setOnCancelListener(d -> discardImport()).show();
        });
    }

    private boolean startBackgroundDeployment(File group, String importedSchema) {
        TrimeService service = TrimeService.getInstance();
        Rime rime = service == null ? null : service.getRime();
        try {
            return rime != null && rime.requestImportDeploy(group, importedSchema);
        } catch (RuntimeException | LinkageError error) {
            android.util.Log.e("ResourceShare", "无法启动方案部署", error);
            return false;
        }
    }

    private void discardImport() {
        if (!destroyed) worker.execute(this::closePendingImport);
    }

    private void closePendingImport() {
        ResourceArchive.PackageData data = pendingImport;
        pendingImport = null;
        if (data != null) data.close();
    }

    // ==================== 导入记录与安全撤销 ====================

    private void loadHistory() {
        runTask("正在读取导入记录…", importHistory::list, records -> {
            ArrayAdapter<ImportHistory.Entry> adapter = new ArrayAdapter<ImportHistory.Entry>(this,
                    android.R.layout.simple_list_item_2, android.R.id.text1, records) {
                @Override public View getView(int position, View convertView, ViewGroup parent) {
                    View row = super.getView(position, convertView, parent);
                    ImportHistory.Entry entry = getItem(position);
                    TextView title = row.findViewById(android.R.id.text1);
                    TextView summary = row.findViewById(android.R.id.text2);
                    title.setText(entry.type.label + " · " + entry.name);
                    title.setTextColor(appearance.ink);
                    summary.setText(formatHistoryTime(entry.time) + " · " + entry.state.label
                            + "\n新增 " + entry.paths.size() + " 个，跳过 " + entry.skipped + " 个");
                    summary.setTextColor(appearance.muted);
                    row.setMinimumHeight(appearance.dp(72));
                    return row;
                }
            };
            historyList.setAdapter(adapter);
            historyList.setOnItemClickListener((parent, view, position, id) -> {
                if (!busy) showHistoryDetails(adapter.getItem(position));
            });
            statusView.setText(records.isEmpty() ? "暂无导入记录。新导入的资源将自动记录。"
                    : "共 " + records.size() + " 条记录，点击查看文件及撤销操作。");
        });
    }

    private String formatHistoryTime(long time) {
        return DateFormat.getDateTimeInstance().format(new Date(time));
    }

    private void showHistoryDetails(ImportHistory.Entry entry) {
        AlertDialog.Builder builder = dialog();
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(appearance.dp(16), appearance.dp(8), appearance.dp(16), 0);
        String summary = "资源：" + entry.sourceName + "（" + entry.type.label + "）\n目标："
                + entry.destination + "\n时间：" + formatHistoryTime(entry.time)
                + "\n状态：" + entry.state.label + "\n新增 " + entry.paths.size()
                + " 个文件，跳过 " + entry.skipped + " 个";
        if (entry.state == ImportHistory.State.UNDONE || entry.state == ImportHistory.State.PARTIAL) {
            summary += "\n已删除 " + entry.removed + "，已不存在 " + entry.missing
                    + "，保留 " + entry.retained;
        }
        content.addView(appearance.text(summary, 14, appearance.ink, false));
        List<String> rows = new ArrayList<>(entry.notes);
        if (!rows.isEmpty()) rows.add("—— 本次导入的文件 ——");
        rows.addAll(entry.paths);
        ListView files = new ListView(builder.getContext());
        files.setAdapter(new ArrayAdapter<>(builder.getContext(), android.R.layout.simple_list_item_1, rows));
        int availableHeight = getResources().getConfiguration().screenHeightDp;
        content.addView(files, new LinearLayout.LayoutParams(-1,
                appearance.dp(Math.max(96, Math.min(320, availableHeight / 2 - 80)))));
        builder.setTitle("导入记录详情").setView(content).setNegativeButton("关闭", null);
        if (entry.state == ImportHistory.State.IMPORTED) {
            builder.setPositiveButton("撤销导入", (d, w) -> confirmUndo(entry));
        }
        builder.show();
    }

    private boolean isSelectedResource(ImportHistory.Entry entry) {
        // 不删除当前正在使用的主题或方案组，避免引擎继续读取已经撤销的资源。
        if (entry.type == Type.THEME) return entry.name.equals(Config.getTheme());
        if (entry.type == Type.SCHEMA || entry.type == Type.GROUP) return entry.name.equals(Config.getGroup());
        return false;
    }

    private void confirmUndo(ImportHistory.Entry entry) {
        if (isSelectedResource(entry)) {
            dialog().setTitle("请先切换资源")
                    .setMessage("当前主题或方案组正在使用，请切换到其他资源后再撤销。")
                    .setPositiveButton("确定", null).show();
            return;
        }
        dialog().setTitle("撤销本次导入")
                .setMessage("将检查本次实际新增的 " + entry.paths.size() + " 个文件。只有未修改且不属于后续导入的文件才会删除；原有文件、共享资源及之后新增或修改的文件将保留。\n\n部分撤销后资源可能不完整，请确认不再依赖这些文件。此操作不会自动部署或刷新输入法。")
                .setNegativeButton("取消", null)
                .setPositiveButton("确认撤销", (d, w) -> undoImport(entry)).show();
    }

    private void undoImport(ImportHistory.Entry entry) {
        runTask("正在校验并撤销导入…", () -> {
            if (isSelectedResource(entry)) throw new IOException("当前资源已切换，请先切换到其他资源");
            return importHistory.undo(entry, resourceRoot(entry.type));
        }, result -> {
            loadHistory();
            showHistoryDetails(result);
        }, error -> {
            loadHistory();
            showError(error);
        });
    }

    // ==================== 本地资源管理 ====================

    private static final String[] MANAGE_CATEGORIES = {"主题", "工具", "输入方案", "方案组", "已删除资源"};

    private static final class ManageRow {
        final ResourceCatalog.Item item;
        final ResourceCatalog.Backup backup;
        final String title, summary;

        ManageRow(ResourceCatalog.Item item, String protection) {
            this.item = item;
            backup = null;
            title = item.label();
            summary = item.type.label + (item.incomplete ? " · 缺少 main.lua" : "")
                    + (protection == null ? "" : " · " + protection);
        }

        ManageRow(ResourceCatalog.Backup backup, String time) {
            item = null;
            this.backup = backup;
            title = backup.name + (backup.group == null ? "" : " · " + backup.group);
            summary = backup.type.label + " · " + time + " · 可恢复备份";
        }
    }

    private void buildManageList(LinearLayout root, Toolbar toolbar) {
        LinearLayout filters = new LinearLayout(this);
        filters.setOrientation(LinearLayout.VERTICAL);
        filters.setPadding(appearance.dp(16), appearance.dp(12), appearance.dp(16), appearance.dp(8));
        manageCategoryView = appearance.text("", 16, appearance.accent, true);
        manageCategoryView.setGravity(android.view.Gravity.CENTER_VERTICAL);
        manageCategoryView.setPadding(appearance.dp(14), 0, appearance.dp(14), 0);
        android.graphics.drawable.Drawable arrow = getDrawable(R.drawable.ic_baseline_expand_more_24).mutate();
        arrow.setTint(appearance.accent);
        manageCategoryView.setCompoundDrawablesWithIntrinsicBounds(null, null, arrow, null);
        appearance.clickable(manageCategoryView, appearance.surface, 12, appearance.outline, v -> {
            if (!busy) dialog().setTitle("选择资源分类")
                    .setSingleChoiceItems(MANAGE_CATEGORIES, manageCategory, (d, which) -> {
                        d.dismiss();
                        if (managedStyleTheme != null) {
                            managedStyleTheme = null;
                            manageCategory = which;
                            manageSearch.setText(which == 0 ? themeSearch : "");
                            loadManagedResources();
                        } else if (manageCategory != which) {
                            manageCategory = which;
                            loadManagedResources();
                        }
                    }).setNegativeButton("取消", null).show();
        });
        filters.addView(manageCategoryView, new LinearLayout.LayoutParams(-1, appearance.dp(52)));
        manageSearch = new EditText(this);
        manageSearch.setTextSize(14);
        manageSearch.setTextColor(appearance.ink);
        manageSearch.setHintTextColor(appearance.muted);
        manageSearch.setSingleLine(true);
        manageSearch.setHint("搜索资源名称、方案 ID 或方案组");
        manageSearch.setPadding(appearance.dp(14), 0, appearance.dp(14), 0);
        manageSearch.setBackground(appearance.shape(appearance.surface, 12, appearance.outline));
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(-1, appearance.dp(48));
        searchParams.topMargin = appearance.dp(8);
        filters.addView(manageSearch, searchParams);
        root.addView(filters, new LinearLayout.LayoutParams(-1, -2));

        manageList = new ListView(this);
        manageList.setPadding(appearance.dp(12), 0, appearance.dp(12), 0);
        root.addView(manageList, new LinearLayout.LayoutParams(-1, 0, 1));
        manageAdapter = new ArrayAdapter<ManageRow>(this, android.R.layout.simple_list_item_2, android.R.id.text1) {
            @Override public View getView(int position, View convertView, ViewGroup parent) {
                View view = super.getView(position, convertView, parent);
                ManageRow row = getItem(position);
                TextView title = view.findViewById(android.R.id.text1);
                TextView summary = view.findViewById(android.R.id.text2);
                title.setText(row.title);
                title.setTextColor(appearance.ink);
                summary.setText(row.summary);
                summary.setTextColor(appearance.muted);
                view.setMinimumHeight(appearance.dp(72));
                return view;
            }
        };
        manageList.setAdapter(manageAdapter);
        manageList.setOnItemClickListener((parent, view, position, id) -> {
            if (busy) return;
            ManageRow row = manageAdapter.getItem(position);
            if (row.backup != null) showBackupActions(row.backup);
            else showManagedActions(row.item);
        });
        manageSearch.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (!busy) filterManagedResources();
            }
            @Override public void afterTextChanged(android.text.Editable s) { }
        });
        toolbar.getMenu().add("刷新列表").setOnMenuItemClickListener(item -> {
            if (!busy) loadManagedResources();
            return true;
        });
        toolbar.getMenu().add("在线下载").setOnMenuItemClickListener(item -> {
            if(!busy)startActivity(new Intent(this,OnlineSchemaActivity.class).putExtra(EXTRA_DYNAMIC_COLOR,getIntent().getBooleanExtra(EXTRA_DYNAMIC_COLOR,false)));
            return true;
        });
        toolbar.getMenu().add("上次导出的 ZIP").setOnMenuItemClickListener(item -> {
            if (!busy && exportFile != null) showExportResult();
            else if (!busy) Toast.makeText(this, "暂无本次会话导出的 ZIP", Toast.LENGTH_SHORT).show();
            return true;
        });
        // 首次进入不自动唤起输入法，搜索框只在用户点击时获得焦点。
        root.setFocusableInTouchMode(true);
        root.requestFocus();
    }

    private void loadManagedResources() {
        if (busy) return;
        final int category = manageCategory;
        final String styleTheme = managedStyleTheme;
        final String theme = Config.getTheme();
        final String group = Config.getGroup();
        final String requested = pendingManagedFile;
        final ResourceCatalog.Item[] matched = {null};
        manageCategoryView.setText(manageCategoryLabel());
        manageSearch.setHint(styleTheme == null ? "搜索资源名称、方案 ID 或方案组" : "搜索配色目录名称");
        manageLoaded = false;
        managedRows.clear();
        manageAdapter.clear();
        runTask("正在读取资源目录…", () -> {
            List<ManageRow> rows = new ArrayList<>();
            if (styleTheme != null) {
                for (ResourceCatalog.Item item : ResourceCatalog.listStyles(resourceRoot(Type.THEME), styleTheme)) {
                    rows.add(new ManageRow(item, managementProtection(item)));
                }
            } else if (category == 4) {
                List<ResourceCatalog.Backup> backups = new ArrayList<>();
                for (Type type : new Type[]{Type.THEME, Type.TOOL, Type.GROUP}) {
                    backups.addAll(ResourceCatalog.backups(type, resourceRoot(type)));
                }
                backups.sort((a, b) -> Long.compare(b.time, a.time));
                for (ResourceCatalog.Backup backup : backups) {
                    rows.add(new ManageRow(backup, formatHistoryTime(backup.time)));
                }
            } else {
                Type type = EXPORT_TYPES[category];
                File shared = type == Type.SCHEMA ? DataManager.getSharedDataDir() : null;
                for (ResourceCatalog.Item item : ResourceCatalog.list(type, resourceRoot(type), shared)) {
                    rows.add(new ManageRow(item, ResourceCatalog.protection(item, theme, group)));
                }
            }
            if (requested != null) {
                File target = new File(requested).getCanonicalFile();
                ResourceCatalog.Item sharedFallback = null;
                for (ManageRow row : rows) {
                    if (row.item == null) continue;
                    File location = row.item.location();
                    if (location.equals(target)) {
                        matched[0] = row.item;
                        break;
                    }
                    // 共享方案编辑前可能尚无本地副本，回到共享方案菜单而不是同名其他组。
                    if (row.item.type == Type.SCHEMA && row.item.shared && !target.exists()
                            && target.getName().equals(location.getName())) sharedFallback = row.item;
                }
                if (matched[0] == null) matched[0] = sharedFallback;
            }
            return rows;
        }, rows -> {
            // Activity 重建时编辑器结果可能先于旧列表完成，丢弃旧分类结果。
            if (!java.util.Objects.equals(requested, pendingManagedFile)) {
                loadManagedResources();
                return;
            }
            managedRows.addAll(rows);
            manageLoaded = true;
            filterManagedResources();
            if (requested != null) {
                pendingManagedFile = null;
                if (matched[0] != null) {
                    for (int i = 0; i < managedRows.size(); i++) {
                        if (managedRows.get(i).item == matched[0]) { manageList.setSelection(i); break; }
                    }
                    showManagedActions(matched[0]);
                } else Toast.makeText(this, "未找到对应资源，请在列表中选择", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void filterManagedResources() {
        String query = manageSearch.getText().toString().trim().toLowerCase(Locale.ROOT);
        manageAdapter.setNotifyOnChange(false);
        manageAdapter.clear();
        for (ManageRow row : managedRows) {
            if ((row.title + " " + row.summary).toLowerCase(Locale.ROOT).contains(query)) manageAdapter.add(row);
        }
        manageAdapter.notifyDataSetChanged();
        statusView.setText(manageAdapter.getCount() == 0 ? "没有符合条件的资源"
                : "显示 " + manageAdapter.getCount() + " / " + managedRows.size() + " 项，点击查看或管理");
    }

    private String manageCategoryLabel() {
        return managedStyleTheme == null ? MANAGE_CATEGORIES[manageCategory]
                : "主题 / " + managedStyleTheme + " / 配色样式";
    }

    private void openStyleManagement(ResourceCatalog.Item theme) {
        themeSearch = manageSearch.getText().toString();
        managedStyleTheme = theme.name;
        manageSearch.setText("");
        loadManagedResources();
    }

    private void leaveStyleManagement() {
        managedStyleTheme = null;
        manageCategory = 0;
        manageSearch.setText(themeSearch);
        loadManagedResources();
    }

    private String managementProtection(ResourceCatalog.Item item) {
        String reason = ResourceCatalog.protection(item, Config.getTheme(), Config.getGroup());
        if (reason == null && item.type == Type.STYLE) {
            String day = Function.loadString(this, item.group + "_style", "light");
            String night = Function.loadString(this, item.group + "_style_night", day);
            reason = ResourceCatalog.styleProtection(item.name, day, night);
            if (reason == null && item.group.equalsIgnoreCase(Config.getTheme())
                    && item.name.equalsIgnoreCase(Config.getStyle())) {
                reason = "当前配色正在使用，请先切换配色";
            }
        }
        return reason;
    }

    // 确认后在工作线程再次读取设置，防止列表显示期间切换了配色。
    private void requireManagedMutable(ResourceCatalog.Item item) throws IOException {
        String reason = managementProtection(item);
        if (reason != null) throw new IOException(reason);
    }

    private void showManagedActions(ResourceCatalog.Item item) {
        String protection = managementProtection(item);
        List<String> actions = new ArrayList<>();
        if (item.type == Type.THEME) actions.add("配色管理");
        if (item.type == Type.THEME || item.type == Type.STYLE) {
            actions.add("图片管理");
            actions.add("音效管理");
        }
        actions.add("查看文件详情");
        if (canOpenEditor(item)) actions.add("可视化编辑");
        if (item.type != Type.STYLE && !item.incomplete) actions.add("导出 / 分享 ZIP");
        if (protection == null) {
            if (item.type != Type.SCHEMA) actions.add("重命名目录");
            actions.add("删除（移至可恢复备份）");
        }
        String title = item.label() + (protection == null ? "" : "\n" + protection);
        dialog().setTitle(title).setItems(actions.toArray(new String[0]), (d, index) -> {
            switch (actions.get(index)) {
                case "配色管理": openStyleManagement(item); break;
                case "图片管理": showMediaManagement(item, ThemeMediaFiles.Kind.IMAGE); break;
                case "音效管理": showMediaManagement(item, ThemeMediaFiles.Kind.SOUND); break;
                case "查看文件详情": showManagedDetails(item); break;
                case "可视化编辑": openManagedEditor(item); break;
                case "导出 / 分享 ZIP": exportManagedResource(item); break;
                case "重命名目录": promptRename(item); break;
                case "删除（移至可恢复备份）": confirmRemove(item); break;
            }
        }).setNegativeButton("关闭", null).show();
    }

    private void showMediaManagement(ResourceCatalog.Item item, ThemeMediaFiles.Kind kind) {
        boolean style = item.type == Type.STYLE;
        ThemeMediaFiles.Scope scope = new ThemeMediaFiles.Scope(resourceRoot(Type.THEME),
                style ? item.group : item.name, style ? item.name : null);
        mediaDialog().show(scope, kind, null);
    }

    private boolean canOpenEditor(ResourceCatalog.Item item) {
        return !item.incomplete && (item.type == Type.THEME
                || item.type == Type.STYLE || item.type == Type.SCHEMA);
    }

    private void openManagedEditor(ResourceCatalog.Item item) {
        if (item.shared) {
            // 共享方案保持只读；明确告知用户保存的是当前方案组的本地副本。
            File groupDirectory = DataManager.getUserDataDir();
            dialog().setTitle("编辑共享方案")
                    .setMessage("共享源码不会被修改。将在方案组「" + groupDirectory.getName()
                            + "」中编辑本地副本（若已存在则打开已有副本）。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("继续编辑", (d, w) -> launchManagedEditor(item, groupDirectory))
                    .show();
        } else {
            launchManagedEditor(item, null);
        }
    }

    private void launchManagedEditor(ResourceCatalog.Item item, File sharedTargetDirectory) {
        runTask("正在定位配置文件…", () -> {
            File location = item.location();
            File selectedFile = item.type == Type.SCHEMA ? location
                    : ResourceArchive.child(location, "main.lua");
            if (!selectedFile.isFile()) throw new IOException("配置文件不存在：" + selectedFile);
            return selectedFile;
        }, selectedFile -> {
            int mode = item.type == Type.THEME ? 0 : item.type == Type.STYLE ? 1 : 3;
            Intent intent = new Intent(this, EditorActivity.class);
            intent.putExtra(EditorActivity.MODE, mode);
            intent.putExtra(EditorActivity.EXTRA_FILE, selectedFile.getAbsolutePath());
            if (item.type == Type.SCHEMA) {
                File directory = sharedTargetDirectory == null ? selectedFile.getParentFile() : sharedTargetDirectory;
                intent.putExtra(EditorActivity.EXTRA_SCHEMA_DIRECTORY, directory.getAbsolutePath());
            }
            startActivityForResult(intent, REQUEST_EDITOR);
        });
    }

    private void showManagedDetails(ResourceCatalog.Item item) {
        runTask("正在读取资源文件…", () -> {
            // 元数据在原有工作线程按需读取，不扫描所有资源，更不执行主题脚本。
            List<String> details = ResourceMetadata.details(item);
            details.add("位置：" + item.location().getAbsolutePath());
            Map<String, File> files = ResourceCatalog.files(item);
            long bytes = 0;
            for (File file : files.values()) bytes += file.length();
            details.add("共 " + files.size() + " 个文件 · " + android.text.format.Formatter.formatFileSize(this, bytes));
            details.add(item.type == Type.SCHEMA ? "仅列出方案源码及同名定制文件；词典和其他依赖请在导出时查看。"
                    : item.type == Type.STYLE ? "配色随所属主题导出；这里列出配色目录中的可分享文件。"
                    : "文件清单排除用户数据库、部署缓存和常见备份，与导出规则一致。");
            for (Map.Entry<String, File> file : files.entrySet()) {
                details.add(file.getKey() + "\n" + android.text.format.Formatter.formatFileSize(this, file.getValue().length()));
            }
            return details;
        }, details -> {
            AlertDialog.Builder builder = dialog().setTitle(item.label())
                    .setItems(details.toArray(new String[0]), null)
                    .setNegativeButton("关闭", null);
            if (canOpenEditor(item)) {
                builder.setPositiveButton("可视化编辑", (d, w) -> openManagedEditor(item));
            }
            builder.show();
        });
    }

    private void exportManagedResource(ResourceCatalog.Item item) {
        if (item.type == Type.STYLE) return; // 配色不作为独立 ZIP 类型。
        if (item.type == Type.GROUP) {
            chooseGroupExportOptions(item.name);
        } else if (item.type == Type.SCHEMA) {
            runTask("正在读取方案及依赖…", () -> item.shared
                    ? ResourceArchive.collect(DataManager.getSharedDataDir()) : groupFiles(item.group, true),
                    files -> prepareDependencies(item.name, files));
        } else {
            loadDirectoryForExport(item.type, item.name, false);
        }
    }

    private void promptRename(ResourceCatalog.Item item) {
        EditText name = new EditText(this);
        name.setSingleLine(true);
        name.setText(item.name);
        name.selectAll();
        AlertDialog prompt = dialog().setTitle("重命名目录")
                .setMessage("只修改目录名称，不改写 Lua、YAML 中的引用及原有选择配置。相关导入记录将保留，但不能再撤销。")
                .setView(name).setNegativeButton("取消", null).setPositiveButton("确认", null).create();
        prompt.setOnShowListener(d -> prompt.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String value = name.getText().toString();
            try { ResourceArchive.validateName(value); }
            catch (IOException error) { name.setError(error.getMessage()); return; }
            prompt.dismiss();
            runTask("正在重命名资源…", () -> {
                requireManagedMutable(item);
                ResourceCatalog.rename(item, value, Config.getTheme(), Config.getGroup(), importHistory);
                return value;
            }, result -> {
                loadManagedResources();
                Toast.makeText(this, "已重命名为 " + result, Toast.LENGTH_SHORT).show();
            }, this::managementFailed);
        }));
        prompt.show();
    }

    private void confirmRemove(ResourceCatalog.Item item) {
        if (item.type == Type.SCHEMA) {
            runTask("正在检索方案关联文件…",
                    () -> ResourceCatalog.inspectSchemaRemoval(item, DataManager.getSharedDataDir()),
                    this::chooseSchemaRemovalFiles, this::managementFailed);
            return;
        }
        dialog().setTitle("删除资源：" + item.name)
                .setMessage("移动整个资源目录，包括其配置、补丁及其他数据。\n\n可以在「已删除资源」恢复或永久删除。相关导入记录将保留，但不能再撤销。请先关闭正在使用该资源的其他编辑器或工具。"
                        + (item.type == Type.STYLE ? "\n主题脚本可能引用该配色 ID，请确认不再需要。" : ""))
                .setNegativeButton("取消", null).setPositiveButton("移至备份", (d, w) -> {
                    runTask("正在移动资源…", () -> {
                        requireManagedMutable(item);
                        return ResourceCatalog.remove(item, Config.getTheme(), Config.getGroup(), importHistory);
                    }, this::resourceRemoved, this::managementFailed);
                }).show();
    }

    private void chooseSchemaRemovalFiles(ResourceCatalog.SchemaRemovalPlan plan) {
        Set<String> selected = new HashSet<>();
        for (ResourceCatalog.SchemaRemovalFile file : plan.files) {
            if (file.selectedByDefault) selected.add(file.path);
        }
        AlertDialog.Builder builder = dialog();
        LinearLayout content = new LinearLayout(builder.getContext());
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(appearance.dp(16), appearance.dp(8), appearance.dp(16), 0);
        TextView notice = appearance.text("仅移动所选本地文件到可恢复备份。关联资源默认不选；其他方案或全局配置可能引用的本组文件也可勾选，请谨慎删除。共享目录不属于本组，用户词库和部署缓存不参与删除。动态引用无法完整识别。", 13, appearance.muted, false);
        content.addView(notice);
        TextView count = appearance.text("", 13, appearance.accent, true);
        count.setPadding(0, appearance.dp(8), 0, appearance.dp(4));
        content.addView(count);

        // 列表行按需复用；入口固定选中，共用风险仅提示；共享目录文件只展示。
        ArrayAdapter<ResourceCatalog.SchemaRemovalFile> adapter = new ArrayAdapter<ResourceCatalog.SchemaRemovalFile>(
                builder.getContext(), android.R.layout.simple_list_item_multiple_choice, plan.files) {
            @Override public boolean areAllItemsEnabled() { return false; }
            @Override public boolean isEnabled(int position) { return getItem(position).selectable; }
            @Override public View getView(int position, View convertView, ViewGroup parent) {
                CheckedTextView row = (CheckedTextView) super.getView(position, convertView, parent);
                ResourceCatalog.SchemaRemovalFile file = getItem(position);
                row.setSingleLine(false);
                row.setTextSize(14);
                row.setMinimumHeight(appearance.dp(60));
                row.setText(file.path + "\n" + file.detail + " · "
                        + android.text.format.Formatter.formatFileSize(ResourceShareActivity.this, file.size));
                row.setEnabled(file.selectable);
                row.setTextColor(!file.selectable && !file.required ? appearance.muted
                        : file.caution ? (appearance.dark ? 0xffffc18b : 0xff9b4e20) : appearance.ink);
                row.setChecked(selected.contains(file.path));
                return row;
            }
        };
        ListView list = new ListView(builder.getContext());
        list.setAdapter(adapter);
        int availableHeight = getResources().getConfiguration().screenHeightDp;
        content.addView(list, new LinearLayout.LayoutParams(-1,
                appearance.dp(Math.max(96, Math.min(360, availableHeight / 2 - 64)))));
        Runnable updateCount = () -> count.setText("已选 " + selected.size() + " / " + plan.files.size() + " 个文件");
        updateCount.run();
        list.setOnItemClickListener((parent, view, position, id) -> {
            ResourceCatalog.SchemaRemovalFile file = adapter.getItem(position);
            if (!file.selectable) return;
            if (!selected.add(file.path)) selected.remove(file.path);
            ((CheckedTextView) view).setChecked(selected.contains(file.path));
            updateCount.run();
        });
        builder.setTitle("删除方案 · " + plan.item.name).setView(content)
                .setNegativeButton("取消", null)
                .setPositiveButton("下一步", (d, w) -> confirmSchemaRemoval(plan, new HashSet<>(selected)))
                .show();
    }

    private void confirmSchemaRemoval(ResourceCatalog.SchemaRemovalPlan plan, Set<String> selected) {
        String message = "将移动 " + selected.size() + " 个文件至可恢复备份，未选文件保持不变。";
        List<String> riskyFiles = new ArrayList<>();
        for (ResourceCatalog.SchemaRemovalFile file : plan.files) {
            if (file.caution && selected.contains(file.path)) riskyFiles.add(file.path);
        }
        if (!riskyFiles.isEmpty()) {
            message += "\n\n谨慎删除：以下 " + riskyFiles.size() + " 个文件可能影响其他方案或共享配置：";
            for (int i = 0; i < Math.min(12, riskyFiles.size()); i++) message += "\n• " + riskyFiles.get(i);
            if (riskyFiles.size() > 12) message += "\n…其余 " + (riskyFiles.size() - 12) + " 项";
        }
        message += "\n\n方案组的启用列表不会自动修改，下次部署前请检查。相关导入记录将封存。请先关闭其他正在使用此资源的编辑器或工具。";
        dialog().setTitle("确认删除方案")
                .setMessage(message)
                .setNegativeButton("取消", null)
                .setPositiveButton(riskyFiles.isEmpty() ? "移至备份" : "确认仍要删除", (d, w) -> runTask("正在复核并移动所选文件…",
                        () -> ResourceCatalog.removeSchema(plan, selected, Config.getTheme(), Config.getGroup(), importHistory),
                        this::resourceRemoved, this::managementFailed)).show();
    }

    private void resourceRemoved(ResourceCatalog.Backup backup) {
        loadManagedResources();
        Toast.makeText(this, "已移至可恢复备份", Toast.LENGTH_SHORT).show();
    }

    private void showBackupActions(ResourceCatalog.Backup backup) {
        dialog().setTitle(backup.name + " · " + backup.type.label)
                .setMessage("删除时间：" + formatHistoryTime(backup.time) + "\n备份位置：" + backup.directory
                        + (backup.group == null ? "" : (backup.type == Type.STYLE ? "\n原主题：" : "\n原方案组：") + backup.group)
                        + "\n\n恢复不会覆盖任何同名资源。")
                .setNegativeButton("关闭", null)
                .setNeutralButton("永久删除", (d, w) -> confirmPurge(backup))
                .setPositiveButton("恢复", (d, w) -> {
                    runTask("正在恢复资源…", () -> {
                        ResourceCatalog.restore(backup, Config.getTheme(), Config.getGroup(), importHistory);
                        return backup.name;
                    }, name -> {
                        loadManagedResources();
                        Toast.makeText(this, "已恢复 " + name, Toast.LENGTH_SHORT).show();
                    }, this::managementFailed);
                }).show();
    }

    private void confirmPurge(ResourceCatalog.Backup backup) {
        dialog().setTitle("永久删除备份")
                .setMessage("将永久删除「" + backup.name + "」的备份内容，可能包含用户词库和私人配置，无法撤销。不会删除现有资源目录。")
                .setNegativeButton("取消", null).setPositiveButton("永久删除", (d, w) -> {
                    runTask("正在删除备份…", () -> {
                        ResourceCatalog.purge(backup);
                        return backup.name;
                    }, name -> loadManagedResources(), this::managementFailed);
                }).show();
    }

    private void managementFailed(Exception error) {
        // 移动或删除失败也可能留下部分备份，重新扫描后再显示实际状态。
        loadManagedResources();
        showError(error);
    }

    // ==================== 临时文件维护 ====================

    private boolean validExport(File file) throws IOException {
        if (file == null || !file.isFile()) return false;
        File directory = file.getCanonicalFile().getParentFile();
        return directory != null && directory.getName().startsWith("export-")
                && directory.getParentFile().equals(cacheDirectory.getCanonicalFile())
                && file.getName().endsWith(".zip");
    }

    private void pruneCache() throws IOException {
        File canonical = cacheDirectory.getCanonicalFile();
        File[] directories = canonical.listFiles();
        if (directories == null) return;
        long cutoff = System.currentTimeMillis() - CACHE_LIFETIME;
        File currentExport = exportFile == null ? null : exportFile.getCanonicalFile().getParentFile();
        for (File directory : directories) {
            String name = directory.getName();
            if (directory.equals(currentExport)) continue;
            if ((name.startsWith("export-") || name.startsWith("import-") || name.startsWith("incoming-"))
                    && directory.lastModified() < cutoff) {
                ResourceArchive.deleteTree(directory);
            }
        }
        // 分享接收方可能稍后才读取 ZIP，不能在 ACTION_SEND 返回时立即删除。
    }
}
