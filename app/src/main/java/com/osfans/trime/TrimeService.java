/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime;

import static com.osfans.trime.core.RimeKeyMap.RimeKey_VoidSymbol;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.hardware.input.InputManager;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.Html;
import android.text.InputType;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.CursorAnchorInfo;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityViewCommand;

import com.androlua.LuaActivity;
import com.androlua.LuaDialog;
import com.androlua.LuaUtil;
import com.osfans.trime.candidate.CandidateView;
import com.osfans.trime.candidate.CandidatesManager;
import com.osfans.trime.core.CandidateItem;
import com.osfans.trime.core.Rime;
import com.osfans.trime.core.InputPrivacy;
import com.osfans.trime.core.RimeMessage;
import com.osfans.trime.core.RimeProto;
import com.osfans.trime.dialog.KeyboardDialog;
import com.osfans.trime.dialog.OptionsDialog;
import com.osfans.trime.dialog.SchemaGroupDialog;
import com.osfans.trime.dialog.StyleDialog;
import com.osfans.trime.dialog.ThemeDialog;
import com.osfans.trime.enums.InlineModeType;
import com.osfans.trime.enums.WindowsPositionType;
import com.osfans.trime.keyboard.FloatKeyboard;
import com.osfans.trime.keyboard.ModifierState;
import com.osfans.trime.theme.ThemeManager;
import com.osfans.trime.util.Function;
import com.osfans.trime.util.HttpUtil;
import com.osfans.trime.util.Cloud;
import com.osfans.trime.cloud.CloudInputController;
import com.osfans.trime.cloud.CloudInputSnapshot;
import com.osfans.trime.cloud.CloudCandidateFilter;
import com.osfans.trime.cloud.AiCloudInput;
import com.osfans.trime.cloud.AiCloudRequest;

import org.luaj.Globals;
import org.luaj.LuaTable;
import org.luaj.LuaValue;
import org.luaj.lib.ResourceFinder;
import org.luaj.lib.jse.JsePlatform;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class TrimeService extends InputMethodService {
    // 1. 常量与静态变量
    private static final String TAG = "TrimeService";
    private static volatile TrimeService sInstance;
    private volatile boolean mDestroyed;


    // 成员变量 - 逻辑处理与状态
    private Rime mRime;
    private final Handler mHandler = new Handler();
    private final java.util.concurrent.ExecutorService mKeyboardSettings = java.util.concurrent.Executors.newSingleThreadExecutor();
    private final Rime.Consumer<RimeMessage<?>> mMessageHandler = this::handleRimeMessage;
    private AlertDialog mOptionsDialog;
    private CharSequence lastCommittedText;
    private InlineModeType inlinePreedit = InlineModeType.INLINE_NONE;

    // 成员变量 - 标志位
    private boolean mShowExtractedCandidatesView = false;
    private boolean keyUpNeeded;
    // 只记录已被 Rime 消费的虚拟大写组合键，抬起时保持同一 keysym。
    private int upperShortcutReleaseCode = -1;
    private int upperShortcutReleaseValue;
    private boolean enterAsLineBreak;
    private String mActionLabel;
    private boolean mTempAsciiMode;
    private boolean canCompose;
    private boolean reset_ascii_mode;
    private boolean mAsciiMode;
    private View mCustomView;
    private List<String> mClipboard;
    private ClipboardManager manager;
    private ClipboardManager.OnPrimaryClipChangedListener mOnPrimaryClipChangedListener;
    private int mClipboardSize = 300;
    private ArrayList<String> mPhrase;
    private RootInputView mRootInputView;
    // 两个系统容器共用同一个 RootInputView，任何时刻只有一个容器挂载它。
    private FrameLayout mSoftInputHost;
    private FrameLayout mHardwareCandidatesHost;
    private volatile boolean mHardwareInput;
    private volatile boolean mInputSessionActive;
    private boolean mHardwareCandidatesShown;
    // 主动收起后不因迟到的状态通知重新弹出工具栏。
    private boolean mHardwareBarDismissed;
    private boolean mSoftWindowActive;
    static final String PREF_HARDWARE_SOFT_KEYBOARD = "hardware_show_soft_keyboard";
    private int mObservedKeyboardId = -1;
    private boolean mPhysicalKeyboardKnown;
    private boolean mPhysicalKeyboardPresent;
    private InputManager mInputManager;
    private final InputManager.InputDeviceListener mKeyboardDevices = new InputManager.InputDeviceListener() {
        @Override public void onInputDeviceAdded(int id) { onKeyboardDevicesChanged(); }
        @Override public void onInputDeviceChanged(int id) { onKeyboardDevicesChanged(); }
        @Override public void onInputDeviceRemoved(int id) {
            if (mObservedKeyboardId == id) mObservedKeyboardId = -1;
            onKeyboardDevicesChanged();
        }
    };
    private final Runnable mHardwareCandidatesRunnable = this::refreshHardwareCandidates;
    // 实体按键的释放事件独立于虚拟按键的 keyUpNeeded，避免混用时相互覆盖。
    private final HashMap<Long, Integer> mHardwareReleaseKeys = new HashMap<>();
    private final HashSet<Long> mConsumedHardwareKeys = new HashSet<>();
    private int orientation;
    private int uiMode;
    private Configuration mLastConfiguration;
    private String mLastInputClass;
    private Globals globals;
    private Cloud mCloudClient;
    private CloudInputController mCloudInput;
    private CloudInputSnapshot mCloudSnapshot;
    private AiCloudInput mAiCloudClient;
    private CloudInputController mAiCloudInput;
    private CloudInputSnapshot mAiCloudSnapshot;
    private String mAiCloudBackend = "";
    private List<String> mAiCloudWords = java.util.Collections.emptyList();
    private final Runnable mRefreshCloud = this::refreshCloudInput;
    private Speech mSpeech;
    private boolean mShowComposingText;
    private int mCurrSelEnd;
    private int mCurrSelStart;
    private int previousIdx;
    private int nextIdx;
    private RectF mPopupRectF=new RectF();

    // 3. 静态访问器与生命周期
    public static TrimeService getInstance() {
        return sInstance;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        CandidatesManager.initStroke(this);
        sInstance = this;
        mLastConfiguration=new Configuration(getResources().getConfiguration());
        orientation=mLastConfiguration.orientation;uiMode=mLastConfiguration.uiMode;
        ThemeManager.loadTheme(Config.getTheme());
        mRootInputView = new RootInputView(this);
        mInputManager = (InputManager) getSystemService(INPUT_SERVICE);
        if (mInputManager != null) mInputManager.registerInputDeviceListener(mKeyboardDevices, mHandler);
        LuaUtil.rmDir(new File(Config.getDataDir()), "LOCK");
        mRime = new Rime(() -> {
            // 此回调在 rime-main 上执行。恢复方案必须在 READY 发布前完成，不能再 post 到主线程。
            if (!isActive()) return;
            String id = Function.getPref(TrimeService.this).getString("select_schema_id", "");
            if (!TextUtils.isEmpty(id)) Rime.selectRimeSchema(id);
        });
        Rime.registerRimeMessageHandler(mMessageHandler);
        mRime.startup();
        mCloudClient = new Cloud();
        CloudInputController.Scheduler cloudScheduler = new CloudInputController.Scheduler() {
            @Override public CloudInputController.Cancel later(Runnable work, long delay) {
                mHandler.postDelayed(work, delay); return () -> mHandler.removeCallbacks(work);
            }
            @Override public long now() { return SystemClock.elapsedRealtime(); }
        };
        mCloudInput = new CloudInputController(cloudScheduler, mCloudClient::request, this::displayCloudCandidates);
        mAiCloudClient = new AiCloudInput();
        mAiCloudInput = new CloudInputController(cloudScheduler, mAiCloudClient::request, this::displayAiCloudCandidates,
                text -> text == null ? "" : text, 800);
        registerClipEvents();
        //String id = Function.getPref(this).getString("select_schema_id", "");
        //if(!TextUtils.isEmpty(id))
        //    mRootInputView.setSchema(id);

        ViewCompat.addAccessibilityAction(mRootInputView, "nextCandidate", new AccessibilityViewCommand() {
            @Override
            public boolean perform(@NonNull View view, @Nullable CommandArguments arguments) {
                if (!isComposing())
                    return false;
                mRootInputView.nextCandidate();
                return true;
            }
        });
        ViewCompat.addAccessibilityAction(mRootInputView, "prevCandidate", new AccessibilityViewCommand() {
            @Override
            public boolean perform(@NonNull View view, @Nullable CommandArguments arguments) {
                if (!isComposing())
                    return false;
                mRootInputView.prevCandidate();
                return true;
            }
        });
        ViewCompat.addAccessibilityAction(mRootInputView, "selectCandidate", new AccessibilityViewCommand() {
            @Override
            public boolean perform(@NonNull View view, @Nullable CommandArguments arguments) {
                if (!isComposing())
                    return false;
                selectCandidate(Rime.getHighlightRimeCandidate());
                return true;
            }
        });
        ViewCompat.addAccessibilityAction(mRootInputView, "delete", new AccessibilityViewCommand() {
            @Override
            public boolean perform(@NonNull View view, @Nullable CommandArguments arguments) {
                if (!isComposing())
                    return false;
                onKey(KeyEvent.KEYCODE_DEL, 0);
                return true;
            }
        });
    }

    private boolean isActive() {
        return !mDestroyed && sInstance == this;
    }

    @Override
    public void onDestroy() {
        // 先阻止新回调，再清理两套 Handler；已取出的回调也会检查实例归属。
        mDestroyed = true;
        if (mRime != null) mRime.setEditorLearningDisabled(true);
        if (mCloudInput != null) mCloudInput.dispose();
        if (mCloudClient != null) mCloudClient.close();
        if (mAiCloudInput != null) mAiCloudInput.dispose();
        if (mAiCloudClient != null) mAiCloudClient.close();
        if (mInputManager != null) mInputManager.unregisterInputDeviceListener(mKeyboardDevices);
        Rime.unregisterRimeMessageHandler(mMessageHandler);
        if (mRootInputView != null) mRootInputView.dispose();
        mHandler.removeCallbacksAndMessages(null);
        mKeyboardSettings.shutdownNow();
        unregisterClipEvents();
        if (sInstance == this) sInstance = null;
        try {
            if (mRime != null) mRime.finalize();
            ThemeManager.callFunction("onDestroy");
        } finally {
            super.onDestroy();
        }
    }

    @Override
    public void onWindowShown() {
        super.onWindowShown();
        if (!isActive()) return;
        syncSoftInputHost();
        if (!isSoftInputAreaVisible()) {
            mRootInputView.updateNavigationBar(false);
            if (mHardwareCandidatesShown) attachInputRoot(mHardwareCandidatesHost, true);
            return;
        }
        showSoftInputRoot();
        if (mSoftWindowActive) return;
        mSoftWindowActive = true;
        showToolbarView(!Rime.isComposing() && !Rime.hasMenu());
        showClipboardView(false);
        showSymbolsView(false);
        showExtractedCandidatesView(false);
        showCustomView(null);
        String soft_cursor_key = "soft_cursor";
        Rime.setRimeOption(soft_cursor_key, true); //軟光標
        ThemeManager.callFunction("onWindowShown");
        if (mSpeech == null) mSpeech = new Speech(this);
    }

    @Override
    public void onFinishInput() {
        if(mRootInputView!=null)mRootInputView.hideAiHandwritingView();
        mInputSessionActive = false;
        if (mRime != null) mRime.setEditorLearningDisabled(true);
        if (mRime != null) mRime.setCloudHistoryPrivate(true);
        clearCloudInput();
        mHardwareInput = false;
        mHardwareBarDismissed = false;
        mHardwareReleaseKeys.clear();
        mConsumedHardwareKeys.clear();
        mHandler.removeCallbacks(mHardwareCandidatesRunnable);
        if (!isActive()) {
            super.onFinishInput();
            return;
        }
        requestCursorUpdates(0);
        Log.w(TAG, "onFinishInput: " + Rime.isComposing());
        clearInputComposition();
        mRootInputView.clearHardwarePreedit();
        scheduleHardwareCandidates();
        super.onFinishInput();
        ThemeManager.callFunction("onFinishInput");

    }

    @Override
    public void onWindowHidden() {
        clearCloudInput();
        if(mRootInputView!=null){mRootInputView.hideMenu();mRootInputView.hideAiHandwritingView();}
        mHardwareInput = false;
        boolean hadHardwareCandidates = mHardwareCandidatesShown;
        mHardwareCandidatesShown = false;
        if (hadHardwareCandidates && mInputSessionActive) mHardwareBarDismissed = true;
        mHandler.removeCallbacks(mHardwareCandidatesRunnable);
        if (!isActive()) {
            super.onWindowHidden();
            return;
        }
        mRootInputView.updateNavigationBar(false);
        requestCursorUpdates(0);
        Log.w(TAG, "onWindowHidden: " + Rime.isComposing());
        // 系统可能先隐藏软键盘窗口，再显示实体键盘候选容器。
        boolean switchingToHardware = mInputSessionActive && mSoftWindowActive
                && !hadHardwareCandidates && suppressSoftKeyboard() && !mHardwareBarDismissed;
        if (switchingToHardware) scheduleHardwareCandidates();
        else {
            clearInputComposition();
            mRootInputView.clearHardwarePreedit();
        }
        if (hadHardwareCandidates) {
            // 某些系统只隐藏窗口，未清除候选容器的可见性。延后清理，避免递归隐藏窗口。
            mHandler.post(() -> {
                if (isActive() && !mHardwareCandidatesShown) setCandidatesViewShown(false);
            });
        }
        super.onWindowHidden();
        if (mSoftWindowActive) ThemeManager.callFunction("onWindowHidden");
        mSoftWindowActive = false;
        if (mSpeech != null)
            mSpeech.destroy();
        mSpeech = null;
    }

    private void clearInputComposition() {
        if (mRime == null || !mRime.isReady()) return;
        if (isRimeSwitcherMenu()) {
            // ClearComposition 只清除组字，退出 Switcher 应发送 Escape。
            onRimeKey(Event.getRimeEvent(KeyEvent.KEYCODE_ESCAPE, 0), false);
        } else if (Rime.isComposing()) {
            if (!mRootInputView.isCandidatesOnly()) onKey(KeyEvent.KEYCODE_ESCAPE, 0);
            mRime.clearComposition();
        }
    }

    private boolean hasPhysicalKeyboard() {
        // 不在每次候选更新时重新枚举输入设备；热插拔、配置变化及首次实体按键会使缓存失效。
        if (!mPhysicalKeyboardKnown) {
            mPhysicalKeyboardPresent = detectPhysicalKeyboard();
            mPhysicalKeyboardKnown = true;
        }
        return mPhysicalKeyboardPresent;
    }

    /** Configuration 和输入设备相互补充，兼容厂商未正确上报实体键盘的情况。 */
    private boolean detectPhysicalKeyboard() {
        Configuration config = getResources().getConfiguration();
        if (config.keyboard == Configuration.KEYBOARD_QWERTY
                && config.hardKeyboardHidden != Configuration.HARDKEYBOARDHIDDEN_YES) return true;
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice device = InputDevice.getDevice(id);
            if (!isKeyboardDevice(device)) continue;
            if (id == mObservedKeyboardId) return true;
            boolean external = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && device.isExternal();
            boolean alphabetic = device.getKeyboardType() == InputDevice.KEYBOARD_TYPE_ALPHABETIC;
            // 部分蓝牙键盘被报告为非字母键盘，但确实包含字母按键。
            if (!alphabetic && external) {
                boolean[] letters = device.hasKeys(KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_Z);
                alphabetic = letters.length == 2 && letters[0] && letters[1];
            }
            if (alphabetic && (external || config.hardKeyboardHidden != Configuration.HARDKEYBOARDHIDDEN_YES
                    || (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && config.keyboard != Configuration.KEYBOARD_QWERTY))) return true;
        }
        return false;
    }

    private boolean isKeyboardDevice(InputDevice device) {
        return device != null && !device.isVirtual()
                && (device.getSources() & InputDevice.SOURCE_KEYBOARD) == InputDevice.SOURCE_KEYBOARD
                && (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1 || device.isEnabled());
    }

    private boolean suppressSoftKeyboard() {
        // 厂商系统可能默认开启或错误返回 show_ime_with_hard_keyboard。
        // 使用输入法自己的显式选项，默认连接实体键盘时只显示候选。
        return !Function.loadBoolean(this, PREF_HARDWARE_SOFT_KEYBOARD, false) && hasPhysicalKeyboard();
    }

    @Override
    public boolean onEvaluateInputViewShown() {
        boolean systemShown = super.onEvaluateInputViewShown();
        if (!hasPhysicalKeyboard()) return systemShown;
        return Function.loadBoolean(this, PREF_HARDWARE_SOFT_KEYBOARD, false);
    }

    @Override
    public boolean onShowInputRequested(int flags, boolean configChange) {
        boolean requested = super.onShowInputRequested(flags, configChange);
        if (!suppressSoftKeyboard()) return requested;
        // 实体键盘下拒绝软键盘请求，但仍响应编辑框的显示请求。
        if (!configChange) mHardwareBarDismissed = false;
        scheduleHardwareCandidates();
        return false;
    }

    private void syncSoftInputHost() {
        if (mSoftInputHost != null) {
            int visibility = suppressSoftKeyboard() ? View.GONE : View.VISIBLE;
            if (mSoftInputHost.getVisibility() != visibility) mSoftInputHost.setVisibility(visibility);
        }
    }

    private void onKeyboardDevicesChanged() {
        mPhysicalKeyboardKnown = false;
        if (isActive()) {
            mHardwareBarDismissed = false;
            updateInputViewShown();
        }
    }

    /** 首页显式切换混合输入模式，不修改 Android 的全局设置。 */
    void refreshHardwareKeyboardMode() {
        if (isActive()) {
            mHardwareBarDismissed = false;
            updateInputViewShown();
        }
    }

    private void observeHardwareKeyboard(KeyEvent event) {
        int code = event.getKeyCode();
        InputDevice device = event.getDevice();
        if (!isKeyboardDevice(device) || code < KeyEvent.KEYCODE_A || code > KeyEvent.KEYCODE_Z
                || !event.isFromSource(InputDevice.SOURCE_KEYBOARD)) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !device.isExternal()
                && device.getKeyboardType() != InputDevice.KEYBOARD_TYPE_ALPHABETIC) return;
        if (mObservedKeyboardId != event.getDeviceId()) {
            mObservedKeyboardId = event.getDeviceId();
            mPhysicalKeyboardKnown = false;
            // 首个真实字母键补足设备识别，先更新显示再交给 Rime 组字。
            updateInputViewShown();
        }
    }

    @Override
    public View onCreateCandidatesView() {
        mHardwareCandidatesHost = createInputHost();
        return mHardwareCandidatesHost;
    }

    @Override
    public View onCreateInputView() {
        mSoftInputHost = createInputHost();
        syncSoftInputHost();
        // 创建容器不代表软键盘已显示；由 onStartInputView/onWindowShown
        // 或 updateInputViewShown 的刷新任务确认可见后再移动共用 RootInputView。
        return mSoftInputHost;
    }

    private FrameLayout createInputHost() {
        FrameLayout host = new FrameLayout(this);
        host.setClipChildren(false);
        host.setClipToPadding(false);
        return host;
    }

    private void attachInputRoot(FrameLayout host, boolean candidatesOnly) {
        if (!isActive() || host == null || mRootInputView == null) return;
        mRootInputView.setCandidatesOnly(candidatesOnly);
        if (mRootInputView.getParent() == host) {
            ViewGroup.LayoutParams lp=mRootInputView.getLayoutParams();
            int height=candidatesOnly?getHeight():ViewGroup.LayoutParams.MATCH_PARENT;
            if(lp.width!=ViewGroup.LayoutParams.MATCH_PARENT||lp.height!=height){lp.width=ViewGroup.LayoutParams.MATCH_PARENT;lp.height=height;mRootInputView.setLayoutParams(lp);}
            return;
        }
        ViewParent old = mRootInputView.getParent();
        if (old instanceof ViewGroup) ((ViewGroup) old).removeView(mRootInputView);
        // 原输入法使用全窗口绘制 Composition；候选模式也需要这块空间。
        host.addView(mRootInputView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                candidatesOnly ? getHeight() : ViewGroup.LayoutParams.MATCH_PARENT, Gravity.BOTTOM));
        mRootInputView.requestApplyInsets();
    }

    private boolean isSoftInputAreaVisible() {
        // isInputViewShown() 在部分系统版本中表示整个 IME 窗口，候选窗口也会返回 true。
        View frame = getWindow().findViewById(android.R.id.inputArea);
        return !suppressSoftKeyboard() && isShowInputRequested() && frame != null
                && frame.getVisibility() == View.VISIBLE && mSoftInputHost != null
                && mSoftInputHost.getVisibility() == View.VISIBLE;
    }

    private void showSoftInputRoot() {
        attachInputRoot(mSoftInputHost, false);
        if (mRootInputView != null) mRootInputView.updateNavigationBar(true);
        if (mHardwareCandidatesShown) {
            mHardwareCandidatesShown = false;
            setCandidatesViewShown(false);
        }
    }

    private void scheduleHardwareCandidates() {
        // Native 回调可能来自 rime-main；不能在回调中操作窗口或等待 JNI。
        if (!isActive()) return;
        mHandler.removeCallbacks(mHardwareCandidatesRunnable);
        mHandler.post(mHardwareCandidatesRunnable);
    }

    private void refreshHardwareCandidates() {
        if (!isActive() || mRootInputView == null) return;
        syncSoftInputHost();
        if (isSoftInputAreaVisible() && isInputViewShown()) {
            showSoftInputRoot();
            return;
        }
        mRootInputView.updateNavigationBar(false);
        // 有实体键盘且编辑目标可组字时，空闲也保留工具栏。
        // 设备识别失败时，仍允许已收到实体按键的组字过程显示候选。
        boolean composing = mComposing || Rime.hasMenu();
        boolean show = mInputSessionActive && !mHardwareBarDismissed && canCompose
                && mRime != null && mRime.isReady()
                && (hasPhysicalKeyboard() || (mHardwareInput && composing));
        if (show != mHardwareCandidatesShown) {
            mHardwareCandidatesShown = show;
            // 由系统控制候选窗口的显示和隐藏，不调用 showSoftInput。
            setCandidatesViewShown(show);
        }
        if (show) {
            attachInputRoot(mHardwareCandidatesHost, true);
            showToolbarView(!composing);
        }
    }

    @Override
    public void updateInputViewShown() {
        super.updateInputViewShown();
        syncSoftInputHost();
        if (mRootInputView != null && isActive()) scheduleHardwareCandidates();
    }

    @Override
    public void onStartCandidatesView(EditorInfo info, boolean restarting) {
        super.onStartCandidatesView(info, restarting);
        if (!isActive() || !mHardwareCandidatesShown || isSoftInputAreaVisible()) return;
        attachInputRoot(mHardwareCandidatesHost, true);
        requestCursorUpdates(InputConnection.CURSOR_UPDATE_MONITOR | InputConnection.CURSOR_UPDATE_IMMEDIATE);
    }

    @Override
    public void onFinishCandidatesView(boolean finishingInput) {
        // 同一输入目标切换到虚拟键盘时，不提前提交仍在组字的 inline preedit。
        if (finishingInput || (!Rime.isComposing() && !Rime.hasMenu()))
            super.onFinishCandidatesView(finishingInput);
        if (finishingInput) requestCursorUpdates(0);
    }

    private void requestCursorUpdates(int mode) {
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) ic.requestCursorUpdates(mode);
    }

    @Override
    public void onConfigureWindow(Window win, boolean isFullscreen, boolean isCandidatesOnly) {
        super.onConfigureWindow(win, isFullscreen, isCandidatesOnly);
        win.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        win.setFormat(PixelFormat.RGBA_8888);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        mPhysicalKeyboardKnown = false;
        Configuration previous=mLastConfiguration;
        boolean sizeChanged=previous==null||previous.screenWidthDp!=newConfig.screenWidthDp
                ||previous.screenHeightDp!=newConfig.screenHeightDp||previous.densityDpi!=newConfig.densityDpi
                ||Float.compare(previous.fontScale,newConfig.fontScale)!=0;
        boolean orientationChanged = orientation != newConfig.orientation;
        boolean appearanceChanged = orientationChanged || uiMode != newConfig.uiMode;
        mLastConfiguration=new Configuration(newConfig);
        orientation = newConfig.orientation;
        uiMode = newConfig.uiMode;
        if (orientationChanged) {
            // Clear composing text and candidates for orientation change.
            escape();
        }
        // The framework can synchronously call onStartInput/onStartInputView
        // from super. Those callbacks must already see the new theme, inline
        // preedit mode and keyboard, rather than the previous orientation's.
        if (appearanceChanged||sizeChanged) reloadTheme();
        if(mRootInputView!=null)mRootInputView.resetCursorAnchor();
        super.onConfigurationChanged(newConfig);
        updateInputHostSize(mSoftInputHost);
        if(mRootInputView!=null){
            if(mRootInputView.getParent()==mHardwareCandidatesHost)attachInputRoot(mHardwareCandidatesHost,true);
            mRootInputView.requestLayout();mRootInputView.requestApplyInsets();
        }
        ThemeManager.callFunction("onConfigurationChanged", newConfig);
        updateInputViewShown();
    }

    public boolean isLandscape() {
        return orientation == Configuration.ORIENTATION_LANDSCAPE;
    }


    @Override
    public void setInputView(View view) {
        ViewParent parent = view.getParent();
        if (parent != null && parent instanceof ViewGroup) {
            ((ViewGroup) parent).removeView(view);
        }
        //FrameLayout fr = new FrameLayout(this);
        //fr.addView(view, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.BOTTOM));
        super.setInputView(view);
        FrameLayout mInputFrame = getWindow().findViewById(android.R.id.inputArea);
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) view.getLayoutParams();
        lp.height = getHeight();
        lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
        lp.gravity = Gravity.BOTTOM;
        view.setLayoutParams(lp);
        mInputFrame.updateViewLayout(view, lp);
    }

    private void updateInputHostSize(View host){
        if(host==null||host.getLayoutParams()==null)return;
        ViewGroup.LayoutParams lp=host.getLayoutParams();
        int height=getHeight();
        if(lp.width!=ViewGroup.LayoutParams.MATCH_PARENT||lp.height!=height){
            lp.width=ViewGroup.LayoutParams.MATCH_PARENT;lp.height=height;host.setLayoutParams(lp);
        }
    }

    @Override
    public void onComputeInsets(InputMethodService.Insets outInsets) {
        super.onComputeInsets(outInsets);
        if (mRootInputView == null || !isActive()) return;
        // 部分系统仍保留软键盘窗口，隐藏的键盘不能占据应用触摸区域。
        if (mRootInputView.isCandidatesOnly() || suppressSoftKeyboard()) {
            computeHardwareCandidateInsets(outInsets);
            return;
        }
        outInsets.contentTopInsets = outInsets.visibleTopInsets;
        View mRoot = mRootInputView.getRoot();
        if (mRoot == null) return;
        int[] lc = getLocationInWindow(mRoot);
        outInsets.touchableRegion.setEmpty();
        if (Config.isFloatMode()) {
            outInsets.contentTopInsets = getHeight();
            outInsets.visibleTopInsets = getHeight();
            outInsets.touchableRegion.set(lc[0], lc[1], lc[0] + mRoot.getWidth(), lc[1] + mRoot.getHeight());
            View mPreedit = mRootInputView.getPreedit();
            if (mPreedit.getVisibility() == View.VISIBLE) {
                int[] plc = getLocationInWindow(mPreedit);
                outInsets.touchableRegion.union(new Rect(plc[0], plc[1], plc[0] + mPreedit.getWidth(), plc[1] + mPreedit.getHeight()));
            }
            View mCloud = mRootInputView.getCloud();
            if (mCloud.getVisibility() == View.VISIBLE) {
                int[] plc = getLocationInWindow(mCloud);
                outInsets.touchableRegion.union(new Rect(plc[0], plc[1], plc[0] + mPreedit.getWidth(), plc[1] + mPreedit.getHeight()));
            }
        } else {
            outInsets.contentTopInsets = lc[1];
            outInsets.visibleTopInsets = lc[1];
            outInsets.touchableRegion.set(0, lc[1], mRoot.getWidth(), lc[1] + mRoot.getHeight());
            View mPreedit = mRootInputView.getPreedit();
            if (mPreedit.getVisibility() == View.VISIBLE) {
                int[] plc = getLocationInWindow(mPreedit);
                outInsets.touchableRegion.union(new Rect(plc[0], plc[1], plc[0] + mPreedit.getWidth(), plc[1] + mPreedit.getHeight()));
            }
            View mCloud = mRootInputView.getCloud();
            if (mCloud.getVisibility() == View.VISIBLE) {
                int[] plc = getLocationInWindow(mCloud);
                outInsets.touchableRegion.union(new Rect(plc[0], plc[1], plc[0] + mPreedit.getWidth(), plc[1] + mPreedit.getHeight()));
            }
        }
        outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_REGION;
        addTouchableView(outInsets, mRootInputView.getOnlineCandidates());
    }

    /** 候选窗口不压缩应用高度，也不能让全屏透明区域吞掉应用的点击。 */
    private void computeHardwareCandidateInsets(Insets outInsets) {
        View decor = getWindow().getWindow().getDecorView();
        int height = decor.getHeight() > 0 ? decor.getHeight() : getHeight();
        boolean candidatesOnly = mRootInputView.isCandidatesOnly();
        View bar = candidatesOnly ? mRootInputView.getRoot() : null;
        outInsets.contentTopInsets = height;
        outInsets.visibleTopInsets = bar != null && bar.isShown()
                ? Math.max(0, Math.min(height, getLocationInWindow(bar)[1])) : height;
        outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_REGION;
        outInsets.touchableRegion.setEmpty();
        if (candidatesOnly) {
            addTouchableView(outInsets, bar);
            addTouchableView(outInsets, mRootInputView.getPreedit());
            addTouchableView(outInsets, mRootInputView.getCloud());
            addTouchableView(outInsets, mRootInputView.getOnlineCandidates());
        }
        if (decor.getWidth() > 0)
            outInsets.touchableRegion.op(new Rect(0, 0, decor.getWidth(), height), android.graphics.Region.Op.INTERSECT);
    }

    private void addTouchableView(Insets insets, View view) {
        if (view == null || !view.isShown() || view.getWidth() <= 0 || view.getHeight() <= 0) return;
        int[] loc = getLocationInWindow(view);
        insets.touchableRegion.union(new Rect(loc[0], loc[1], loc[0] + view.getWidth(), loc[1] + view.getHeight()));
    }

    @Override
    public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        if (!isActive()) return;
        syncSoftInputHost();
        if (isSoftInputAreaVisible()) showSoftInputRoot();
        else scheduleHardwareCandidates();
        requestCursorUpdates(InputConnection.CURSOR_UPDATE_MONITOR | InputConnection.CURSOR_UPDATE_IMMEDIATE);
    }

    @Override
    public void onFinishInputView(boolean finishingInput) {
        // 切换显示模式时，同一输入框仍使用同一个 Rime composition。
        if (finishingInput || (!mHardwareInput && !suppressSoftKeyboard())
                || (!Rime.isComposing() && !Rime.hasMenu()))
            super.onFinishInputView(finishingInput);
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) {
            // 退出时显式关闭监听，防止内存泄漏或状态错乱
            ic.requestCursorUpdates(0);
        }
    }

    @Override
    public void onStartInput(EditorInfo attribute, boolean restarting) {
        if(mRootInputView!=null)mRootInputView.hideAiHandwritingView();
        if(!restarting&&mRootInputView!=null)mRootInputView.hideMenu();
        mPhysicalKeyboardKnown = false;
        // Function.printStackTrace("onStartInput");
        //if (BuildConfig.DEBUG)
            android.util.Log.w(TAG, "onStartInput: " + attribute + ":" + restarting);
        super.onStartInput(attribute, restarting);
        if (!isActive()) return;
        if (mRime != null) mRime.setEditorLearningDisabled(
                attribute == null || InputPrivacy.disablesLearning(attribute.inputType, attribute.imeOptions));
        clearCloudInput();
        if (!restarting) {
            mHardwareBarDismissed = false;
            mHardwareInput = false;
            mHardwareReleaseKeys.clear();
            mConsumedHardwareKeys.clear();
            mRootInputView.clearHardwarePreedit();
            mRootInputView.resetCursorAnchor();
        }
        mInputSessionActive = true;
        mShowComposingText = ThemeManager.getStyle().getStyle("composition", ThemeManager.getStyle().getStyle("preedit")).getBoolean("show", true);
        inlinePreedit = ThemeManager.getInlinePreedit();
        // 获取 imeOptions 整数值
        int imeOptions = attribute.imeOptions;
        if ((imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) == 0) {
            // 提取主要的回车动作ID
            // imeOptions & EditorInfo.IME_MASK_ACTION 会得到回车键的实际动作ID
            int actionId = imeOptions & EditorInfo.IME_MASK_ACTION;
            // 根据动作类型来更改你输入法界面的回车键显示
            if (!TextUtils.isEmpty(attribute.actionLabel)) {
                mActionLabel = attribute.actionLabel.toString();
            } else {
                switch (actionId) {
                    case EditorInfo.IME_ACTION_SEARCH:
                        // 将回车键显示为“搜索”图标或文字
                        mActionLabel = ThemeManager.getActionLabel("search", "搜索");
                        break;
                    case EditorInfo.IME_ACTION_SEND:
                        // 将回车键显示为“发送”
                        mActionLabel = ThemeManager.getActionLabel("send", "发送");
                        break;
                    case EditorInfo.IME_ACTION_NEXT:
                        // 将回车键显示为“发送”
                        mActionLabel = ThemeManager.getActionLabel("next", "下一个");
                        break;
                    case EditorInfo.IME_ACTION_PREVIOUS:
                        // 将回车键显示为“发送”
                        mActionLabel = ThemeManager.getActionLabel("previous", "上一个");
                        break;
                    case EditorInfo.IME_ACTION_GO:
                        // 将回车键显示为“发送”
                        mActionLabel = ThemeManager.getActionLabel("go", "前往");
                        break;
                    case EditorInfo.IME_ACTION_DONE:
                        // 将回车键显示为“发送”
                        mActionLabel = ThemeManager.getActionLabel("done", "完成");
                        break;
                    default:
                        // 默认回车键
                        mActionLabel = ThemeManager.getActionLabel("none", "Enter");
                        break;
                }
            }
        }
        canCompose = false;
        enterAsLineBreak = false;
        mTempAsciiMode = false;
        int inputType = attribute.inputType;
        int inputClass = inputType & InputType.TYPE_MASK_CLASS;
        int variation = inputType & InputType.TYPE_MASK_VARIATION;
        String keyboard = null;
        switch (inputClass) {
            case InputType.TYPE_CLASS_NUMBER:
            case InputType.TYPE_CLASS_PHONE:
            case InputType.TYPE_CLASS_DATETIME:
                mTempAsciiMode = true;
                keyboard = "number";
                break;
            case InputType.TYPE_CLASS_TEXT:
                if (variation == InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE) {
                    // Make enter-key as line-breaks for messaging.
                    enterAsLineBreak = true;
                }
                if (variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
                        || variation == InputType.TYPE_TEXT_VARIATION_PASSWORD
                        || variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                        || variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS
                        || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD) {
                    mTempAsciiMode = true;
                    keyboard = "ascii";
                    inputClass = 0;
                } else {
                    canCompose = true;
                    keyboard = Rime.getCurrentRimeSchema();//"default";
                }
                break;
            default: //0
                canCompose = (inputType > 0); //0x80000 FX重命名文本框
                //if (canCompose) break;
                //if (restarting)
                keyboard = Rime.getCurrentRimeSchema();
                break;
        }
        //Rime.get();
        if (reset_ascii_mode) mAsciiMode = false;
        // Select a keyboard based on the input type of the editing field.
        //mKeyboardSwitch.init(getMaxWidth()); //橫豎屏切換時重置鍵盤
        //if (BuildConfig.DEBUG)
        android.util.Log.w(TAG, "onStartInput: " + keyboard);
        keyboard = getInitialKeyboard();
        if (!TextUtils.isEmpty(keyboard))
            setKeyboard(keyboard);
        else
            updateRimeOption();
        mLastInputClass = keyboard;
        // canCompose 只描述编辑框类型，引擎就绪和当前方案在实体按键到达时检查。
        ThemeManager.callFunction("onStartInput", attribute, restarting);
        if (mRime != null) mRime.setCloudHistoryPrivate(!cloudEditorAllowed());
        scheduleHardwareCandidates();
    }

    public void sendEvent(String s) {
        onEvent(new Event(s));
    }

    public void sendEvent(LuaValue s) {
        onEvent(new Event(s));
    }

    // 5. 事件处理逻辑 (Event & Key Handling)
    public void onEvent(Event event) {
        // Virtual theme menu entries bypass Rime's configurable switcher hotkeys.
        if(event.getCode()==KeyEvent.KEYCODE_MENU||event.getCode()==KeyEvent.KEYCODE_F4
                ||event.getCode()==KeyEvent.KEYCODE_GRAVE&&event.getMask()==KeyEvent.META_CTRL_ON){
            showMenu();return;
        }
        if (BuildConfig.DEBUG) android.util.Log.w(TAG, "onEvent: " + event);
        if (BuildConfig.DEBUG) android.util.Log.w(TAG, "onEvent:1 " + event.getCode());
        if (BuildConfig.DEBUG) android.util.Log.w(TAG, "onEvent:2 " + event.getMask());
        String c = event.getCommit();
        if (BuildConfig.DEBUG) android.util.Log.w(TAG, "onEvent:3 " + c);
        if (!TextUtils.isEmpty(c)) {
            commitTextAndClearComposition(c);
            return;
        }

        String s = event.getText();
        if (BuildConfig.DEBUG) android.util.Log.w(TAG, "onEvent:4 " + s);
        if (!TextUtils.isEmpty(s)) {
            onText(s);
        } else if (event.getCode() > 0) {
            int code = event.getCode();
            switch (code) {
                case KeyEvent.KEYCODE_SWITCH_CHARSET:
                    if (Config.isKeyboardEffectToggle(event.getToggle())) {
                        Config.setKeyboardEffectEnabled(event.getToggle(),!Config.isKeyboardEffectEnabled(event.getToggle()));
                        refreshKeyboardEffects();
                        return;
                    }
                    if (Config.CLOUD_INPUT_OPTION.equals(event.getToggle())) {
                        setCloudInputEnabled(!Config.isCloudInput());
                        break;
                    }
                    if (Config.AI_CLOUD_INPUT_OPTION.equals(event.getToggle())) {
                        setAiCloudInputEnabled(!Config.isAiCloudInput());
                        break;
                    }
                    if (Config.CLOUD_HISTORY_OPTION.equals(event.getToggle())) {
                        setCloudHistoryEnabled(!Config.isCloudHistory());
                        break;
                    }
                    commitText();
                    mRime.toggleRuntimeOption(event.getToggle());
                    break;
                case KeyEvent.KEYCODE_EISU:
                    setKeyboard(event.getSelect());
                    break;
                case KeyEvent.KEYCODE_LANGUAGE_SWITCH:
                    IBinder imeToken = getToken();
                    InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                    if (event.getSelect().contentEquals(".next")) {
                        imm.switchToNextInputMethod(imeToken, false);
                    } else if (!TextUtils.isEmpty(event.getSelect())) {
                        imm.switchToLastInputMethod(imeToken);
                    } else {
                        ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).showInputMethodPicker();
                    }
                    break;
                case KeyEvent.KEYCODE_FUNCTION:
                    String cmd = event.getCommand();
                    String opt = event.getOption();
                    if("menu".equals(cmd)){showMenu();return;}
                    if (cmd.equals("filter")) {
                        if (opt.equals("char"))
                            CandidatesManager.toggleFilterChar();
                        else
                            CandidatesManager.filterStroke(opt, event.getLabel());
                        filterCandidate();
                    } else if (cmd.endsWith(".lua") && TextUtils.isEmpty(opt)) {
                        s = Function.handle(this, cmd, getActiveText(1), getActiveText(2), getActiveText(3), getActiveText(4));
                    } else if (cmd.equals("commit")) {
                        s = String.format(event.getOption(), getActiveText(1), getActiveText(2), getActiveText(3), getActiveText(4));
                    } else {
                        String arg = String.format(event.getOption(), getActiveText(1), getActiveText(2), getActiveText(3), getActiveText(4));
                        if ((cmd.equals("gpt") || cmd.equals("gpt2")) && (TextUtils.isEmpty(arg) || (event.getOption().contains("%") && event.getOption().equals(arg)))) {
                            Toast.makeText(this, "输入内容不能为空，请输入一些文字后重试", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        Log.w(TAG, "onEvent: " + event.getOption());
                        Log.w(TAG, "onEvent: " + arg);

                        s = Function.handle(this, event.getCommand(), arg);
                    }
                    if (s != null) commitText(s);
                    break;
                case KeyEvent.KEYCODE_VOICE_ASSIST: //語音輸入
                    // 仅工具栏模式没有经过软键盘的 onWindowShown 初始化。
                    if (mSpeech == null) mSpeech = new Speech(this);
                    mSpeech.start();
                    break;
                case KeyEvent.KEYCODE_SETTINGS:
                    switch (event.getOption()) {
                        case "cloud":
                            com.osfans.trime.cloud.CloudInputActivity.open(this);
                            break;
                        case "ai_handwriting":
                            if (mRootInputView != null) mRootInputView.showAiHandwritingView();
                            break;
                        case "keyboard_effects":
                            showKeyboardEffectsMenu();
                            break;
                        case "theme":
                            if (!TextUtils.isEmpty(event.getSelect()))
                                setTheme(event.getSelect());
                            else
                                showThemeDialog();
                            break;
                        case "color":
                            if (!TextUtils.isEmpty(event.getSelect()))
                                setStyle(event.getSelect());
                            else
                                showColorDialog();
                            break;
                        case "schema":
                            if (!TextUtils.isEmpty(event.getSelect()))
                                mRime.selectSchema(event.getSelect());
                            else
                                showSchemaDialog();
                            break;
                        case "group":
                            if (!TextUtils.isEmpty(event.getSelect())) {
                                Config.setGroup(event.getSelect());
                                restart();
                            } else {
                                showSchemaGroupDialog();
                            }
                            break;
                        case "keyboard":
                            if (!TextUtils.isEmpty(event.getSelect())) {
                                saveDefaultKeyboard(event.getSelect());
                            } else {
                                showKeyboardDialog();
                            }
                            break;
                        default:
                            Function.showPrefDialog(this);
                            break;
                    }
                    break;
                case KeyEvent.KEYCODE_PROG_RED:
                    showColorDialog();
                    break;
                case KeyEvent.KEYCODE_MENU:
                    showMenu();
                    break;
                default:
                    onKey(event.getCode(), event.getMask());
                    break;
            }
        }
    }

    public void onUp(int keyCode) {
        if (BuildConfig.DEBUG && mSpeech != null)
            android.util.Log.i(TAG, "onUp: " + keyCode + ":" + mSpeech.getState());
        if (mSpeech != null) {
            if (mSpeech.getState() == Speech.STATE_BEGIN)
                mSpeech.stop();
            else if (mSpeech.getState() == Speech.STATE_READY || mSpeech.getState() == Speech.STATE_START)
                mSpeech.cancel();
        }
    }

    public void onKey(int keyCode, int mask) {
        if (BuildConfig.DEBUG) android.util.Log.w(TAG, "onKey: " + keyCode);
        if (handleKey(keyCode, mask)) return;
        if (keyCode >= Key.getSymbolStart()) {
            keyUpNeeded = false;
            commitText(Event.getDisplayLabel(keyCode));
            return;
        }
        keyUpNeeded = false;
        sendDownUpKeyEvents(keyCode, mask);
    }

    private boolean handleKey(int keyCode, int mask) {
        return handleKey(keyCode, mask, true);
    }

    private boolean handleKey(int keyCode, int mask, boolean virtual) {
        keyUpNeeded = false;
        //if(keyCode==KeyEvent.KEYCODE_DPAD_LEFT&&mRootInputView.prevCandidate())
        //    return true;
        //if(keyCode==KeyEvent.KEYCODE_DPAD_RIGHT&&mRootInputView.nextCandidate())
        //    return true;
        if (onRimeKey(Event.getRimeEvent(keyCode, mask), virtual)) {
            keyUpNeeded = true;
        } else if (handleAction(keyCode, mask) || handleOption(keyCode) || handleEnter(keyCode) || handleBack(keyCode)) {
            // Handled
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.ICE_CREAM_SANDWICH_MR1 && Function.openCategory(this, keyCode)) {
            // Handled
        } else {
            keyUpNeeded = true;
            return false;
        }
        return true;
    }

    public void onText(CharSequence text) {
        String s = text.toString();
        if (!isAsciiPrintable(s.charAt(0))) {
            commitText();
        }
        if (s.length() == 1) {
            mRime.simulateKeySequence(s);
            return;
        }

        String t;
        Pattern p = Pattern.compile("^(\\{[^{}]+\\}).*$");
        Pattern pText = Pattern.compile("^((\\{Escape\\})?[^{}]+).*$");
        Matcher m;
        while (!s.isEmpty()) {
            m = pText.matcher(s);
            if (m.matches()) {
                t = m.group(1);
                if (!isAsciiPrintable(t.charAt(0))) {
                    commitText(t);
                } else {
                    mRime.simulateKeySequence(t);
                }
            } else {
                m = p.matcher(s);
                t = m.matches() ? m.group(1) : s.substring(0, 1);
                onEvent(new Event(t));
            }
            s = s.substring(t.length());
        }
        keyUpNeeded = false;
    }

    /**
     * 检查字符是否为 ASCII 可见字符 (码点在 32 到 126 之间)
     * 包含空格、数字、字母、标准标点符号。
     */
    public static boolean isAsciiPrintable(char ch) {
        return ch >= 32 && ch < 127;
    }

    // 6. 文本提交与 Rime 消息处理 (Text Commitment & Rime Logic)
    public void commitText(CharSequence text) {
        if (TextUtils.isEmpty(text)) return;
        lastCommittedText = text;
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) ic.commitText(text, 1);
    }

    public void commitTextAndClearComposition(CharSequence text) {
        commitText(text);
        mRime.clearComposition();
    }

    private boolean commitText() {
        if (isComposing()) {
            String text = mRime.getComposingText();
            if (!TextUtils.isEmpty(text)) {
                commitText(text);
            }
            mRime.clearComposition();
        }
        return false; // 原有逻辑返回 false
    }

    private boolean onRimeKey(int[] event) {
        return onRimeKey(event, true);
    }

    private boolean onRimeKey(int[] event, boolean virtual) {
        if (event[0] == RimeKey_VoidSymbol)
            return false;
        boolean ret = mRime.processKey(event[0], event[1], virtual);
        Log.w(TAG, "onRimeKey: " + ret);
        return ret;
    }

    /** Switcher 使用临时 .default schema；有菜单时不能当成“无方案”。 */
    public boolean isRimeSwitcherMenu() {
        if (mRime == null || !mRime.isReady() || !Rime.hasMenu()) return false;
        RimeProto.Status status = mRime.getStatusCached();
        return status != null && ".default".equals(status.getSchemaId());
    }

    private boolean canHandleHardwareKey(int keyCode) {
        if (!isActive() || !mInputSessionActive || !canCompose || mRime == null || !mRime.isReady()) return false;
        if (keyCode == KeyEvent.KEYCODE_MENU || keyCode >= Key.getSymbolStart() || Rime.isVoidKeycode(keyCode)) return false;
        RimeProto.Status status = mRime.getStatusCached();
        return status != null && !TextUtils.isEmpty(status.getSchemaId())
                && (!".default".equals(status.getSchemaId()) || Rime.hasMenu());
    }

    private static long hardwareKeyId(KeyEvent event) {
        return ((long) event.getDeviceId() << 32) | (event.getKeyCode() & 0xffffffffL);
    }

    public void onRelease(int keyCode) {
        if (BuildConfig.DEBUG) android.util.Log.i(TAG, "onRelease: " + keyCode);
        if (keyUpNeeded) {
            onRimeKey(Event.getRimeEvent(keyCode, Rime.META_RELEASE_ON));
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if(isActive()&&keyCode==KeyEvent.KEYCODE_MENU){if(event.getRepeatCount()==0)showMenu();mConsumedHardwareKeys.add(hardwareKeyId(event));return true;}
        if(isActive()&&mRootInputView!=null&&(keyCode==KeyEvent.KEYCODE_BACK||keyCode==KeyEvent.KEYCODE_ESCAPE)
                &&mRootInputView.menuBack()){mConsumedHardwareKeys.add(hardwareKeyId(event));return true;}
        if (isActive()) observeHardwareKeyboard(event);
        if (!canHandleHardwareKey(keyCode)) return super.onKeyDown(keyCode, event);
        if (keyCode != KeyEvent.KEYCODE_BACK) {
            mHardwareInput = true;
            mHardwareBarDismissed = false;
        }
        long id = hardwareKeyId(event);
        boolean handled;
        if (KeyEvent.isModifierKey(keyCode)) {
            // 修饰键只处理一次，避免原 composeEvent + onKeyEvent 重复发送。
            if (event.getRepeatCount() != 0)
                return mConsumedHardwareKeys.contains(id) || super.onKeyDown(keyCode, event);
            mHardwareReleaseKeys.put(id, keyCode);
            handled = onRimeKey(Event.getRimeEvent(keyCode, 0), false);
        } else if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER && Rime.isComposing()
                && !isRimeSwitcherMenu()) {
            selectCandidate(Rime.getHighlightRimeCandidate());
            handled = true;
        } else {
            handled = onKeyEvent(event);
        }
        if (handled && event.getRepeatCount() == 0) mConsumedHardwareKeys.add(id);
        scheduleHardwareCandidates();
        return handled || mConsumedHardwareKeys.contains(id) || super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        long id = hardwareKeyId(event);
        Integer releaseKey = mHardwareReleaseKeys.remove(id);
        boolean consumed = mConsumedHardwareKeys.remove(id);
        if (releaseKey != null && isActive() && mInputSessionActive && mRime != null && mRime.isReady()) {
            onRimeKey(Event.getRimeEvent(releaseKey, Rime.META_RELEASE_ON), false);
            scheduleHardwareCandidates();
        }
        // 若按下未被输入法消费，抬起也必须交还应用。
        return consumed || super.onKeyUp(keyCode, event);
    }

    /**
     * 處理實體鍵盤事件
     *
     * @param event {@link KeyEvent 按鍵事件}
     * @return 是否成功處理
     */
    private boolean onKeyEvent(KeyEvent event) {
        //Log.info("onKeyEvent=" + event);
        int keyCode = event.getKeyCode();

        boolean switcher = isRimeSwitcherMenu();
        if (!isComposing() && !Rime.hasMenu()) {
            if (keyCode == KeyEvent.KEYCODE_DEL
                    || keyCode == KeyEvent.KEYCODE_ENTER
                    || keyCode == KeyEvent.KEYCODE_ESCAPE
                    || keyCode == KeyEvent.KEYCODE_BACK) {
                return false;
            }
        }/* else if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (mCandidatesViewShown || mInputViewShown)
                keyCode = KeyEvent.KEYCODE_ESCAPE; //返回鍵清屏
            else
                return false;
        }*/

        if (!switcher && event.getAction() == KeyEvent.ACTION_DOWN
                && event.isCtrlPressed()
                && event.getRepeatCount() == 0
                && !KeyEvent.isModifierKey(keyCode)) {
            if (handleAction(keyCode, event.getMetaState())) return true;
        }

        int mask = event.getMetaState();
        if (switcher && event.hasNoModifiers()) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER) keyCode = KeyEvent.KEYCODE_SPACE;
            else if (keyCode == KeyEvent.KEYCODE_BACK) keyCode = KeyEvent.KEYCODE_ESCAPE;
            else if ((keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT)
                    && !Rime.getRimeOption("_linear") && !Rime.getRimeOption("_horizontal")
                    && !Rime.getRimeOption("_vertical")) {
                // librime 默认 stacked 选单用上下键移动，横向候选栏也允许左右键。
                keyCode = keyCode == KeyEvent.KEYCODE_DPAD_LEFT
                        ? KeyEvent.KEYCODE_DPAD_UP : KeyEvent.KEYCODE_DPAD_DOWN;
            }
        }
        // 导航键、空格及已经映射的菜单键直接传入 Rime，避免字符转换改变键义。
        if (keyCode == event.getKeyCode() && keyCode != KeyEvent.KEYCODE_SPACE
                && !event.isCtrlPressed() && !event.isAltPressed() && !event.isMetaPressed()) {
            int c = event.getUnicodeChar();
            int i = c > 0 && c <= Character.MAX_VALUE ? Event.getClickCode(String.valueOf((char) c)) : -1;
            if (i > 0) keyCode = i;
        }
        boolean softKeyUpNeeded = keyUpNeeded;
        try {
            // 菜单内只交给 Switcher，不回退到应用的回车、复制或隐藏窗口。
            boolean ret;
            if (switcher) {
                ret = onRimeKey(Event.getRimeEvent(keyCode, mask), false);
                keyUpNeeded = ret;
            } else {
                ret = handleKey(keyCode, mask, false);
            }
            if (keyUpNeeded && event.getRepeatCount() == 0)
                mHardwareReleaseKeys.put(hardwareKeyId(event), keyCode);
            return ret;
        } finally {
            keyUpNeeded = softKeyUpNeeded;
        }
    }


    private void handleRimeMessage(RimeMessage<?> message) {
        if (!isActive()) return;
        scheduleCloudInput();
        Log.w("rime", "handleRimeMessage:1 " + message.getClass() + ":" + message.getData());
        if (message instanceof RimeMessage.CommitTextMessage) {
            commitText(((RimeMessage.CommitTextMessage) message).data.getText());
        } else if (message instanceof RimeMessage.SchemaMessage) {
            if (mRime.isReady())
                mRootInputView.setSchema(((RimeMessage.SchemaMessage) message).getData().getId());
        } else if (message instanceof RimeMessage.CompositionMessage) {
            updateComposing(((RimeMessage.CompositionMessage) message).getData());
        } else if (message instanceof RimeMessage.CandidateMenuMessage || message instanceof RimeMessage.CandidateListMessage) {
            updateCandidate();
        } else if (message instanceof RimeMessage.OptionMessage) {
            if (!mRime.isReady()) return;
            RimeMessage.OptionMessage.Data data = ((RimeMessage.OptionMessage) message).getData();
            // Native 通知可能来自工作线程。UI 只异步处理，不能在回调里等待 Rime。
            mHandler.post(() -> {
                if (!isActive() || !mRime.isReady()) return;
                mRootInputView.refreshMenu();
                if ("ascii_mode".equals(data.getOption())) {
                    mRootInputView.setAsciiMode(Rime.getRimeOption("ascii_mode"));
                    updateRimeOption();
                } else if ("small_mode".equals(data.getOption())) {
                    mRootInputView.setSmallMode(data.isValue());
                } else if ("float_mode".equals(data.getOption())) {
                    mRootInputView.setFloatMode(data.isValue());
                } else {
                    updateRimeOption();
                }
            });
        } else if (message instanceof RimeMessage.StatusMessage) {
            RimeProto.Status status = ((RimeMessage.StatusMessage) message).getData();
            if (status != null) updateStatus(status);
        }
        // 部署/重启完成由 Rime 发布最终方案及状态，不再从主线程轮询 JNI。
    }

    private volatile boolean mComposing;
    private volatile boolean mHasMenu;
    // 1. 复用 Runnable，避免 GC 压力
    private final Runnable mStatusRunnable = new Runnable() {
        @Override
        public void run() {
            if (!isActive()) return;
            // 在执行时再次获取最新的状态，确保 UI 与数据同步
            boolean isComp = mComposing || Rime.hasMenu();
            showToolbarView(!isComp);
            mRootInputView.invalidateComposingKeys();
        }
    };

    private void updateStatus(RimeProto.Status status) {
        boolean isComposing = status.isComposing();
        boolean hasMenu = Rime.hasMenu();
        boolean changed = mComposing != isComposing || mHasMenu != hasMenu;
        // 菜单和组字是不同状态；初始化完成时也需要唤醒实体键盘工具栏。
        mComposing = isComposing;
        mHasMenu = hasMenu;
        if (mInputSessionActive) scheduleHardwareCandidates();
        if (!changed) return;

        // 4. 防抖处理：撤回旧任务，确保队列里只有一个最新的状态切换任务
        mHandler.removeCallbacks(mStatusRunnable);

        // 5. 延迟/异步执行
        // 如果对实时性要求极高，用 post；如果怕连续抖动，用 postDelayed(mStatusRunnable, 10)
        mHandler.post(mStatusRunnable);
    }

    private void updateComposing(RimeProto.Context.Composition data) {
        if (mShowComposingText)
            setComposingText(data.getPreedit());

        if (inlinePreedit != InlineModeType.INLINE_NONE) {
            mHandler.post(new Runnable() {
                @Override
                public void run() {
                    if (!isActive()) return;
                    String s = null;
                    switch (inlinePreedit) {
                        case INLINE_PREVIEW:
                            s = data.getCommitTextPreview();
                            break;
                        case INLINE_COMPOSITION:
                            s = data.getPreedit();
                            break;
                        case INLINE_INPUT:
                            s = Rime.getRimeRawInput();
                            break;
                    }
                    if (s == null) s = "";
                    InputConnection ic = getCurrentInputConnection();
                    if (ic != null) {
                        CharSequence cs = ic.getSelectedText(0);
                        if (cs == null || !TextUtils.isEmpty(s)) ic.setComposingText(s, 1);
                    }
                }
            });
        }
    }


    public void updateComposing(String type) {
        String s = null;
        switch (type) {
            case "preview":
                s = mRime.getComposingText();
                break;
            case "composition":
                s = mRime.getCompositionCached().getPreedit();
                break;
            case "input":
                s = Rime.getRimeRawInput();
                break;
            default:
                return;
        }
        if (s == null) s = "";
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) {
            CharSequence cs = ic.getSelectedText(0);
            if (cs == null || !TextUtils.isEmpty(s)) ic.setComposingText(s, 1);
        }
    }

    public void updateComposing() {
        if (inlinePreedit != InlineModeType.INLINE_NONE) {
            mHandler.post(new Runnable() {
                @Override
                public void run() {
                    if (!isActive()) return;
                    String s = null;
                    switch (inlinePreedit) {
                        case INLINE_PREVIEW:
                            s = mRime.getComposingText();
                            break;
                        case INLINE_COMPOSITION:
                            s = mRime.getCompositionCached().getPreedit();
                            break;
                        case INLINE_INPUT:
                            s = Rime.getRimeRawInput();
                            break;
                    }
                    if (s == null) s = "";
                    InputConnection ic = getCurrentInputConnection();
                    if (ic != null) {
                        CharSequence cs = ic.getSelectedText(0);
                        if (cs == null || !TextUtils.isEmpty(s)) ic.setComposingText(s, 1);
                    }
                }
            });
        }
    }


    @Override
    public void onUpdateCursorAnchorInfo(CursorAnchorInfo cursorAnchorInfo) {
        if (isActive() && mInputSessionActive && mRootInputView != null)
            mRootInputView.onUpdateCursorAnchorInfo(cursorAnchorInfo);
    }


    @Override
    public void onUpdateSelection(
            int oldSelStart,
            int oldSelEnd,
            int newSelStart,
            int newSelEnd,
            int candidatesStart,
            int candidatesEnd) {
        super.onUpdateSelection(
                oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd);
        if ((candidatesEnd != -1) && ((newSelStart != candidatesEnd) || (newSelEnd != candidatesEnd))) {
            //移動光標時，更新候選區
            if ((newSelEnd < candidatesEnd) && (newSelEnd >= candidatesStart)) {
                int n = newSelEnd - candidatesStart;
                mRime.setRimeCaretPos(n);
                updateComposing();
            }
        }
        if ((candidatesStart == -1 && candidatesEnd == -1) && (newSelStart == 0 && newSelEnd == 0)) {
            //上屏後，清除候選區
            escape();
        }
        mCurrSelEnd = newSelEnd;
        mCurrSelStart = newSelStart;
        previousIdx = 0;
        nextIdx = 0;
    }


    // 7. 视图状态管理与更新 (View State Management)

    public void reloadTheme() {
        reloadTheme(false);
    }

    public void reloadTheme(boolean clearComposition) {
        if (!isActive() || mRootInputView == null) return;
        if (clearComposition && Rime.isComposing()) {
            onKey(KeyEvent.KEYCODE_ESCAPE, 0);
            mRime.clearComposition();
        }
        String theme = Config.getTheme();
        ThemeManager.loadTheme(theme);
        mRootInputView.setTheme(theme);
    }

    public void reloadStyle() {
        if (!isActive() || mRootInputView == null) return;
        if (Rime.isComposing()) {
            onKey(KeyEvent.KEYCODE_ESCAPE, 0);
            mRime.clearComposition();
        }
        String style = Config.getStyle();
        ThemeManager.loadStyle(style);
        mRootInputView.setStyle(style);
    }

    public void setTheme(String theme) {
        if (!isActive()) return;
        if (Rime.isComposing()) {
            onKey(KeyEvent.KEYCODE_ESCAPE, 0);
            mRime.clearComposition();
        }
        ThemeManager.setTheme(theme);
        mRootInputView.setTheme(theme);
        //setInputView(onCreateInputView());
        //showToolbarView(true);
    }

    public void setStyle(String theme) {
        if (!isActive()) return;
        if (Rime.isComposing()) {
            onKey(KeyEvent.KEYCODE_ESCAPE, 0);
            mRime.clearComposition();
        }
        ThemeManager.setStyle(theme);
        mRootInputView.setStyle(theme);
        //setInputView(onCreateInputView());
    }

    public void showExtractedCandidatesView(boolean b) {
        mRootInputView.showExtractedCandidatesView(b);
        mShowExtractedCandidatesView = b;
        //updateCandidate();
    }

    public void showSymbolsView(boolean b) {
        mRootInputView.showSymbolsView(b);
    }

    public RootInputView getRootView() {
        return mRootInputView;
    }

    public InputView getInputView() {
        return mRootInputView.getInputView();
    }

    public View getKeyboardView() {
        return mRootInputView.getInputView().getKeyboardView();
    }

    public CandidateView getCandidateView() {
        return mRootInputView.getCandidateView();
    }

    public void setClipboardSize(int size) {
        mClipboardSize = size;
    }

    public void showCustomView(View keyboardView) {
        mRootInputView.showCustomView(keyboardView);
    }

    private void updateCandidate() {
        mRootInputView.updateCandidate();
    }

    private void filterCandidate() {
        mRootInputView.filterCandidate();
    }

    public void setComposingText(String s) {
        mRootInputView.setComposingText(s);
    }

    public void setCloudText(String s) {
        if (mRootInputView != null)
            mRootInputView.setCloudText(s);
    }

    public void setKeyboard(String id) {
        mRootInputView.setKeyboard(id);
    }

    public String getInitialKeyboard() {
        String schema = Rime.getCurrentRimeSchema();
        if (!com.osfans.trime.theme.SchemaKeyboardConfig.validId(schema))
            schema = Function.loadString(this, "select_schema_id", "");
        return com.osfans.trime.keyboard.InputKeyboardPolicy.request(getCurrentInputEditorInfo(), schema);
    }

    private void saveDefaultKeyboard(String keyboard) {
        final String schema = Rime.getCurrentRimeSchema(), theme = Config.getTheme();
        final KeyboardState state = Config.getKeyboardState();
        mKeyboardSettings.execute(() -> {
            try {
                File directory = new File(Config.getThemeDir(theme));
                if (!com.osfans.trime.theme.SchemaKeyboardConfig.validId(schema)
                        || !com.osfans.trime.theme.KeyboardCatalog.isLockable(directory, keyboard))
                    throw new java.io.IOException("该键盘不能设为本主题的默认键盘");
                com.osfans.trime.theme.SchemaKeyboardConfig.Document document = com.osfans.trime.theme.SchemaKeyboardConfig.read(directory);
                com.osfans.trime.theme.SchemaKeyboardConfig.writeMappings(directory, document, document.with(schema, state, keyboard));
                Config.clearKeyboard(theme, schema, state);
                mHandler.post(() -> { if (isActive() && theme.equals(Config.getTheme())) reloadTheme(true); });
            } catch (Exception e) { mHandler.post(() -> { if (isActive()) sendMsg("默认键盘保存失败：" + e.getMessage()); }); }
        });
    }

    public void setKeyboard(View id) {
        mRootInputView.showCustomView(id);
    }

    // 8. 输入法操作辅助 (Input Helpers)
    public void selectCandidate(int index) {
        mRime.selectCandidate(index);
    }

    /** Starts the configured system or cloud speech recognizer from a keyboard key gesture. */
    public void startVoiceInput() {
        if (!isActive()) return;
        if (mSpeech == null) mSpeech = new Speech(this);
        mSpeech.start();
    }

    public void selectPagedCandidate(int index) {
        mRime.selectPagedCandidate(index);
    }

    public void selectRimeSchema(String id) {
        mRime.selectSchema(id);
    }

    public void deploy() {
        mRime.deploy();
    }

    private boolean isComposing() {
        return Rime.isComposing();
    }

    public boolean isShifted() {
        return mRootInputView.isShifted();
    }

    public void setShifted(boolean shifted) {
        ModifierState.setShifted(shifted);
        mRootInputView.setShifted(shifted);
    }

    private void onPickCandidate(int index) {
    }

    // 1. 复用 Runnable，减少内存抖动
    private final Runnable mRimeOptionRunnable = new Runnable() {
        @Override
        public void run() {
            if (!isActive()) return;
            mRootInputView.invalidateAllKeys();
        }
    };

    private void updateRimeOption() {
        // 2. 移除旧任务（去重）
        mHandler.removeCallbacks(mRimeOptionRunnable);

        // 3. 延迟一小段时间执行（节流）
        // 10ms-16ms 是一个合理的区间，可以合并极短时间内的多次请求
        mHandler.postDelayed(mRimeOptionRunnable, 10);
    }

    void refreshRimeStateManagement() {
        updateRimeOption();
    }

    // 9. 按键与编辑操作辅助 (Key & Edit Helpers)
    private boolean handleAction(int code, int mask) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return false;
        if (Event.hasModifier(mask, KeyEvent.META_CTRL_ON)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                if (code == KeyEvent.KEYCODE_V && Event.hasModifier(mask, KeyEvent.META_ALT_ON) && Event.hasModifier(mask, KeyEvent.META_SHIFT_ON))
                    return ic.performContextMenuAction(android.R.id.pasteAsPlainText);
                if (code == KeyEvent.KEYCODE_S && Event.hasModifier(mask, KeyEvent.META_ALT_ON)) {
                    if (ic.getSelectedText(0) == null)
                        ic.performContextMenuAction(android.R.id.selectAll);
                    return ic.performContextMenuAction(android.R.id.shareText);
                }
                if (code == KeyEvent.KEYCODE_Z) {
                    if (Event.hasModifier(mask, KeyEvent.META_SHIFT_ON))
                        return ic.performContextMenuAction(android.R.id.redo);

                    return ic.performContextMenuAction(android.R.id.undo);
                }
            }
            if (code == KeyEvent.KEYCODE_DEL && Event.hasModifier(mask, KeyEvent.META_SHIFT_ON)) {
                backToSentence();
                return true;
            }
            if (code == KeyEvent.KEYCODE_A)
                return ic.performContextMenuAction(android.R.id.selectAll);
            if (code == KeyEvent.KEYCODE_X) return ic.performContextMenuAction(android.R.id.cut);
            if (code == KeyEvent.KEYCODE_C) return ic.performContextMenuAction(android.R.id.copy);
            if (code == KeyEvent.KEYCODE_V) return ic.performContextMenuAction(android.R.id.paste);
        }
        return false;
    }

    public void backToSentence() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        CharSequence text = ic.getTextBeforeCursor(1024, 0);
        if (TextUtils.isEmpty(text)) return;
        for (int i = text.length() - 1; i > 0; i--) {
            if (",.!?\n，。！？：:".indexOf(text.charAt(i)) != -1) {
                if (text.length() - i > 1) {
                    ic.deleteSurroundingText(text.length() - i - 1, 0);
                    return;
                }
            }
        }
        if (text.length() < 128) ic.deleteSurroundingText(text.length(), 0);
    }

    private void sendDownUpKeyEvents(int keyCode, int mask) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        ic.clearMetaKeyStates(KeyEvent.META_FUNCTION_ON | KeyEvent.META_SHIFT_MASK | KeyEvent.META_ALT_MASK | KeyEvent.META_CTRL_MASK | KeyEvent.META_META_MASK | KeyEvent.META_SYM_ON);
        if (keyCode >= KeyEvent.KEYCODE_NUMPAD_0 && keyCode <= KeyEvent.KEYCODE_NUMPAD_EQUALS) {
            mask |= KeyEvent.META_NUM_LOCK_ON;
        }

        if (mRootInputView != null && mRootInputView.isShifted()) {
            if (keyCode == KeyEvent.KEYCODE_MOVE_HOME || keyCode == KeyEvent.KEYCODE_MOVE_END || keyCode == KeyEvent.KEYCODE_PAGE_UP || keyCode == KeyEvent.KEYCODE_PAGE_DOWN || (keyCode >= KeyEvent.KEYCODE_DPAD_UP && keyCode <= KeyEvent.KEYCODE_DPAD_RIGHT))
                mask |= KeyEvent.META_SHIFT_ON;
        }
        if (Event.hasModifier(mask, KeyEvent.META_SHIFT_ON))
            sendKeyDown(ic, KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.META_SHIFT_ON | KeyEvent.META_SHIFT_LEFT_ON);
        if (Event.hasModifier(mask, KeyEvent.META_CTRL_ON))
            sendKeyDown(ic, KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.META_CTRL_ON | KeyEvent.META_CTRL_LEFT_ON);
        if (Event.hasModifier(mask, KeyEvent.META_ALT_ON))
            sendKeyDown(ic, KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.META_ALT_ON | KeyEvent.META_ALT_LEFT_ON);
        sendKeyDown(ic, keyCode, mask);
        sendKeyUp(ic, keyCode, mask);
        if (Event.hasModifier(mask, KeyEvent.META_ALT_ON))
            sendKeyUp(ic, KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.META_ALT_ON | KeyEvent.META_ALT_LEFT_ON);
        if (Event.hasModifier(mask, KeyEvent.META_CTRL_ON))
            sendKeyUp(ic, KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.META_CTRL_ON | KeyEvent.META_CTRL_LEFT_ON);
        if (Event.hasModifier(mask, KeyEvent.META_SHIFT_ON))
            sendKeyUp(ic, KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.META_SHIFT_ON | KeyEvent.META_SHIFT_LEFT_ON);
    }

    private void sendKeyDown(InputConnection ic, int key, int meta) {
        sendKey(ic, key, meta, KeyEvent.ACTION_DOWN);
    }

    private void sendKeyUp(InputConnection ic, int key, int meta) {
        sendKey(ic, key, meta, KeyEvent.ACTION_UP);
    }

    private void sendKey(InputConnection ic, int key, int meta, int action) {
        long now = System.currentTimeMillis();
        if (action == KeyEvent.ACTION_UP) now += 10;
        if (ic != null) ic.sendKeyEvent(new KeyEvent(now, now, action, key, 0, meta));
    }

    private boolean handleOption(int keyCode) {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            showMenu();
            return true;
        }
        return false;
    }

    private boolean handleEnter(int keyCode) {
        if (keyCode == KeyEvent.KEYCODE_ENTER) {
            if (enterAsLineBreak) commitText("\n");
            else sendKeyChar('\n');
            return true;
        }
        return false;
    }

    private boolean handleBack(int keyCode) {
        if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE) {
            if(mRootInputView.menuBack())return true;
            Function.printStackTrace("back");
            requestHideSelf(0);
            return true;
        }
        return false;
    }

    private void escape() {
        if (isComposing()) onKey(KeyEvent.KEYCODE_ESCAPE, 0);
    }

    // 10. 对话框与测量辅助 (Dialog & Dimension Helpers)
    public AlertDialog showDialog(AlertDialog dialog) {
        Window window = dialog.getWindow();
        WindowManager.LayoutParams lp = window.getAttributes();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && Settings.canDrawOverlays(this))
            lp.type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
        else
            lp.type = WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG;
        lp.token = getToken();
        window.setAttributes(lp);
        window.addFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
        dialog.show();
        window = dialog.getWindow();
        if (window != null) {
            lp = window.getAttributes();
            // 设置为屏幕宽度的 50%，避免撑满全屏
            DisplayMetrics dm = getResources().getDisplayMetrics();
            lp.width = (int) (dm.widthPixels * 0.5);
            window.setAttributes(lp);
        }
        return dialog;
    }

    public AlertDialog showWidthDialog(AlertDialog dialog) {
        Window window = dialog.getWindow();
        WindowManager.LayoutParams lp = window.getAttributes();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && Settings.canDrawOverlays(this))
            lp.type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
        else
            lp.type = WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG;
        lp.token = getToken();
        window.setAttributes(lp);
        window.addFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
        window.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);

        dialog.show();
        window = dialog.getWindow();
        if (window != null) {
            lp = window.getAttributes();
            // 设置为屏幕宽度的 80%，避免撑满全屏
            DisplayMetrics dm = getResources().getDisplayMetrics();
            window.setAttributes(lp);
        }
        return dialog;
    }

    public AlertDialog showListDialog(AlertDialog dialog) {
        Window window = dialog.getWindow();
        WindowManager.LayoutParams lp = window.getAttributes();
        IBinder token = PrefLauncher.getToken();
        if (token != null) {
            lp.token = token;
        } else {
            lp.type = WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG;
            lp.token = getToken();
        }
        lp.gravity = Gravity.CENTER;
        window.setAttributes(lp);
        window.addFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
        try {
            dialog.show();
        } catch (Exception e) {
            e.printStackTrace();
        }
        return dialog;
    }

    public void showSchemaGroupDialog() {
        new SchemaGroupDialog(this).show(getToken());
    }

    public void showSchemaDialog() {
        new OptionsDialog(this).show(getToken());
    }

    public void showMenu(){if(isActive()&&mRootInputView!=null)mRootInputView.showMenu(false);}
    public void showKeyboardEffectsMenu(){if(isActive()&&mRootInputView!=null)mRootInputView.showKeyboardEffectsMenu();}
    public void refreshKeyboardEffects(){
        if(!isActive()||mRootInputView==null)return;
        mRootInputView.refreshKeyboardEffects();
        mRootInputView.refreshMenu();
        mRootInputView.invalidateAllKeys();
    }

    public void showColorDialog() {
        new StyleDialog(this).show(getToken());
    }

    public void showThemeDialog() {
        new ThemeDialog(this).show(getToken());
    }

    public void showKeyboardDialog() {
        new KeyboardDialog(this).show(getToken());
    }

    public IBinder getToken() {
        return mRootInputView.getRoot().getWindowToken();
    }

    public int getHeight() {
        return getResources().getDisplayMetrics().heightPixels;
    }

    public int getStatusBarHeight() {
        int result = 0;
        int resourceId = getResources().getIdentifier("status_bar_height", "dimen", "android");
        if (resourceId > 0) {
            result = getResources().getDimensionPixelSize(resourceId);
        }
        return result;
    }

    public int getWidth() {
        return getWidth(getMaxWidth());
    }

    public int getWidth(int availableWidth) {
        int width=Math.max(1,availableWidth);
        if (Config.isSmallMode() || Config.isFloatMode())
            return Math.max(Math.min(Config.getSmallModeWidth(width),width),Math.max(1,(int)(width*0.2)));
        return width;
    }

    public int[] getLocationInWindow(View view) {
        int[] ret = new int[2];
        view.getLocationInWindow(ret);
        return ret;
    }

    // 11. 文本获取辅助 (Text Extraction)
    private String getActiveText(int type) {
        if (type == 2) return Rime.getRimeRawInput();
        String s = mRime.getComposingText();
        if (TextUtils.isEmpty(s)) {
            InputConnection ic = getCurrentInputConnection();
            if (ic == null) return "";
            CharSequence cs = ic.getSelectedText(0);
            if (type == 1 && TextUtils.isEmpty(cs)) cs = lastCommittedText;
            if (TextUtils.isEmpty(cs)) cs = ic.getTextBeforeCursor(type == 4 ? 1024 : 1, 0);
            if (TextUtils.isEmpty(cs)) cs = ic.getTextAfterCursor(1024, 0);
            if (cs != null) s = cs.toString();
        }
        return s;
    }

    private String getAfterText() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return "";
        CharSequence cs = ic.getTextAfterCursor(10240, 0);
        return cs != null ? cs.toString() : "";
    }

    private String getBeforeText() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return "";
        CharSequence cs = ic.getTextBeforeCursor(10240, 0);
        return cs != null ? cs.toString() : "";
    }

    private String getBeforeChar() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return "";
        CharSequence cs = ic.getTextBeforeCursor(1, 0);
        return cs != null ? cs.toString() : "";
    }

    public boolean isLongPressPopup() {
        return false;
    }

    public boolean isKeySwipeTap() {
        return false;
    }

    public String getActionLabel() {
        return mActionLabel;
    }

    public Object doFile(String path, String option) {
        if (globals == null) {
            globals = JsePlatform.standardGlobals();
            globals.finder = new ResourceFinder() {
                @Override
                public InputStream findResource(String filename) {
                    File f = new File(filename);
                    if (f.exists()) {
                        try {
                            return new FileInputStream(f);
                        } catch (FileNotFoundException e) {
                            e.printStackTrace();
                        }
                    }
                    f = new File(Config.getThemeDir(Config.getTheme()), filename);
                    if (f.exists()) {
                        try {
                            return new FileInputStream(f);
                        } catch (FileNotFoundException e) {
                            e.printStackTrace();
                        }
                    }
                    f = new File(Config.getScriptsDir(), filename);
                    if (f.exists()) {
                        try {
                            return new FileInputStream(f);
                        } catch (FileNotFoundException e) {
                            e.printStackTrace();
                        }
                    }
                    return null;
                }

                @Override
                public String findFile(String filename) {
                    File f = new File(filename);
                    if (f.exists()) {
                        return f.getAbsolutePath();
                    }
                    f = new File(Config.getScriptsDir(), filename);
                    if (f.exists()) {
                        return f.getAbsolutePath();
                    }
                    return filename;
                }
            };
        }
        LuaTable env = new LuaTable();
        env.setmetamethod("__index", globals);
        try {
            return globals.loadfile(path).jcall(option);
        } catch (Exception e) {
            sendMsg(e.toString());
        }
        return null;
    }

    public Object doFile(String path, Object... option) {
        if (globals == null) {
            globals = JsePlatform.standardGlobals();
            globals.finder = new ResourceFinder() {
                @Override
                public InputStream findResource(String filename) {
                    File f = new File(filename);
                    if (f.exists()) {
                        try {
                            return new FileInputStream(f);
                        } catch (FileNotFoundException e) {
                            e.printStackTrace();
                        }
                    }
                    f = new File(Config.getScriptsDir(), filename);
                    if (f.exists()) {
                        try {
                            return new FileInputStream(f);
                        } catch (FileNotFoundException e) {
                            e.printStackTrace();
                        }
                    }
                    return null;
                }

                @Override
                public String findFile(String filename) {
                    File f = new File(filename);
                    if (f.exists()) {
                        return f.getAbsolutePath();
                    }
                    f = new File(Config.getScriptsDir(), filename);
                    if (f.exists()) {
                        return f.getAbsolutePath();
                    }
                    return filename;
                }
            };
        }
        LuaTable env = new LuaTable();
        env.setmetamethod("__index", globals);
        try {
            return globals.loadfile(path).jcall(option);
        } catch (Exception e) {
            sendMsg(e.toString());
        }
        return null;
    }


    private void registerClipEvents() {
        loadClipboard();
        loadPhrase();
        manager = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (manager == null)
            return;
        mOnPrimaryClipChangedListener = new ClipboardManager.OnPrimaryClipChangedListener() {
            private long lastProcessTime = 0L;    // 记录上一次处理的时间戳

            @Override
            public void onPrimaryClipChanged() {
                long currentTime = SystemClock.uptimeMillis();
                if (currentTime - lastProcessTime < 100) {
                    return;
                }
                try {
                    // 1. 先通过 Description 快速判断是否有文本内容，这比直接获取内容开销更小
                    if (manager.hasPrimaryClip()) {
                        ClipData clip = manager.getPrimaryClip(); // 只读取一次，缓存到局部变量

                        if (clip != null && clip.getItemCount() > 0) {
                            ClipData.Item item = clip.getItemAt(0);
                            CharSequence addedText = item.getText();

                            if (!TextUtils.isEmpty(addedText)) {
                                String text = addedText.toString();
                                addClipboard(text);
                                lastProcessTime = currentTime;
                            }
                        }
                    }
                } catch (SecurityException e) {
                    // 处理 Android 10+ 后台读取剪切板权限限制
                    Log.e("Clipboard", "No permission to access clipboard: " + e.getMessage());
                } catch (Exception e) {
                    e.printStackTrace();
                }

            }
        };
        manager.addPrimaryClipChangedListener(mOnPrimaryClipChangedListener);
    }

    private void unregisterClipEvents() {
        if (manager == null)
            return;
        manager.removePrimaryClipChangedListener(mOnPrimaryClipChangedListener);
    }


    public void loadPhrase() {
        mPhrase = JsonUtil.load(new File(Config.getDataDir(), "phrase.json"));
    }

    public void addPhrase(String text) {
        if (mPhrase.contains(text))
            mPhrase.remove(text);
        mPhrase.add(0, text);
        for (int size = mPhrase.size() - 1; size >= 120; size--) {
            mPhrase.remove(size);
        }
        JsonUtil.save(new File(Config.getDataDir(), "phrase.json"), mPhrase);
    }

    public void removePhrase(int i) {
        mPhrase.remove(i);
        JsonUtil.save(new File(Config.getDataDir(), "phrase.json"), mPhrase);
    }

    public List<String> getPhrase() {
        return mPhrase;
    }

    private void loadClipboard() {
        mClipboard = JsonUtil.load(new File(Config.getDataDir(), "clipboard.json"));
    }

    public void addClipboard(String text) {
        if (mClipboard.contains(text))
            mClipboard.remove(text);
        mClipboard.add(0, text);
        for (int size = mClipboard.size() - 1; size >= mClipboardSize; size--) {
            mClipboard.remove(size);
        }
        JsonUtil.save(new File(Config.getDataDir(), "clipboard.json"), mClipboard);
    }

    public void removeClipboard(int i) {
        mClipboard.remove(i);
        JsonUtil.save(new File(Config.getDataDir(), "clipboard.json"), mClipboard);
    }

    public List<String> getClipboard() {
        return mClipboard;
    }

    public void showClipboardView(boolean b) {
        mRootInputView.showClipboardView(b);
    }

    private void showToolbarView(boolean b) {
        mRootInputView.showToolbarView(b);
    }

    public void restart() {
        mRime.restart();
    }

    private AlertDialog mDlg;

    public void sendMsg(final String text) {
        //Function.printStackTrace("sendMsg " + text);
        LuaActivity.logs.add(text);
        Log.w(TAG, "sendMsg: " + text);
        //sendMsgAux(text);
        mHandler.post(new Runnable() {
            @Override
            public void run() {
                if (!isActive()) return;
                try {
                    sendMsgAux(text);
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
        });
    }

    public void sendMsgAux(final String text) {
        Log.w(TAG, "sendMsgAux: " + text);
        //if(!isInputViewShown()&&PrefLauncher.getToken()==null){
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
        //return;
        //}
       /*if (mDlg == null) {
            mDlg=showListDialog(new AlertDialog.Builder(this)
                    .setTitle("提示")
                    .setAdapter( new ArrayListAdapter<>(this,new String[]{text}),null)
                    .setNegativeButton("取消",null)
                    .setOnDismissListener(new DialogInterface.OnDismissListener() {
                        @Override
                        public void onDismiss(DialogInterface dialog) {
                            mDlg=null;
                        }
                    })
                    .create());
        } else {
            ArrayListAdapter<String> adapter = (ArrayListAdapter<String>) mDlg.getListView().getAdapter();
            adapter.add(text);
        }*/
    }

    public LuaDialog createDialog(String title, String[] items) {
        LuaDialog dlg = new LuaDialog(this);
        dlg.setTitle(title);
        dlg.setItems(items);
        dlg.setNegativeButton(getString(R.string.cancel), null);
        return dlg;
    }

    public void setCandidates(ArrayList<String> list) {
        if (list == null) {
            list = new ArrayList<>();
        }
        ArrayList<CandidateItem> items = new ArrayList<CandidateItem>(list.size());
        for (String s : list) {
            items.add(new CandidateItem(s));
        }
        mRootInputView.setCandidates(items);
        mComposing = !items.isEmpty();
    }

    public void addCompositions(ArrayList<String> list) {
        mRootInputView.addCompositions(list);
    }

    public void setComposition(String list) {
        mRootInputView.setComposition(list);
    }

    public void setCompositionFromHtml(String list) {
        mRootInputView.setComposition(Html.fromHtml(list));
    }

    public void addCloud(String s) {

    }

    public void addCloud(String index, String comment) {

    }

    public void setCloudInputEnabled(boolean enabled) {
        if (!isActive()) return;
        Config.setCloudInput(enabled);
        mCloudSnapshot = null;
        if (mCloudInput != null) mCloudInput.reset();
        mRootInputView.refreshMenu();
        mRootInputView.invalidateComposingKeys();
        if (enabled) {
            Toast.makeText(this, "云输入已开启：拼音会发送至 Google 输入工具查询", Toast.LENGTH_LONG).show();
            scheduleCloudInput();
        }
    }
    public void setAiCloudInputEnabled(boolean enabled) {
        if (!isActive()) return;
        Config.setAiCloudInput(enabled);
        mAiCloudSnapshot = null;
        if (mAiCloudInput != null) mAiCloudInput.reset();
        mRootInputView.refreshMenu();
        mRootInputView.invalidateComposingKeys();
        if (enabled) {
            String source = ThemeManager.getAiClient() == null ? "蓝心小V" : "已配置的AI";
            Toast.makeText(this, "AI云输入已开启：当前编码和候选将发送至" + source + "查询", Toast.LENGTH_LONG).show();
            scheduleCloudInput();
        }
    }
    public void setCloudHistoryEnabled(boolean enabled) {
        Config.setCloudHistory(enabled);
        if (!isActive()) return;
        if (mRime != null) mRime.refreshCloudHistoryOptions();
        mRootInputView.refreshMenu();
        mRootInputView.invalidateComposingKeys();
    }
    private void scheduleCloudInput() {
        if (!Config.isCloudInput() && !Config.isAiCloudInput()) return;
        mHandler.removeCallbacks(mRefreshCloud);
        mHandler.postDelayed(mRefreshCloud, 20);
    }
    private void clearCloudInput() {
        mHandler.removeCallbacks(mRefreshCloud);
        mCloudSnapshot = null;
        if (mCloudInput != null) mCloudInput.reset();
        mAiCloudSnapshot = null;
        mAiCloudWords = java.util.Collections.emptyList();
        if (mAiCloudInput != null) mAiCloudInput.reset();
    }
    private boolean cloudEditorAllowed() {
        EditorInfo info = getCurrentInputEditorInfo();
        if (info == null || !mInputSessionActive || !canCompose) return false;
        int variation = info.inputType & InputType.TYPE_MASK_VARIATION;
        return (info.inputType & InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_TEXT
                && variation != InputType.TYPE_TEXT_VARIATION_PASSWORD
                && variation != InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                && variation != InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
                && (info.imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) == 0;
    }
    private void refreshCloudInput() {
        if (!isActive() || mCloudInput == null) return;
        if ((!Config.isCloudInput() && !Config.isAiCloudInput()) || !cloudEditorAllowed() || mRime == null || !mRime.isReady()
                || mRootInputView.getWindowVisibility() != View.VISIBLE || !mRootInputView.isShown()) {
            clearCloudInput(); return;
        }
        CloudInputSnapshot snapshot = mRime.cloudInputSnapshot(Config.isAiCloudInput());
        if (snapshot == null) { clearCloudInput(); return; }
        if (Config.isCloudInput()) {
            mCloudSnapshot = snapshot;
            mCloudInput.update(snapshot.key, snapshot.preedit, snapshot.eligible);
        }
        if (Config.isAiCloudInput() && mAiCloudInput != null) {
            mAiCloudSnapshot = snapshot; mAiCloudBackend = AiCloudInput.backendKey();
            try {
                mAiCloudInput.update(snapshot.key, AiCloudRequest.payload(snapshot, mAiCloudBackend),
                        snapshot.eligible && snapshot.raw.length() >= 2);
            } catch (org.json.JSONException e) { mAiCloudInput.reset(); }
        }
    }
    private void displayCloudCandidates(List<String> words) {
        if (!isActive() || mRootInputView == null) return;
        CloudInputSnapshot owner = mCloudSnapshot;
        ArrayList<String> visible = new ArrayList<>();
        if (owner != null && !words.isEmpty() && Config.isCloudInput() && cloudEditorAllowed() && mRime.isReady()) {
            CloudInputSnapshot current = mRime.cloudInputSnapshot();
            if (current != null && current.eligible && current.key.equals(owner.key))
                visible.addAll(CloudCandidateFilter.visible(words, current.local, 8));
        }
        mRootInputView.setCloudCandidates(owner == null ? "" : owner.key, visible);
    }
    public void pickCloudCandidate(String key, String word) {
        if (!isActive() || !Config.isCloudInput() || !cloudEditorAllowed() || !mRime.isReady()) return;
        CloudInputSnapshot current = mRime.cloudInputSnapshot();
        if (current == null || !current.eligible || !current.key.equals(key)) { clearCloudInput(); return; }
        mRime.rememberCloudCandidate(key, word);
        clearCloudInput();
        commitTextAndClearComposition(word);
    }

    private void displayAiCloudCandidates(List<String> words) {
        if (!isActive() || mRootInputView == null) return;
        CloudInputSnapshot owner=mAiCloudSnapshot;
        mAiCloudWords=java.util.Collections.emptyList();
        if(owner!=null&&!words.isEmpty()&&Config.isAiCloudInput()&&cloudEditorAllowed()
                &&mRime.isReady()&&mAiCloudBackend.equals(AiCloudInput.backendKey())){
            CloudInputSnapshot current=mRime.cloudInputSnapshot();
            if(current!=null&&current.eligible&&current.key.equals(owner.key))
                mAiCloudWords=CloudCandidateFilter.visible(words,current.local,8);
        }
        mRootInputView.setAiCloudCandidates(owner==null?"":owner.key,mAiCloudWords);
    }
    public void pickOnlineCandidate(boolean ai,String key,String word) {
        if(ai)pickAiCloudCandidate(key,word);else pickCloudCandidate(key,word);
    }
    public void pickAiCloudCandidate(String key,String word) {
        if(!isActive()||!Config.isAiCloudInput()||!cloudEditorAllowed()||!mRime.isReady()
                ||!mAiCloudWords.contains(word)||!mAiCloudBackend.equals(AiCloudInput.backendKey()))return;
        CloudInputSnapshot current=mRime.cloudInputSnapshot(true);
        if(current==null||!current.eligible||!current.key.equals(key)){clearCloudInput();return;}
        for(CloudInputSnapshot.Choice item:current.choices)if(item.text.equals(word)){
            clearCloudInput(); mRime.selectAiCloudCandidate(key,item.index,word); return;
        }
        mRime.rememberCloudCandidate(key,word);
        clearCloudInput();commitTextAndClearComposition(word);
    }

    public Rime getRime() {
        return mRime;
    }


    public Handler getHandler() {
        return mHandler;
    }
}
