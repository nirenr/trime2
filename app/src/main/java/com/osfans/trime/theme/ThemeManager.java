/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.theme;

import static android.content.res.Configuration.UI_MODE_NIGHT_MASK;
import static android.content.res.Configuration.UI_MODE_NIGHT_YES;

import android.content.Context;
import android.content.res.Resources;
import android.media.AudioAttributes;
import android.media.SoundPool;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.TypedValue;

import com.androlua.LuaApplication;
import com.osfans.trime.AiClient;
import com.osfans.trime.BuildConfig;
import com.osfans.trime.Config;
import com.osfans.trime.Key;
import com.osfans.trime.TrimeService;
import com.osfans.trime.core.Rime;
import com.osfans.trime.core.DataManager;
import com.osfans.trime.enums.InlineModeType;
import com.osfans.trime.editor.LuaPatchManager;
import com.osfans.trime.util.Function;

import org.luaj.Globals;
import org.luaj.LuaTable;
import org.luaj.LuaValue;
import org.luaj.lib.ResourceFinder;
import org.luaj.lib.jse.JsePlatform;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;

public class ThemeManager {

    private static final int mCandidateHeight = 48;
    private static final int mKeyboardHeight = 240;

    private static Globals mGlobals;
    private static LuaTable mColor;
    private static Style mStyle;
    private static String mThemeName;
    private static String mLoadedThemeName;
    private static String mDefaultStyleName = "light";
    private static String mLoadedStyleName;
    private static Vibrator vibrator;
    private static SoundPool mSoundPool;
    private static InlineModeType mInlineModeType = null;
    private static AiClient mAiClient;
    private static AiClient mAsrClient;
    private static AiClient mHandwritingClient;

    public static ResourceFinder getFinder() {
        return mResourceFinder;
    }

    public static Globals getGlobals() {
        return mGlobals;
    }

    public static void vibrate(VibrationEffect ve) {
        if (vibrator == null) {
            Context context = LuaApplication.getInstance();
            if (context != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    VibratorManager vibratorManager = (VibratorManager) context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
                    vibrator = vibratorManager.getDefaultVibrator();
                } else {
                    vibrator = (Vibrator) context.getSystemService(Context.VIBRATOR_SERVICE);
                }
            }
        }
        if (vibrator != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(ve);
            }
        }
    }

    private final static ResourceFinder mResourceFinder = new ResourceFinder() {
        @Override
        public InputStream findResource(String name) {
            if (TextUtils.isEmpty(name)) {
                try {
                    return LuaApplication.getInstance().getAssets().open("themes/default/main.lua");
                } catch (Exception ioe) {
                    ioe.printStackTrace();
                }
                return null;
            }
            try {
                if (name.startsWith("themes/default/"))
                    return LuaApplication.getInstance().getAssets().open(name);
            } catch (Exception ioe) {
                ioe.printStackTrace();
            }
            try {
                if (new File(name).exists())
                    return new FileInputStream(name);
            } catch (Exception e) {
                e.printStackTrace();
            }
            try {
                File f = new File(Config.getThemeDir(), Config.getTheme() + "/" + name);
                if (f.exists())
                    return new FileInputStream(f);
            } catch (Exception e) {
                e.printStackTrace();
            }
            if (!name.endsWith(".lua"))
                return null;
            /*try {
                return LuaApplication.getInstance().getAssets().open("themes/default/"+name);
            } catch (Exception ioe) {
                ioe.printStackTrace();
            }*/
            return null;
        }

        @Override
        public String findFile(String filename) {
            if (TextUtils.isEmpty(filename))
                return null;
            if (filename.startsWith("/"))
                return filename;
            return new File(Config.getThemeDir(), filename).getAbsolutePath();
        }
    };

    public static void setTheme(String name) {
        Config.setTheme(name);
        loadTheme(name);
    }

    /** Reloading inherited settings must never turn them into explicit overrides. */
    public static void loadTheme(String name) {
        mStyle = null;
        mThemeName = name;
        mDefaultStyleName = "light";
        clearSound();
        try {
            mGlobals = loadThemeGlobals(name);
        } catch (Exception e) {
            sendMsg("主题加载失败，已回退默认主题：" + e);
            try { mGlobals = loadBundledTheme(); mLoadedThemeName = "default"; }
            catch (Exception fallbackError) {
                Log.e("theme", "无法加载默认主题", fallbackError);
                mGlobals = newThemeGlobals();
                mLoadedThemeName = "default";
            }
        }
        mDefaultStyleName = mGlobals.get("style").optjstring("light");
        String styleName = Config.getStyle(name, Config.getKeyboardState(), mDefaultStyleName);
        loadStyle(styleName);
        Key.presetKeys = getPresetKeys();
        loadAiClient();
        loadAsrClient();
        loadHandwritingClient();
        //Style candidate = getStyle().getStyle("candidate");
        //Rime.setRimeOption("_hide_candidate",!candidate.get("show").optboolean(true));
        //Style comment = getStyle().getStyle("candidate").getStyle("comment");
        //Rime.setRimeOption("_hide_comment",!comment.get("show").optboolean(true));
    }

    public static void sendMsg(String s) {
        TrimeService trime = TrimeService.getInstance();
        if (trime != null)
            trime.sendMsg(s);
    }

    public static String getDefaultStyle(String theme) {
        return theme.equals(mThemeName) ? mDefaultStyleName : "light";
    }

    /** The style whose Lua table is currently active, after missing-file fallback. */
    public static String getLoadedStyleName() {
        return mLoadedStyleName;
    }

    /** The theme whose main.lua supplied the active root configuration. */
    public static String getLoadedThemeName() {
        return mLoadedThemeName;
    }

    private static Globals newThemeGlobals() {
        Globals globals = JsePlatform.standardGlobals();
        globals.finder = mResourceFinder;
        return globals;
    }

    private static Globals loadBundledTheme() throws Exception {
        Globals globals = newThemeGlobals();
        LuaValue chunk = globals.loadfilex("themes/default/main.lua");
        if (!chunk.isfunction()) throw new IllegalStateException("内置默认主题不可读取：" + chunk);
        chunk.call();
        mLoadedThemeName = "default";
        return globals;
    }

    private static Globals loadThemeGlobals(String name) throws Exception {
        File base = new File(Config.getThemeDir(name), "main.lua");
        if (!base.isFile()) {
            if (!"default".equals(name)) sendMsg("主题文件缺失，已回退默认主题：" + name);
            return loadBundledTheme();
        }
        Globals globals = newThemeGlobals();
        LuaValue chunk = globals.loadfilex(base.getAbsolutePath());
        if (!chunk.isfunction()) throw new IllegalStateException("主题 Lua 文件不可读取：" + chunk);
        chunk.call();
        try {
            LuaPatchManager.applyFileWithUpdate(globals, globals, base,
                    token -> notifyPatchUpdated(base,"主题",token));
        } catch (Exception patchError) {
            // Discard a partially applied patch and reload only the base theme.
            sendMsg("主题补丁已忽略：" + patchError);
            globals = newThemeGlobals();
            chunk = globals.loadfilex(base.getAbsolutePath());
            if (!chunk.isfunction()) throw new IllegalStateException("主题 Lua 文件不可读取：" + chunk);
            chunk.call();
        }
        mLoadedThemeName = name;
        return globals;
    }

    public static void setStyle(String name) {
        Config.setStyle(name);
        loadStyle(name);
    }

    public static void loadStyle(String name) {
        mStyle = null;
        mInlineModeType = null;
        clearSound();
        String requested = TextUtils.isEmpty(name) ? mDefaultStyleName : name;
        String[] candidates = {requested, mDefaultStyleName, "light"};
        for (int i = 0; i < candidates.length; i++) {
            String candidate = candidates[i];
            if (TextUtils.isEmpty(candidate)) continue;
            boolean duplicate = false;
            for (int j = 0; j < i; j++) if (candidate.equals(candidates[j])) duplicate = true;
            if (duplicate) continue;
            try {
                mColor = loadStyleTable(candidate);
                mLoadedStyleName = candidate;
                return;
            } catch (Exception e) {
                sendMsg("样式「" + candidate + "」加载失败：" + e.getMessage());
            }
        }
        mLoadedStyleName = "light";
        mColor = newStyleTable();
        Log.e("theme", "无法加载任何样式；使用空样式默认值");
    }

    private static LuaTable newStyleTable() {
        LuaTable color = new LuaTable(mGlobals);
        LuaTable meta = new LuaTable(mGlobals);
        meta.set("__index", mGlobals);
        color.setmetatable(meta);
        return color;
    }

    private static LuaTable loadStyleTable(String name) throws Exception {
        String theme = TextUtils.isEmpty(mLoadedThemeName) ? Config.getTheme() : mLoadedThemeName;
        File base = new File(Config.getThemeDir(theme), "styles/" + name + "/main.lua");
        boolean localFile = base.isFile();
        // A legacy theme may fall back to a bundled palette without defining style_base.
        // In that case use the bundled base as well, without changing the active theme.
        LuaValue styleTheme=mGlobals;
        if(!localFile && !mGlobals.get("style_base").istable()) {
            Globals bundled=newThemeGlobals();
            LuaValue themeChunk=bundled.loadfilex("themes/default/main.lua");
            if(!themeChunk.isfunction())throw new IllegalStateException("内置公共样式不可读取");
            themeChunk.call();styleTheme=bundled;
        }
        String path = localFile ? base.getAbsolutePath() : "themes/default/styles/" + name + "/main.lua";
        LuaTable color = newStyleTable();
        LuaValue chunk = mGlobals.loadfilex(path, color);
        if (!chunk.isfunction()) throw new IllegalStateException("样式 Lua 文件不可读取：" + chunk);
        chunk.call();
        StyleBase.apply(color, styleTheme);
        if (localFile) {
            try {
                LuaPatchManager.applyFileWithUpdate(mGlobals, color, base,
                        token -> notifyPatchUpdated(base,"样式",token));
            } catch (Exception patchError) {
                // Style patches execute arbitrary Lua edits. Re-evaluate the
                // base into a clean table so a failed patch cannot leak its
                // earlier assignments into the active appearance.
                sendMsg("样式补丁已忽略：" + patchError);
                color = newStyleTable();
                chunk = mGlobals.loadfilex(base.getAbsolutePath(), color);
                if (!chunk.isfunction()) throw new IllegalStateException("样式 Lua 文件不可读取：" + chunk);
                chunk.call();
                StyleBase.apply(color, styleTheme);
            }
        }
        StyleBase.fillMissing(color, styleTheme);
        return color;
    }

    private static void notifyPatchUpdated(File base,String kind,String token){
        if(TrimeService.getInstance()==null)return;
        com.osfans.trime.editor.LuaPatchNotices.notifyOnce(base,token,
                () -> sendMsg(LuaPatchManager.updateMessage(kind)));
    }

    public static Style getStyle() {
        if (mStyle == null)
            mStyle = new Style(mColor);
        return mStyle;
    }

    public static int getHeight() {
        if (isCandidateHidden())
            return getStyle().getSize("height", mCandidateHeight + mKeyboardHeight) - getStyle().getStyle("keyboard").getSize("height", mKeyboardHeight) - getStyle().getStyle("candidate").getSize("height", mCandidateHeight) + getKeyboardHeight();
        return getStyle().getSize("height", mCandidateHeight + mKeyboardHeight) - getStyle().getStyle("keyboard").getSize("height", mKeyboardHeight) - getStyle().getStyle("candidate").getSize("height", mCandidateHeight) + getKeyboardHeight() + getCandidateHeight();
    }

    public static int getContentHeight() {
        if (isCandidateHidden())
            return getKeyboardHeight();
        return getCandidateHeight() + getKeyboardHeight();
    }

    public static int getRawContentHeight() {
        if (isCandidateHidden())
            return getStyle().getStyle("keyboard").getSize("height", mKeyboardHeight);
        return getStyle().getStyle("keyboard").getSize("height", mKeyboardHeight) + getStyle().getStyle("candidate").getSize("height", mCandidateHeight);
    }

    public static boolean isCandidateHidden() {
        return !Config.isStyleStateEnabled(getStyle().getStyle("candidate").getBoolean("show", true),
                Rime.getRimeOption("_hide_candidate"));
    }

    public static int getCandidateHeight() {
        return (int) (getStyle().getStyle("candidate").getSize("height", mCandidateHeight) * Math.min(1, Config.getKeyboardHeightScale()));
    }

    public static int getKeyboardHeight() {
        return (int) (getStyle().getStyle("keyboard").getSize("height", mKeyboardHeight) * Config.getKeyboardHeightScale());
    }

    public static InlineModeType getInlinePreedit() {
        if (mInlineModeType != null)
            return mInlineModeType;
        switch (mStyle.getStyle("preedit").getString("inline", "none")) {
            case "preview":
            case "true":
                mInlineModeType = InlineModeType.INLINE_PREVIEW;
                break;
            case "preedit":
            case "composition":
                mInlineModeType = InlineModeType.INLINE_COMPOSITION;
                break;
            case "input":
                mInlineModeType = InlineModeType.INLINE_INPUT;
                break;
            default:
                mInlineModeType = InlineModeType.INLINE_NONE;
                break;
        }
        return mInlineModeType;
    }

    public static int dp2px(float f) {
        TrimeService service = TrimeService.getInstance();
        DisplayMetrics metrics = service == null ? LuaApplication.getInstance().getResources().getDisplayMetrics()
                : service.getResources().getDisplayMetrics();
        return (int) (TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP, f, metrics));
    }


    public static LuaValue getPresetKeys() {
        LuaTable keys = mGlobals.get("preset_keys").opttable(new LuaTable());
        LuaTable env = new LuaTable();
        try {
            env.setmetamethod("__index", mGlobals);
            LuaValue func = mGlobals.loadfilex("themes/default/main.lua", env);
            if (func.isfunction())
                func.call();
        } catch (Exception e) {
            e.printStackTrace();
            return keys;
        }
        if (env.rawget("preset_keys").istable())
            keys.setmetamethod("__index", env.get("preset_keys").opttable(new LuaTable()));
        return keys;
    }

    public static String getActionLabel(String key, String def) {
        LuaValue action = mGlobals.get("action_labels");
        if (!action.istable())
            return def;
        return action.get(key).optjstring(def);
    }

    public static int getDialogTheme() {
        if ((LuaApplication.getInstance().getResources().getConfiguration().uiMode & UI_MODE_NIGHT_MASK) == UI_MODE_NIGHT_YES) {
            return android.R.style.Theme_DeviceDefault_Dialog_Alert;
        } else {
            return android.R.style.Theme_DeviceDefault_Light_Dialog_Alert;
        }
    }

    public static String getKeyboard(String id) {
        String theme = Config.getTheme();
        return KeyboardResolver.resolve(new File(Config.getThemeDir(theme)), id, Config.getKeyboardState(),
                Config.getKeyboardPreference(theme, id, Config.getKeyboardState()),
                mGlobals == null ? LuaValue.NIL : mGlobals.get("get_keyboard"), getKeyboardAlphabet(id)).id;
    }

    public static String getKeyboardAlphabet(String schema) {
        TrimeService service = TrimeService.getInstance();
        synchronized (Rime.class) {
            boolean ready = service != null && service.getRime() != null && service.getRime().isReady();
            return KeyboardResolver.alphabet(schema, new File(Config.getUserDataDir()), DataManager.getSharedDataDir(), ready);
        }
    }

    public static int loadSound(String soundPath) {
        Log.w("theme", "loadSound: " + soundPath);
        if (mSoundPool == null) {
            AudioAttributes attributes = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA) // 提示音类型
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build();
            mSoundPool = new SoundPool.Builder()
                    .setMaxStreams(5) // 允许同时播放 5 个声音（防止连打时截断）
                    .setAudioAttributes(attributes)
                    .build();
            mSoundPool.setOnLoadCompleteListener(new SoundPool.OnLoadCompleteListener() {
                @Override
                public void onLoadComplete(SoundPool soundPool, int sampleId, int status) {
                    //if (status != 0) {
                    // status 为 0 表示成功，非 0 表示失败
                    Log.e("SoundHelper", "加载失败！ID: " + sampleId + " 状态码: " + status);
                    //}
                }
            });
        }
        // 检查文件是否存在
        java.io.File file = new java.io.File(soundPath);
        if (!file.exists()) {
            Log.e("SoundHelper", "文件根本不存在: " + soundPath);
            return -1;
        }
        return mSoundPool.load(soundPath, 1);
    }

    public static void play(int soundId) {
        if (mSoundPool != null && soundId > 0) {
            // 参数依次为：左声道、右声道、优先级、循环、速率
            mSoundPool.play(soundId, 1.0f, 1.0f, 1, 0, 1.0f);
        }
    }

    public static void clearSound() {
        if (mSoundPool != null) {
            mSoundPool.release();
            mSoundPool = null;
        }
    }

    public static Object callFunction(String s, Object... args) {
        if (mGlobals == null)
            return null;
        LuaValue f = mGlobals.get(s);
        if (f.isfunction()) {
            return f.jcall(args);
        }
        return null;
    }


    private static void loadAiClient() {
        mAiClient = null;
        LuaValue aiConfig = mGlobals.get("ai_config");
        if (aiConfig.istable()) {
            LuaValue base_url = aiConfig.get("base_url");
            if (!base_url.isstring() || base_url.length() == 0)
                return;
            LuaValue model = aiConfig.get("model");
            if (!model.isstring() || model.length() == 0)
                return;
            LuaValue key = aiConfig.get("key");
            if (!key.isstring() || key.length() == 0)
                return;
            LuaValue mSystemPrompt = aiConfig.get("system_prompt");
            LuaValue mExtraParams = aiConfig.get("extra_params");

            mAiClient = new AiClient(base_url.tojstring(), key.tojstring());
            mAiClient.setModel(model.tojstring());
            if (mSystemPrompt.isstring() && mSystemPrompt.length() > 0) {
                mAiClient.setSystemPrompt(mSystemPrompt.tojstring());
            }
            if (mExtraParams.isstring()) {
                mAiClient.setExtraParams(mExtraParams.tojstring());
            } else if (mExtraParams.istable()) {
                mAiClient.setExtraParams(org.luaj.android.json.encode(mExtraParams));
            }
        }
    }

    private static void loadAsrClient() {
        mAsrClient = null;
        LuaValue aiConfig = mGlobals.get("asr_config");
        if (aiConfig.istable()) {
            LuaValue base_url = aiConfig.get("base_url");
            if (!base_url.isstring() || base_url.length() == 0)
                return;
            LuaValue model = aiConfig.get("model");
            if (!model.isstring() || model.length() == 0)
                return;
            LuaValue key = aiConfig.get("key");
            if (!key.isstring() || key.length() == 0)
                return;
            LuaValue mSystemPrompt = aiConfig.get("system_prompt");
            LuaValue mPrompt = aiConfig.get("prompt");
            LuaValue mExtraParams = aiConfig.get("extra_params");

            mAsrClient = new AiClient(base_url.tojstring(), key.tojstring());
            mAsrClient.setModel(model.tojstring());
            if (mPrompt.isstring() && mPrompt.length() > 0) {
                mAsrClient.setPrompt(mPrompt.tojstring());
            }
            if (mSystemPrompt.isstring() && mSystemPrompt.length() > 0) {
                mAsrClient.setSystemPrompt(mSystemPrompt.tojstring());
            }
            if (mExtraParams.isstring()) {
                mAsrClient.setExtraParams(mExtraParams.tojstring());
            } else if (mExtraParams.istable()) {
                mAsrClient.setExtraParams(org.luaj.android.json.encode(mExtraParams));
            }
        }
    }

    private static void loadHandwritingClient() {
        mHandwritingClient = null;
        LuaValue config = mGlobals.get("ahw_config");
        if (!config.istable()) return;
        LuaValue baseUrl = config.get("base_url"), model = config.get("model"), key = config.get("key");
        if (!baseUrl.isstring() || baseUrl.length() == 0 || !model.isstring() || model.length() == 0
                || !key.isstring() || key.length() == 0) return;
        mHandwritingClient = new AiClient(baseUrl.tojstring(), key.tojstring());
        mHandwritingClient.setModel(model.tojstring());
        LuaValue prompt = config.get("prompt"), system = config.get("system_prompt"), extra = config.get("extra_params");
        if (prompt.isstring() && prompt.length() > 0) mHandwritingClient.setPrompt(prompt.tojstring());
        if (system.isstring() && system.length() > 0) mHandwritingClient.setSystemPrompt(system.tojstring());
        if (extra.isstring()) mHandwritingClient.setExtraParams(extra.tojstring());
        else if (extra.istable()) mHandwritingClient.setExtraParams(org.luaj.android.json.encode(extra));
    }

    public static AiClient getAiClient() {
        return mAiClient;
    }

    public static AiClient getAsrClient() {
        return mAsrClient;
    }

    /** Dedicated multimodal client for handwriting; never falls back to the chat client. */
    public static AiClient getHandwritingClient() {
        return mHandwritingClient;
    }
}
