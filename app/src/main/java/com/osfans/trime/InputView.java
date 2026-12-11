/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime;

import android.content.Context;
import android.text.TextUtils;
import android.util.Log;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.androlua.LuaUtil;
import com.osfans.trime.core.Rime;
import com.osfans.trime.editor.LuaPatchManager;
import com.osfans.trime.keyboard.AbsKeyboardView;
import com.osfans.trime.keyboard.FlexboxKeyboardView;
import com.osfans.trime.keyboard.KeyboardView;
import com.osfans.trime.keyboard.ModifierState;
import com.osfans.trime.keyboard.RowKeyboardView;
import com.osfans.trime.keyboard.SymbolsKeyboardView;
import com.osfans.trime.theme.ThemeManager;
import com.osfans.trime.util.Function;

import androidx.annotation.NonNull;

import org.luaj.Globals;
import org.luaj.LuaValue;
import org.luaj.lib.ResourceFinder;
import org.luaj.lib.jse.JsePlatform;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

public class InputView extends FrameLayout implements ResourceFinder {

    private View mKeyboardView;
    private Globals globals;
    private View oldView;
    private boolean mNormalAsciiMode;
    private String mKeyboardContext;
    private String mCurrentKeyboardVersion;
    private boolean mInputFieldKeyboard;
    private String mDefaultKeyboardId;
    private final Map<String, String> mViewVersions = new HashMap<>();

    public InputView(@NonNull Context context) {
        this(context, currentSchema(context));
    }

    public InputView(@NonNull Context context, String request) {
        this(context, request, null);
    }

    public InputView(@NonNull Context context, String request, Boolean normalAsciiMode) {
        super(context);
        setClipChildren(false);
        setClipToPadding(false);
        mNormalAsciiMode = normalAsciiMode == null ? Rime.getRimeOption("ascii_mode") : normalAsciiMode;
        setKeyboard(request);
    }

    private static String currentSchema(Context context) {
        String id = Rime.getCurrentRimeSchema();
        return com.osfans.trime.theme.SchemaKeyboardConfig.validId(id) ? id
                : Function.getPref(context).getString("select_schema_id", "");
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        try {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private void setKeyboardView(KeyboardView keyboardView) {
        if (mKeyboardView instanceof KeyboardView && !((KeyboardView) mKeyboardView).isAsciiModeLocked())
            mNormalAsciiMode = Rime.getRimeOption("ascii_mode");
        if (keyboardView.isLock() && !mInputFieldKeyboard) {
            mViewCache.put(".default", keyboardView);
            for (Map.Entry<String, KeyboardView> entry : mViewCache.entrySet()) {
                if (entry.getValue() == keyboardView && com.osfans.trime.theme.SchemaKeyboardConfig.validId(entry.getKey())) {
                    mDefaultKeyboardId = entry.getKey(); break;
                }
            }
        }
        keyboardView.setAsciiMode(mNormalAsciiMode);
        Rime.setRimeOption("ascii_mode", keyboardView.isAsciiMode());
        setShifted(false);
        ModifierState.setShifted(false);
        ModifierState.setShiftLock(false);
        displayKeyboardView(keyboardView);
    }

    private void setKeyboardView(View keyboardView) {
        if (keyboardView instanceof KeyboardView) { setKeyboardView((KeyboardView) keyboardView); return; }
        displayKeyboardView(keyboardView);
    }

    private void displayKeyboardView(View keyboardView) {
        if (keyboardView == mKeyboardView) return;
        oldView = mKeyboardView;
        final View outgoing = oldView;
        mKeyboardView = keyboardView;
        keyboardView.animate().cancel(); keyboardView.setAlpha(1f);
        ViewParent parent = keyboardView.getParent();
        if (parent != null && parent instanceof ViewGroup) {
            ((ViewGroup) parent).removeView(keyboardView);
        }
        addView(keyboardView, 0, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (outgoing != null) {
            // 旧键盘淡出
            outgoing.animate()
                    .alpha(0f)
                    .setDuration(100)
                    .withLayer() // 动画期间使用硬件层加速
                    .withEndAction(() -> {
                        if (outgoing != mKeyboardView) removeView(outgoing);
                        outgoing.setAlpha(1.0f);
                    })
                    .start();
        }
    }

    private String mCurrentSchemaId;

    // 2. 视图缓存：SchemaId -> KeyboardView 实例
    private final Map<String, KeyboardView> mViewCache = new HashMap<>();
    private final Map<String, SymbolsKeyboardView> mSymbolsViewCache = new HashMap<>();
    private final Map<String, View> mCustomViewCache = new HashMap<>();

    public void setKeyboard(String id) {
        if (id == null) return;
        mInputFieldKeyboard = ".input.number".equals(id) || ".input.ascii".equals(id);
        String context = Config.getTheme() + "\n" + Config.getKeyboardState() + "\n" + currentSchema(getContext());
        if (!context.equals(mKeyboardContext)) {
            mKeyboardContext = context; mCurrentSchemaId = null; mDefaultKeyboardId = null; oldView = null;
            mViewCache.clear(); mSymbolsViewCache.clear(); mCustomViewCache.clear(); mViewVersions.clear();
        }
        if (".last".equals(id)) {
            if (oldView != null) {
                setKeyboardView(oldView);
                mCurrentSchemaId = null;
            }
            return;
        }
        id = getKeyboardId(id);
        String version = keyboardVersion(id);
        if (id.equals(mCurrentSchemaId) && version.equals(mCurrentKeyboardVersion)) return;
        mCurrentSchemaId = id; mCurrentKeyboardVersion = version;
        if (!".default".equals(id) && !version.equals(mViewVersions.get(id))) { mViewCache.remove(id); mSymbolsViewCache.remove(id); mCustomViewCache.remove(id); }
        Log.w("TAG", "setKeyboard:e " + id);
        // 获取或创建 KeyboardView
        View customView = mCustomViewCache.get(id);
        if (customView != null) {
            setKeyboardView(customView);
            return;
        }
        KeyboardView targetView = mViewCache.get(id);
        if (targetView == null) {
            // 初始化 Lua 环境
            Globals globals = JsePlatform.standardGlobals();
            globals.finder = this;
            String path = keyboardResourceName(id);
            File base = keyboardFile(id);
            try {
                LuaValue func = globals.loadfilex(base.isFile() ? base.getAbsolutePath() : path);
                if (func.isfunction()) {
                    LuaValue ret = func.call();
                    try { LuaPatchManager.applyFile(globals, globals, base); }
                    catch (Exception e) { ThemeManager.sendMsg("键盘补丁: " + e); }
                    if (ret.isuserdata(View.class)) {
                        customView = ret.touserdata(View.class);
                        mCustomViewCache.put(id, customView);
                        mViewVersions.put(id, version);
                        setKeyboardView(customView);
                        return;
                    }
                } else {
                    ThemeManager.sendMsg("setKeyboard " + func.tojstring());
                }
            } catch (Exception e) {
                ThemeManager.sendMsg("setKeyboard " + e);
            }
            //Log.w("TAG", "setKeyboard: "+globals.checktable().dump().tojstring() );
            // 创建并存入缓存
            if (globals.get("rows").istable()) {
                targetView = new RowKeyboardView(getContext(), globals);
            } else if (globals.get("flex_box").istable()) {
                targetView = new FlexboxKeyboardView(getContext(), globals);
            } else if (globals.get("keys").istable()) {
                targetView = new AbsKeyboardView(getContext(), globals);
            } else if (globals.get("key_maps").istable()) {
                SymbolsKeyboardView symbolsView = mSymbolsViewCache.get(id);
                if (symbolsView == null) {
                    symbolsView = new SymbolsKeyboardView(getContext(), globals);
                    mSymbolsViewCache.put(id, symbolsView);
                }
                mViewVersions.put(id, version);
                if (TrimeService.getInstance() != null) TrimeService.getInstance().showCustomView(symbolsView);
                mCurrentSchemaId = null;
                return;
            } else {
                globals = JsePlatform.standardGlobals(); globals.finder = this;
                LuaValue func = globals.loadfilex("themes/default/keyboards/qwerty36.lua");
                if (func.isfunction())
                    func.call();
                targetView = new RowKeyboardView(getContext(), globals);
            }
            mViewCache.put(id, targetView);
            mViewVersions.put(id, version);
        }
        setKeyboardView(targetView);
    }

    private String getKeyboardId(String id) {
        String schemaId = currentSchema(getContext());
        boolean fieldKeyboard = ".input.number".equals(id) || ".input.ascii".equals(id);
        if (fieldKeyboard) id = id.substring(7);
        id = normalizeKeyboardId(id);
        if (!fieldKeyboard && (id.isEmpty() || ".default".equals(id) || id.equals(schemaId))) {
            if (".default".equals(id) && mDefaultKeyboardId != null && Config.getKeyboard(schemaId).isEmpty()) {
                try {
                    if (com.osfans.trime.theme.SchemaKeyboardConfig.read(new File(Config.getThemeDir(Config.getTheme())))
                            .resolve(schemaId, Config.getKeyboardState()) == null) return mDefaultKeyboardId;
                } catch (java.io.IOException ignored) {}
            }
            return ThemeManager.getKeyboard(schemaId);
        }
        // Resolve the local file before validating the identifier. This keeps
        // custom Lua View keyboards working when they use a path-like ID.
        if (keyboardFile(id).isFile()) return id;
        if (!com.osfans.trime.theme.SchemaKeyboardConfig.validId(id)) return ThemeManager.getKeyboard(schemaId);
        try (InputStream ignored = getContext().getAssets().open("themes/default/keyboards/" + keyboardResourceName(id))) { return id; }
        catch (java.io.IOException ignored) { return ThemeManager.getKeyboard(schemaId); }
    }

    private String keyboardVersion(String id) {
        if (".default".equals(id)) return ".default";
        File file = keyboardFile(id), patch = LuaPatchManager.file(file);
        return file.isFile() + ":" + file.lastModified() + ":" + file.length() + ":" + patch.lastModified() + ":" + patch.length();
    }

    private static String normalizeKeyboardId(String id) {
        if (id == null) return "";
        return id.endsWith(".lua") ? id.substring(0, id.length() - 4) : id;
    }

    private static String keyboardResourceName(String id) {
        return id != null && id.endsWith(".lua") ? id : id + ".lua";
    }

    private File keyboardFile(String id) {
        String name = keyboardResourceName(id);
        File direct = new File(name);
        if (direct.isFile()) return direct;
        return new File(findFile(name));
    }

    @Override
    public InputStream findResource(String name) {
        if (TextUtils.isEmpty(name))
            return null;
        try {
            if (new File(name).exists())
                return new FileInputStream(name);
        } catch (Exception e) {
            if (BuildConfig.DEBUG)
                e.printStackTrace();
        }
        try {
            return new FileInputStream(new File(Config.getKeyboardDir(), name));
        } catch (Exception e) {
            if (BuildConfig.DEBUG)
                e.printStackTrace();
        }
        if (!name.endsWith(".lua"))
            return null;
        try {
            return getContext().getAssets().open("themes/default/keyboards/" + name);
        } catch (Exception e) {
            if (BuildConfig.DEBUG)
                e.printStackTrace();
        }
        try {
            //name = name.replace(".lua", "");
            //if (!name.startsWith("themes/default/") && !TextUtils.isEmpty(name)) {
            //    //Toast.makeText(getContext(), "未找到 " + name, Toast.LENGTH_SHORT).show();
            //    return null;
            //}
            return getContext().getAssets().open(name);
        } catch (Exception e) {
            if (BuildConfig.DEBUG)
                e.printStackTrace();
        }
        return null;
    }

    @Override
    public String findFile(String filename) {
        if (TextUtils.isEmpty(filename))
            return null;
        if (filename.startsWith("/"))
            return filename;
        return new File(Config.getKeyboardDir(), filename).getAbsolutePath();
    }

    public void invalidateComposingKeys() {
        if (mKeyboardView instanceof KeyboardView)
            ((KeyboardView) mKeyboardView).invalidateComposingKeys();
    }

    public void invalidateAllKeys() {
        if (mKeyboardView instanceof KeyboardView)
            ((KeyboardView) mKeyboardView).invalidateAllKeys();
        //for (KeyboardView value : mViewCache.values()) {
        //    value.invalidateAllKeys();
        //}
    }

    public boolean isShifted() {
        return ModifierState.isShifted();
    }

    public void setShifted(boolean shifted) {
        if (mKeyboardView instanceof KeyboardView)
            ((KeyboardView) mKeyboardView).setShifted(shifted);
    }

    public void setAsciiMode(boolean asciiMode) {
        if (mKeyboardView instanceof KeyboardView) {
            if (!((KeyboardView) mKeyboardView).isAsciiModeLocked()) mNormalAsciiMode = asciiMode;
            ((KeyboardView) mKeyboardView).setAsciiMode(asciiMode);
        }
    }

    public boolean getNormalAsciiMode() {
        return mKeyboardView instanceof KeyboardView && !((KeyboardView) mKeyboardView).isAsciiModeLocked()
                ? Rime.getRimeOption("ascii_mode") : mNormalAsciiMode;
    }

    public View getKeyboardView() {
        return mKeyboardView;
    }
}
