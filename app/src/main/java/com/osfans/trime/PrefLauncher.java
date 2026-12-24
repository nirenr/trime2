/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.osfans.trime;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.database.ContentObserver;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.Menu;
import android.view.View;
import android.view.Window;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.Nullable;
import com.androlua.LuaUtil;
import com.osfans.trime.core.DataManager;
import com.osfans.trime.core.Rime;
import com.osfans.trime.core.RimeMessage;
import com.osfans.trime.core.RimeProto;
import com.osfans.trime.core.SchemaItem;
import com.osfans.trime.dialog.DeployDialog;
import com.osfans.trime.dialog.KeyboardDialog;
import com.osfans.trime.dialog.OptionsDialog;
import com.osfans.trime.dialog.SchemaDialog;
import com.osfans.trime.dialog.SchemaGroupDialog;
import com.osfans.trime.dialog.StyleDialog;
import com.osfans.trime.dialog.ThemeDialog;
import com.osfans.trime.dialog.UserDataSyncDialog;
import com.osfans.trime.dialog.VoiceInputDialog;
import com.osfans.trime.editor.EditorActivity;
import com.osfans.trime.editor.SchemaDocument;
import com.osfans.trime.logs.LogActivity;
import com.osfans.trime.share.ResourceShareActivity;
import com.osfans.trime.theme.ThemeManager;
import com.osfans.trime.ui.EdgeToEdge;
import com.osfans.trime.ui.HomeAppearance;
import com.osfans.trime.ui.HomeCardView;
import com.osfans.trime.ui.HomeConfigNames;
import com.osfans.trime.ui.ReleaseChecker;
import com.osfans.trime.util.Function;
import java.io.File;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.luaj.Globals;
import org.luaj.LuaValue;
import org.luaj.lib.jse.JsePlatform;

public class PrefLauncher extends Activity {
    // 更多菜单的稳定 ID，与显示顺序无关。
    private static final int MENU_TOOLS = 1;
    private static final int MENU_RELEASES = 2;
    private static final int MENU_VERSION = 3;
    private static final int MENU_DYNAMIC_COLOR = 4;
    private static final int MENU_HARDWARE_KEYBOARD = 5;
    private static final int MENU_CHECK_UPDATE = 6;
    private static final int MENU_SYNC_USER_DATA = 7;
    private static final int MENU_LOGS = 8;
    private static final int MENU_FORCE_RIME_STATE = 9;
    private static final int MENU_RESET_KEYBOARD_SIZE = 10;
    private static final int MENU_CLOUD_INPUT = 11;
    private static final int MENU_USER_DICTIONARY = 12;

    private static IBinder mToken;
    private static final String RELEASES = ReleaseChecker.RELEASES;

    // 首页外观及控件。
    private HomeAppearance appearance;
    private LinearLayout root;
    private LinearLayout content;
    private LinearLayout statusCard;
    private ScrollView contentScroll;
    private EditText testInput;
    private TextView statusTitle;
    private TextView statusDetail;
    private TextView statusAction;
    private ImageView statusIcon;
    private HomeCardView themeCard;
    private HomeCardView styleCard;
    private HomeCardView keyboardCard;
    private HomeCardView schemaGroupCard;
    private HomeCardView schemaCard;
    // The state being edited is independent of the live keyboard's state.
    private KeyboardState appearanceState = KeyboardState.PORTRAIT;
    private TextView appearanceStateLabel;
    private boolean imeEnabled;

    // 主题、样式、键盘名称与历史方案共用一个文件读取线程。
    private final ThreadPoolExecutor configNameWorker = new ThreadPoolExecutor(
            1, 1, 0L, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>());
    private final HomeConfigNames configNames = new HomeConfigNames(PrefLauncher::createNameGlobals);
    private Future<?> configNameTask;
    private String configNameSelection;
    private HomeConfigNames.Names displayedNames;
    private long configNameGeneration;
    private boolean configNamesLoading;
    private boolean destroyed;

    // 引擎尚未启动时读取历史方案，不主动启动 Rime。
    private Future<?> offlineSchemaTask;
    private String offlineSchemaSelection;
    private SchemaItem offlineSchema;
    private boolean offlineSchemaLoaded;
    private long offlineSchemaGeneration;

    // 监听系统输入法启用和切换状态。
    private final ContentObserver imeObserver = new ContentObserver(new Handler(Looper.getMainLooper())) {

        @Override
        public void onChange(boolean selfChange) {
            refreshStatus();
        }
    };

    // Native 消息可能来自工作线程，界面更新统一投递到主线程。
    private final Handler schemaHandler = new Handler(Looper.getMainLooper());
    private volatile boolean homeStarted;
    private volatile RimeProto.Status displayedSchemaStatus;
    private final Runnable schemaRefresh = () -> {
        if (homeStarted && !destroyed) {
            refreshStatus();
        }
    };
    private final Rime.Consumer<RimeMessage<?>> schemaListener = message -> {
        if (!homeStarted) {
            return;
        }
        if (message instanceof RimeMessage.StatusMessage) {
            RimeProto.Status incoming = ((RimeMessage.StatusMessage) message).getData();
            RimeProto.Status shown = displayedSchemaStatus;
            if (incoming == null || (shown != null
                    && TextUtils.equals(incoming.getSchemaId(), shown.getSchemaId())
                    && TextUtils.equals(incoming.getSchemaName(), shown.getSchemaName()))) {
                return;
            }
        } else if (!(message instanceof RimeMessage.SchemaMessage)) {
            return;
        }
        // 不在 Native 回调中直接查询 JNI 或操作 View；合并重复刷新请求。
        schemaHandler.removeCallbacks(schemaRefresh);
        schemaHandler.post(schemaRefresh);
    };

    // 检查更新使用独立线程，不占用配置读取线程或 Rime 工作线程。
    private Future<?> updateTask;
    private final ThreadPoolExecutor updateWorker = new ThreadPoolExecutor(
            1, 1, 10L, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
    private AlertDialog updateDialog;
    private long updateGeneration;

    // ==================== Activity 生命周期与公开接口 ====================

    public static IBinder getToken() {
        return mToken;
    }

    @Override
    protected void onCreate(@Nullable Bundle state) {
        setTheme(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ? android.R.style.Theme_DeviceDefault_DayNight : android.R.style.Theme_DeviceDefault);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        super.onCreate(state);
        DataManager.sync();
        if (state != null) {
            try {
                appearanceState = KeyboardState.valueOf(state.getString("home.appearance_state", KeyboardState.PORTRAIT.name()));
            } catch (IllegalArgumentException ignored) {
                appearanceState = KeyboardState.PORTRAIT;
            }
        }
        buildHome();
        if (state != null) {
            testInput.setText(state.getString("home.test", ""));
            final int savedScrollY = state.getInt("home.scroll");
            contentScroll.post(() -> contentScroll.scrollTo(0, savedScrollY));
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        mToken = getWindow().getDecorView().getWindowToken();
        getContentResolver().registerContentObserver(Settings.Secure.getUriFor(Settings.Secure.DEFAULT_INPUT_METHOD), false, imeObserver);
        getContentResolver().registerContentObserver(Settings.Secure.getUriFor(Settings.Secure.ENABLED_INPUT_METHODS), false, imeObserver);
        homeStarted = true;
        Rime.registerRimeMessageHandler(schemaListener);
        refreshStatus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        LuaUtil.checkStorage(this);
        refreshStatus();
    }

    @Override
    public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus) {
            refreshStatus();
        }
    }

    @Override
    public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        buildHome();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("home.appearance_state", appearanceState.name());
        if (testInput != null) {
            state.putString("home.test", testInput.getText().toString());
        }
        if (contentScroll != null) {
            state.putInt("home.scroll", contentScroll.getScrollY());
        }
    }

    @Override
    protected void onStop() {
        // 先标记首页不可见，再注销监听和取消任务，防止迟到的回调更新界面。
        homeStarted = false;
        cancelUpdate();
        Rime.unregisterRimeMessageHandler(schemaListener);
        schemaHandler.removeCallbacks(schemaRefresh);
        cancelOfflineSchema();
        getContentResolver().unregisterContentObserver(imeObserver);
        mToken = null;
        cancelConfigNames();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        cancelUpdate();
        updateWorker.shutdownNow();
        cancelOfflineSchema();
        cancelConfigNames();
        configNameWorker.shutdownNow();
        super.onDestroy();
    }

    // ==================== 首页布局 ====================

    // 横竖屏或动态配色变化时重建首页，同时保留测试输入内容、光标、焦点和滚动位置。
    private void buildHome() {
        String draft = testInput == null ? "" : testInput.getText().toString();
        int selection = testInput == null ? 0 : testInput.getSelectionStart();
        int oldScroll = contentScroll == null ? 0 : contentScroll.getScrollY();
        boolean focused = testInput != null && testInput.hasFocus();
        appearance = new HomeAppearance(this, isDynamicColorEnabled());
        root = createVerticalLayout();
        root.setBackgroundColor(appearance.page);
        root.setFocusableInTouchMode(true);
        buildToolbar();
        contentScroll = new ScrollView(this);
        contentScroll.setFillViewport(true);
        contentScroll.setClipToPadding(false);
        contentScroll.setVerticalScrollBarEnabled(false);
        content = createVerticalLayout();
        content.setPadding(dp(16), dp(4), dp(16), dp(16));
        contentScroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        root.addView(contentScroll, new LinearLayout.LayoutParams(-1, 0, 1));
        buildStatusCard();
        boolean narrow = getResources().getConfiguration().screenWidthDp < 360
                || getResources().getConfiguration().fontScale > 1.2f;
        boolean compact = getResources().getConfiguration().fontScale > 1.1f;
        buildAppearanceCards(narrow, compact);
        buildInputCards(narrow);
        buildEditorCards(narrow);
        buildResourceCards(narrow);
        buildTestInput(draft, selection);
        setContentView(root);
        EdgeToEdge.apply(this, root);
        refreshStatus();
        contentScroll.post(() -> contentScroll.scrollTo(0, oldScroll));
        if (focused) {
            testInput.requestFocus();
        } else {
            root.requestFocus();
        }
    }

    private void buildToolbar() {
        LinearLayout toolbar = createHorizontalLayout();
        toolbar.setPadding(dp(16), dp(8), dp(12), dp(8));
        toolbar.setMinimumHeight(dp(64));
        TextView title = appearance.text(getString(R.string.app_name_release), 24, appearance.ink, true);
        title.setMaxLines(2);
        toolbar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout deployButton = createHorizontalLayout();
        deployButton.setPadding(dp(12), 0, dp(12), 0);
        deployButton.setMinimumHeight(dp(48));
        deployButton.addView(HomeCardView.icon(this, R.drawable.home_deploy, appearance.accent), new LinearLayout.LayoutParams(dp(22), dp(22)));
        TextView deployLabel = appearance.text("部署", 14, appearance.accent, true);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(-2, -2);
        labelParams.setMarginStart(dp(6));
        deployButton.addView(deployLabel, labelParams);
        deployLabel.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        deployButton.setContentDescription("部署");
        appearance.clickable(deployButton, appearance.soft, 24, 0, v -> deploy());
        toolbar.addView(deployButton, new LinearLayout.LayoutParams(-2, -2));
        ImageView moreButton = HomeCardView.icon(this, R.drawable.home_more, appearance.ink);
        moreButton.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        moreButton.setContentDescription("更多功能");
        moreButton.setPadding(dp(12), dp(12), dp(12), dp(12));
        appearance.clickable(moreButton, appearance.page, 24, 0, this::showMoreMenu);
        toolbar.addView(moreButton, new LinearLayout.LayoutParams(dp(48), dp(48)));
        root.addView(toolbar, new LinearLayout.LayoutParams(-1, -2));
    }

    private void buildStatusCard() {
        statusCard = createHorizontalLayout();
        statusCard.setPadding(dp(12), dp(12), dp(12), dp(12));
        statusCard.setMinimumHeight(dp(76));
        statusIcon = HomeCardView.icon(this, R.drawable.home_check, appearance.success);
        statusCard.addView(statusIcon, new LinearLayout.LayoutParams(dp(28), dp(28)));
        LinearLayout labels = createVerticalLayout();
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(0, -2, 1);
        labelParams.setMarginStart(dp(12));
        statusTitle = appearance.text("", 16, appearance.ink, true);
        statusDetail = appearance.text("", 12, appearance.muted, false);
        labels.addView(statusTitle);
        labels.addView(statusDetail);
        statusCard.addView(labels, labelParams);
        statusAction = appearance.text("切换", 14, appearance.accent, true);
        statusAction.setGravity(Gravity.CENTER);
        statusAction.setMinHeight(dp(48));
        statusAction.setPadding(dp(14), 0, dp(14), 0);
        appearance.clickable(statusAction, appearance.soft, 24, 0, v -> switchIme());
        statusCard.addView(statusAction, new LinearLayout.LayoutParams(-2, -2));
        content.addView(statusCard, new LinearLayout.LayoutParams(-1, -2));
    }

    private void buildAppearanceCards(boolean narrow, boolean compact) {
        buildAppearanceHeading();
        themeCard = createCard(R.drawable.home_image, appearance.accent, "键盘主题", !narrow && !compact, "", v -> new ThemeDialog(this, appearanceState, this::refreshStatus).show());
        styleCard = createCard(R.drawable.home_palette, appearance.accent, "配色样式", !narrow && !compact, "", v -> new StyleDialog(this, appearanceState, this::refreshStatus).show());
        keyboardCard = createCard(R.drawable.home_keyboard, appearance.accent, "默认键盘", !narrow && !compact, "", v -> new KeyboardDialog(this, appearanceState, this::refreshStatus).show());
        // 窄屏和大字体使用更少的列，防止标签被截断。
        if (narrow) {
            addCardRow(themeCard);
            addCardRow(styleCard);
            addCardRow(keyboardCard);
        } else if (compact) {
            addCardRow(themeCard);
            addCardRow(styleCard, keyboardCard);
        } else {
            addCardRow(themeCard, styleCard, keyboardCard);
        }
    }

    private void buildAppearanceHeading() {
        LinearLayout heading = createHorizontalLayout();
        TextView title = appearance.text("外观配置", 17, appearance.ink, true);
        heading.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);

        LinearLayout selector = createHorizontalLayout();
        selector.setPadding(dp(10), 0, dp(8), 0);
        selector.setMinimumHeight(dp(44));
        appearanceStateLabel = appearance.text(appearanceState.label, 14, appearance.accent, false);
        appearanceStateLabel.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        selector.addView(appearanceStateLabel, new LinearLayout.LayoutParams(-2, -2));
        ImageView arrow = HomeCardView.icon(this, R.drawable.ic_baseline_arrow_drop_down_24, appearance.accent);
        LinearLayout.LayoutParams arrowParams = new LinearLayout.LayoutParams(dp(20), dp(20));
        arrowParams.setMarginStart(dp(4));
        selector.addView(arrow, arrowParams);
        selector.setContentDescription("设置模式：" + appearanceState.label);
        appearance.clickable(selector, appearance.surface, 8, appearance.outline, view -> {
            PopupMenu menu = new PopupMenu(this, view);
            KeyboardState[] states = KeyboardState.values();
            for (int i = 0; i < states.length; i++) {
                menu.getMenu().add(0, i, i, states[i].label)
                        .setCheckable(true).setChecked(states[i] == appearanceState);
            }
            menu.getMenu().setGroupCheckable(0, true, true);
            menu.setOnMenuItemClickListener(item -> {
                appearanceState = states[item.getItemId()];
                appearanceStateLabel.setText(appearanceState.label);
                selector.setContentDescription("设置模式：" + appearanceState.label);
                refreshStatus();
                return true;
            });
            menu.show();
        });
        heading.addView(selector, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(18);
        params.bottomMargin = dp(10);
        content.addView(heading, params);
    }

    private void buildInputCards(boolean narrow) {
        addSection("输入配置");
        schemaGroupCard = createCard(R.drawable.home_layers, appearance.accent, "方案组", false, "", v -> new SchemaGroupDialog(this).show());
        HomeCardView manageCard = createCard(R.drawable.home_folder, appearance.accent, "管理方案", false, null, v -> new SchemaDialog(this).show());
        schemaCard = createCard(R.drawable.home_document, appearance.accent, "输入方案", false, "", v -> new OptionsDialog(this).show());
        HomeCardView voiceCard = createCard(R.drawable.home_mic, appearance.accent, "语音识别引擎", false, null, v -> new VoiceInputDialog(this).show());
        addCardPair(narrow, schemaGroupCard, manageCard);
        addCardPair(narrow, schemaCard, voiceCard);
    }

    private void buildEditorCards(boolean narrow) {
        addSection("编辑工作台");
        int purple = appearance.dark ? 0xffc9abff : 0xff7652c5;
        int orange = appearance.dark ? 0xffffc18b : 0xffb75a27;
        addCardPair(narrow, createCard(R.drawable.home_image, purple, "主题编辑器", false, null, v -> openEditor(0)), createCard(R.drawable.home_palette, orange, "样式编辑器", false, null, v -> openEditor(1)));
        addCardPair(narrow, createCard(R.drawable.home_keyboard, appearance.accent, "键盘编辑器", false, null, v -> openEditor(2)), createCard(R.drawable.home_code, purple, "方案编辑器", false, null, v -> openEditor(3)));
    }

    private void buildResourceCards(boolean narrow) {
        addSection("资源管理");
        addCardPair(narrow,
                createCard(R.drawable.home_export, appearance.accent, "导出", false, null,
                        v -> openResourcePage(ResourceShareActivity.MODE_EXPORT)),
                createCard(R.drawable.home_import, appearance.accent, "导入", false, null,
                        v -> openResourcePage(ResourceShareActivity.MODE_IMPORT)));
        addCardPair(narrow,
                createCard(R.drawable.home_history, appearance.accent, "导入记录", false, null,
                        v -> openResourcePage(ResourceShareActivity.MODE_HISTORY)),
                createCard(R.drawable.home_folder, appearance.accent, "资源管理", false, null,
                        v -> openResourcePage(ResourceShareActivity.MODE_MANAGE)));
        addCardRow(createCard(R.drawable.home_download, appearance.accent, "在线下载", false, "Rime 输入方案与词库",
                v -> startActivity(new Intent(this, com.osfans.trime.share.OnlineSchemaActivity.class)
                        .putExtra(ResourceShareActivity.EXTRA_DYNAMIC_COLOR, isDynamicColorEnabled()))));
    }

    private void openResourcePage(String mode) {
        startActivity(new Intent(this, ResourceShareActivity.class)
                .putExtra(ResourceShareActivity.EXTRA_DYNAMIC_COLOR, isDynamicColorEnabled())
                .putExtra(ResourceShareActivity.EXTRA_MODE, mode));
    }

    private void buildTestInput(String draft, int selection) {
        LinearLayout bottomBar = createHorizontalLayout();
        bottomBar.setPadding(dp(16), dp(8), dp(16), dp(12));
        LinearLayout inputContainer = createHorizontalLayout();
        inputContainer.setPadding(dp(14), 0, dp(12), 0);
        inputContainer.setBackground(appearance.shape(appearance.surface, 26, appearance.outline));
        ImageView icon = HomeCardView.icon(this, R.drawable.home_keyboard, appearance.muted);
        inputContainer.addView(icon, new LinearLayout.LayoutParams(dp(24), dp(24)));
        testInput = new EditText(this);
        testInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        testInput.setMinLines(1);
        testInput.setMaxLines(2);
        testInput.setTextSize(15);
        testInput.setTextColor(appearance.ink);
        testInput.setHintTextColor(appearance.muted);
        testInput.setHint("点击测试键盘");
        testInput.setBackgroundColor(Color.TRANSPARENT);
        testInput.setMinHeight(dp(52));
        testInput.setPadding(dp(12), 0, 0, 0);
        testInput.setText(draft);
        testInput.setSelection(Math.max(0, Math.min(selection, draft.length())));
        inputContainer.addView(testInput, new LinearLayout.LayoutParams(0, -2, 1));
        bottomBar.addView(inputContainer, new LinearLayout.LayoutParams(-1, -2));
        root.addView(bottomBar, new LinearLayout.LayoutParams(-1, -2));
        icon.setOnClickListener(v -> {
            testInput.requestFocus();
            ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).showSoftInput(testInput, InputMethodManager.SHOW_IMPLICIT);
        });
    }

    // ==================== 输入法状态与配置显示 ====================

    private boolean isOurIme(InputMethodInfo info) {
        return getPackageName().equals(info.getPackageName()) && TrimeService.class.getName().equals(info.getServiceName());
    }

    private void refreshStatus() {
        if (statusCard == null) {
            return;
        }
        refreshImeStatus();
        String themeId = Config.getTheme(appearanceState);
        // A missing override is resolved from this theme's Lua default on the name worker.
        String styleId = Config.getStyle(themeId, appearanceState, null);
        schemaGroupCard.setValue(Config.getGroup());
        TrimeService service = TrimeService.getInstance();
        Rime rime = service == null ? null : service.getRime();
        boolean rimeReady = rime != null && rime.isReady();
        RimeProto.Status currentStatus = null;
        if (rimeReady) {
            try {
                currentStatus = Rime.getRimeStatus();
            } catch (RuntimeException ignored) {
            }
        }
        displayedSchemaStatus = currentStatus;
        String schemaId = currentStatus == null ? null : currentStatus.getSchemaId();
        String schemaName = currentStatus == null ? null : currentStatus.getSchemaName();
        if (!rimeReady || TextUtils.isEmpty(schemaId)) {
            showOfflineSchema();
        } else if (".default".equals(schemaId)) {
            cancelOfflineSchema();
            schemaCard.setValue("未选择");
        } else {
            cancelOfflineSchema();
            schemaCard.setValue(TextUtils.isEmpty(schemaName) || schemaName.trim().isEmpty() ? schemaId : schemaName);
        }
        if ((!rimeReady || TextUtils.isEmpty(schemaId)) && offlineSchemaLoaded && offlineSchema != null)
            schemaId = offlineSchema.getId();
        refreshConfigNames(appearanceState, themeId, styleId, schemaId);
    }

    private void refreshImeStatus() {
        InputMethodManager inputMethodManager = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        String activeImeId = Settings.Secure.getString(getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        imeEnabled = false;
        boolean imeSelected = false;
        if (inputMethodManager != null) {
            for (InputMethodInfo info : inputMethodManager.getEnabledInputMethodList()) {
                if (isOurIme(info)) {
                    imeEnabled = true;
                    imeSelected = info.getId().equals(activeImeId);
                    break;
                }
            }
        }
        statusCard.setBackground(appearance.shape(imeEnabled ? appearance.successSurface : appearance.surface, 18, imeEnabled ? 0 : appearance.outline));
        statusIcon.setImageResource(imeEnabled ? R.drawable.home_check : R.drawable.home_alert);
        statusIcon.setColorFilter(imeEnabled ? appearance.success : appearance.accent);
        statusTitle.setText(imeSelected ? "正在使用" + getString(R.string.app_name_release) : imeEnabled ? "输入法已启用" : "输入法未启用");
        statusDetail.setText(imeSelected ? "Rime 输入引擎" : imeEnabled ? "点击切换为当前输入法" : "请在系统设置中启用");
        statusAction.setText(imeEnabled ? "切换" : "启用");
    }

    private void switchIme() {
        if (!imeEnabled) {
            startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS));
        } else {
            ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).showInputMethodPicker();
        }
    }

    // ==================== 配置名称异步加载 ====================

    // 配置名称使用与可视化编辑器相同的独立 Lua 环境，禁用常见的 I/O 和 Android 桥接接口。
    private static Globals createNameGlobals() {
        Globals globals = JsePlatform.standardGlobals();
        String[] disabledLibraries = {
                "io", "os", "luajava", "debug", "package", "require",
                "dofile", "loadfile", "load", "loadstring", "module"
        };
        for (String library : disabledLibraries) {
            globals.set(library, LuaValue.NIL);
        }
        return globals;
    }

    private void refreshConfigNames(KeyboardState state, String themeId, String styleId, String schemaId) {
        if (destroyed) {
            return;
        }
        final String group = Config.getGroup();
        String selection = state.name() + "\n" + themeId + "\n" + styleId + "\n" + schemaId + "\n" + group;
        boolean same = selection.equals(configNameSelection);
        if (!same) {
            cancelConfigNames();
            configNameSelection = selection;
            displayedNames = null;
        }
        // 缓存未命中时先显示配置 ID，异步加载后再替换为实际名称。
        applyConfigNames(displayedNames == null
                ? new HomeConfigNames.Names(themeId, TextUtils.isEmpty(styleId) ? "主题默认" : styleId,
                        "正在读取键盘…")
                : displayedNames);
        if (configNamesLoading) {
            return;
        }
        final long generation = ++configNameGeneration;
        configNamesLoading = true;
        configNameTask = configNameWorker.submit(() -> {
            HomeConfigNames.Names result;
            try {
                File user = new File(Config.getDataDir(), "schemas/" + group);
                String alphabet = group.equals(Config.getGroup()) ? ThemeManager.getKeyboardAlphabet(schemaId)
                        : com.osfans.trime.theme.KeyboardResolver.alphabet(schemaId, user, DataManager.getSharedDataDir(), false);
                result = configNames.readForSchema(new File(Config.getThemeDir(themeId)), themeId, styleId, schemaId, state,
                        Config.getKeyboardPreference(themeId, schemaId, state), alphabet);
            } catch (Exception e) {
                result = new HomeConfigNames.Names(themeId, TextUtils.isEmpty(styleId) ? "主题默认" : styleId, "键盘读取失败");
            }
            final HomeConfigNames.Names names = result;
            runOnUiThread(() -> {
                // 旧任务不得覆盖用户刚切换的配置名称。
                if (destroyed || generation != configNameGeneration
                        || !selection.equals(configNameSelection)) {
                    return;
                }
                configNamesLoading = false;
                displayedNames = names;
                applyConfigNames(names);
            });
        });
    }

    private void applyConfigNames(HomeConfigNames.Names names) {
        if (themeCard != null) {
            themeCard.setValue(names.theme);
            styleCard.setValue(names.style);
            keyboardCard.setValue(names.keyboard);
        }
    }

    // 取消尚未完成的名称任务；已开始的任务不强制中断，由版本号过滤过期结果。
    private void cancelConfigNames() {
        configNameGeneration++;
        configNamesLoading = false;
        if (configNameTask != null) {
            configNameTask.cancel(false);
            configNameTask = null;
            configNameWorker.purge();
        }
    }

    // ==================== 历史方案读取 ====================

    // Rime 未就绪时先读取上次使用的方案，避免首页一直显示未选择。
    private void showOfflineSchema() {
        final String groupId = Config.getGroup();
        final String savedId = Function.loadString(this, "select_schema_id", "");
        final String selection = groupId + "\n" + savedId;
        if (!selection.equals(offlineSchemaSelection)) {
            cancelOfflineSchema();
            offlineSchemaSelection = selection;
        }
        if (offlineSchemaLoaded) {
            if (offlineSchema != null) {
                String name = offlineSchema.getName();
                schemaCard.setValue((TextUtils.isEmpty(name) ? offlineSchema.getId() : name) + "（上次）");
            } else {
                schemaCard.setValue(imeEnabled ? "暂无方案记录" : "请先启用输入法");
            }
            return;
        }
        schemaCard.setValue("正在读取方案…");
        if (offlineSchemaTask != null || !homeStarted || destroyed) {
            return;
        }
        final long generation = ++offlineSchemaGeneration;
        offlineSchemaTask = configNameWorker.submit(() -> {
            SchemaItem result = null;
            try {
                File userSchemaDir = new File(Config.getDataDir(), "schemas/" + groupId);
                File sharedDataDir = DataManager.getSharedDataDir();
                result = SchemaDocument.lastUsed(userSchemaDir, sharedDataDir, savedId);
            } catch (RuntimeException ignored) {
            }
            final SchemaItem item = result;
            schemaHandler.post(() -> {
                if (destroyed || !homeStarted || generation != offlineSchemaGeneration
                        || !selection.equals(offlineSchemaSelection)) {
                    return;
                }
                offlineSchemaTask = null;
                offlineSchema = item;
                offlineSchemaLoaded = true;
                // 磁盘读取期间引擎可能已就绪，刷新时优先采用实时状态。
                refreshStatus();
            });
        });
    }

    private void cancelOfflineSchema() {
        if (offlineSchemaSelection == null && offlineSchemaTask == null) {
            return;
        }
        offlineSchemaGeneration++;
        if (offlineSchemaTask != null) {
            offlineSchemaTask.cancel(true);
            offlineSchemaTask = null;
            configNameWorker.purge();
        }
        offlineSchemaSelection = null;
        offlineSchema = null;
        offlineSchemaLoaded = false;
    }

    // ==================== GitHub 检查更新 ====================

    private void checkUpdate() {
        if (destroyed || !homeStarted || updateTask != null) {
            return;
        }
        final String current;
        try {
            current = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            Toast.makeText(this, "无法读取当前版本", Toast.LENGTH_SHORT).show();
            return;
        }
        final long generation = ++updateGeneration;
        updateDialog = new AlertDialog.Builder(this)
                .setTitle("检查更新")
                .setMessage("正在查询 GitHub 发行版本…")
                .setNegativeButton("取消", null)
                .create();
        updateDialog.setOnDismissListener(dialog -> cancelUpdate());
        updateDialog.show();
        updateWorker.allowCoreThreadTimeOut(true);
        updateTask = updateWorker.submit(() -> {
            try {
                ReleaseChecker.Release release = ReleaseChecker.fetch();
                runOnUiThread(() -> showUpdateResult(generation, current, release));
            } catch (Exception e) {
                runOnUiThread(() -> showUpdateError(generation, e));
            }
        });
    }

    private void showUpdateResult(long generation, String current, ReleaseChecker.Release release) {
        if (generation != updateGeneration || destroyed || !homeStarted) {
            return;
        }
        cancelUpdate();
        Integer comparison = ReleaseChecker.compareVersions(release.tag, current);
        String title;
        if (comparison == null) {
            title = "发行版本信息";
        } else if (comparison > 0) {
            title = "发现新版本";
        } else if (comparison == 0) {
            title = "已是最新版本";
        } else {
            title = "当前版本高于正式发行版";
        }
        String message = "当前版本：" + current + "\n发行版本：" + release.tag;
        if (comparison == null) {
            message += "\n版本格式不同，请手动确认。";
        }
        if (!release.title.isEmpty()) {
            message += "\n\n" + release.title;
        }
        if (!release.notes.isEmpty()) {
            String notes = release.notes;
            if (notes.length() > 16000) {
                notes = notes.substring(0, 16000) + "\n…（完整说明请查看发行版）";
            }
            message += "\n\n" + notes;
        }
        updateDialog = new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setNegativeButton("关闭", null)
                .setPositiveButton("查看发行版", (d, w) -> openRelease(release.url))
                .show();
        updateDialog.setOnDismissListener(d -> updateDialog = null);
    }

    private void showUpdateError(long generation, Exception e) {
        if (generation != updateGeneration || destroyed || !homeStarted) {
            return;
        }
        cancelUpdate();
        String reason = e.getMessage();
        updateDialog = new AlertDialog.Builder(this)
                .setTitle("检查更新失败")
                .setMessage("请检查网络连接后重试。" + (reason == null ? "" : "\n" + reason))
                .setNegativeButton("关闭", null)
                .setPositiveButton("打开 GitHub", (d, w) -> openRelease(RELEASES))
                .show();
        updateDialog.setOnDismissListener(d -> updateDialog = null);
    }

    // 取消网络任务并关闭进度或结果对话框；递增版本号以丢弃迟到的回调。
    private void cancelUpdate() {
        updateGeneration++;
        if (updateTask != null) {
            updateTask.cancel(true);
            updateTask = null;
        }
        updateWorker.purge();
        if (updateDialog != null) {
            AlertDialog dialog = updateDialog;
            updateDialog = null;
            dialog.setOnDismissListener(null);
            dialog.dismiss();
        }
    }

    private void openRelease(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, url, Toast.LENGTH_LONG).show();
        }
    }

    // ==================== 菜单与功能入口 ====================

    private void showMoreMenu(View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        Menu items = menu.getMenu();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) items.setGroupDividerEnabled(true);
        // 工具与维护。
        items.add(0, MENU_TOOLS, 0, "工具管理");
        items.add(0, MENU_CLOUD_INPUT, 0, "云输入设置");
        items.add(0, MENU_USER_DICTIONARY, 1, "用户词库管理");
        items.add(0, MENU_SYNC_USER_DATA, 1, "同步用户词库");
        items.add(0, MENU_LOGS, 2, "查看日志");
        // 键盘与外观。
        items.add(1, MENU_RESET_KEYBOARD_SIZE, 3, "重置键盘大小");
        items.add(1, MENU_FORCE_RIME_STATE, 4, "使用 Rime 状态管理")
                .setCheckable(true)
                .setChecked(Config.isForceRimeStateManagement());
        items.add(1, MENU_HARDWARE_KEYBOARD, 5, "连接实体键盘时显示虚拟键盘")
                .setCheckable(true)
                .setChecked(Function.loadBoolean(
                        this, TrimeService.PREF_HARDWARE_SOFT_KEYBOARD, false));
        if (Build.VERSION.SDK_INT >= 31) {
            items.add(1, MENU_DYNAMIC_COLOR, 6, "跟随系统动态配色")
                    .setCheckable(true)
                    .setChecked(isDynamicColorEnabled());
        }
        // 更新与版本。
        items.add(2, MENU_CHECK_UPDATE, 7, "检查更新");
        items.add(2, MENU_RELEASES, 8, "下载更多版本");
        items.add(2, MENU_VERSION, 9, "版本信息");
        menu.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case MENU_TOOLS:
                    startActivity(new Intent(this, ToolActivity.class));
                    return true;

                case MENU_CLOUD_INPUT:
                    com.osfans.trime.cloud.CloudInputActivity.open(this);
                    return true;

                case MENU_SYNC_USER_DATA:
                    UserDataSyncDialog.show(this);
                    return true;

                case MENU_USER_DICTIONARY:
                    com.osfans.trime.data.userdict.UserDictionaryActivity.open(this);
                    return true;

                case MENU_LOGS:
                    startActivity(new Intent(this, LogActivity.class));
                    return true;

                case MENU_RESET_KEYBOARD_SIZE:
                    Config.resetKeyboardSize();
                    TrimeService keyboardService = TrimeService.getInstance();
                    if (keyboardService != null) keyboardService.reloadTheme();
                    Toast.makeText(this, "已重置所有模式的键盘大小和悬浮位置", Toast.LENGTH_SHORT).show();
                    return true;

                case MENU_RELEASES:
                    openRelease(RELEASES);
                    return true;

                case MENU_CHECK_UPDATE:
                    checkUpdate();
                    return true;

                case MENU_VERSION:
                    showVersion();
                    return true;

                case MENU_DYNAMIC_COLOR:
                    getPreferences(MODE_PRIVATE).edit().putBoolean("home.dynamic", !isDynamicColorEnabled()).apply();
                    buildHome();
                    return true;

                case MENU_HARDWARE_KEYBOARD:
                    boolean showSoftKeyboard = !Function.loadBoolean(this, TrimeService.PREF_HARDWARE_SOFT_KEYBOARD, false);
                    Function.saveBoolean(this, TrimeService.PREF_HARDWARE_SOFT_KEYBOARD, showSoftKeyboard);
                    TrimeService service = TrimeService.getInstance();
                    if (service != null) {
                        service.refreshHardwareKeyboardMode();
                    }
                    return true;

                case MENU_FORCE_RIME_STATE:
                    Config.setForceRimeStateManagement(!Config.isForceRimeStateManagement());
                    item.setChecked(Config.isForceRimeStateManagement());
                    TrimeService activeService = TrimeService.getInstance();
                    if (activeService != null) activeService.refreshRimeStateManagement();
                    return true;

                default:
                    return false;

            }
        });
        menu.show();
    }

    private void deploy() {
        if (TrimeService.getInstance() == null) {
            Toast.makeText(this, "请先启用输入法", Toast.LENGTH_SHORT).show();
            return;
        }
        new DeployDialog(this).show();
    }

    private void openEditor(int mode) {
        startActivity(new Intent(this, EditorActivity.class).putExtra(EditorActivity.MODE, mode));
    }

    private void showVersion() {
        String version = "未知版本";
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            version = info.versionName;
        } catch (PackageManager.NameNotFoundException ignored) {
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.app_name_release)
                .setMessage("版本：" + version
                        + "\n\nRime：" + Rime.getLibrimeVersion()
                        + "\nLua（Rime）：" + Rime.getLuaVersion()
                        + "\nLua（应用脚本）：" + org.luaj.Lua._VERSION
                        + "\nOpenCC：" + Rime.getOpenCCVersion()
                        + "\n\n" + RELEASES)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    // ==================== 布局辅助方法 ====================

    private int dp(float value) {
        return appearance.dp(value);
    }

    private boolean isDynamicColorEnabled() {
        return getPreferences(MODE_PRIVATE).getBoolean("home.dynamic", false);
    }

    private LinearLayout createVerticalLayout() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout createHorizontalLayout() {
        LinearLayout layout = new LinearLayout(this);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    private void addSection(String label) {
        TextView heading = appearance.text(label, 17, appearance.ink, true);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(18);
        params.bottomMargin = dp(10);
        content.addView(heading, params);
        if (Build.VERSION.SDK_INT >= 28) {
            heading.setAccessibilityHeading(true);
        }
    }

    private HomeCardView createCard(int icon, int color, String label, boolean verticalCard, String value, View.OnClickListener action) {
        return new HomeCardView(this, appearance, icon, color, label, verticalCard, value, action);
    }

    private void addCardRow(HomeCardView... items) {
        LinearLayout row = createHorizontalLayout();
        row.setGravity(Gravity.TOP);
        row.setBaselineAligned(false);
        for (int i = 0; i < items.length; i++) {
            LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(0, -1, 1);
            if (i > 0) {
                cardParams.setMarginStart(dp(8));
            }
            row.addView(items[i], cardParams);
        }
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2);
        rowParams.bottomMargin = dp(8);
        content.addView(row, rowParams);
    }

    private void addCardPair(boolean narrow, HomeCardView first, HomeCardView second) {
        if (narrow) {
            addCardRow(first);
            addCardRow(second);
        } else {
            addCardRow(first, second);
        }
    }

}
