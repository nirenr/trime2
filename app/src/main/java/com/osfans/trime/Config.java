/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime;

import static android.content.res.Configuration.ORIENTATION_LANDSCAPE;
import static android.content.res.Configuration.UI_MODE_NIGHT_MASK;
import static android.content.res.Configuration.UI_MODE_NIGHT_YES;

import android.content.SharedPreferences;
import android.os.Build;
import android.os.Environment;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;

import com.androlua.LuaApplication;
import com.osfans.trime.core.Rime;
import com.osfans.trime.theme.ThemeManager;
import com.osfans.trime.util.Function;

import java.io.File;
import java.io.FilenameFilter;
import java.io.IOException;

public class Config {
    public static final String CLOUD_INPUT_OPTION = "cloud_input";
    public static boolean isCloudInput() { return Function.loadBoolean(LuaApplication.getInstance(), CLOUD_INPUT_OPTION, false); }
    public static void setCloudInput(boolean enabled) { Function.saveBoolean(LuaApplication.getInstance(), CLOUD_INPUT_OPTION, enabled); }
    public static final String AI_CLOUD_INPUT_OPTION = "ai_cloud_input";
    public static boolean isAiCloudInput() { return Function.loadBoolean(LuaApplication.getInstance(), AI_CLOUD_INPUT_OPTION, false); }
    public static void setAiCloudInput(boolean enabled) { Function.saveBoolean(LuaApplication.getInstance(), AI_CLOUD_INPUT_OPTION, enabled); }
    public static final String CLOUD_HISTORY_OPTION = "cloud_history";
    public static boolean isCloudHistory() { return Function.loadBoolean(LuaApplication.getInstance(), CLOUD_HISTORY_OPTION, false); }
    public static void setCloudHistory(boolean enabled) { Function.saveBoolean(LuaApplication.getInstance(), CLOUD_HISTORY_OPTION, enabled); }
    public static boolean isKeyboardEffectToggle(String name) {
        return com.osfans.trime.keyboard.KeyboardEffectConfig.index(name)>=0;
    }
    public static boolean getKeyboardEffectEnabled(String name, boolean styleDefault) {
        return isKeyboardEffectToggle(name) && Function.loadBoolean(LuaApplication.getInstance(), name, styleDefault);
    }
    public static void setKeyboardEffectEnabled(String name, boolean enabled) {
        if (isKeyboardEffectToggle(name)) Function.saveBoolean(LuaApplication.getInstance(), name, enabled);
    }
    public static boolean isKeyboardEffectEnabled(String name) {
        return getKeyboardEffectEnabled(name,com.osfans.trime.keyboard.KeyboardEffectConfig.defaultEnabled(ThemeManager.getStyle().getTable(),name));
    }

    private static String mGroup = null;
    public static final String PREF_FORCE_RIME_STATE = "force_rime_state_management";
    private static volatile Boolean forceRimeState;

    public static boolean isForceRimeStateManagement() {
        if (forceRimeState == null) {
            synchronized (Config.class) {
                if (forceRimeState == null) forceRimeState = Function.loadBoolean(
                        LuaApplication.getInstance(), PREF_FORCE_RIME_STATE, false);
            }
        }
        return forceRimeState;
    }

    public static void setForceRimeStateManagement(boolean enabled) {
        forceRimeState = enabled;
        Function.saveBoolean(LuaApplication.getInstance(), PREF_FORCE_RIME_STATE, enabled);
    }

    /** Runtime options always disable a feature; forced mode also overrides the style's off state. */
    public static boolean isStyleStateEnabled(boolean enabledByStyle, boolean disabledByRime) {
        return !disabledByRime && (isForceRimeStateManagement() || enabledByStyle);
    }


    public static boolean isSpeakKeyLabel() {
        return false;
    }


    public static String getDataDir() {
        File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), "rime");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        File noMedia = new File(dir, ".nomedia");
        if (dir.isDirectory() && !noMedia.exists()) {
            try {
                noMedia.createNewFile();
            } catch (IOException | SecurityException e) {
                // Retry on the next access, for example after storage permission is granted.
                Log.w("Config", "Unable to create Rime .nomedia file", e);
            }
        }
        return dir.getAbsolutePath();
    }

    public static String getGroup() {
        if (mGroup == null)
            mGroup = Function.loadString(LuaApplication.getInstance(), "select_schema_group", "default");
        return mGroup;
    }

    public static String getUserDataDir() {
        File dir = new File(getDataDir(), "schemas/" + getGroup());
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir.getAbsolutePath();
    }

    public static String getScriptsDir() {
        File dir = new File(getDataDir(), "scripts");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir.getAbsolutePath();
    }

    public static String getScriptsPath(String name) {
        File f = new File(getThemeDir(getTheme()), "scripts/" + name);
        if (f.exists())
            return f.getAbsolutePath();
        return new File(getScriptsDir(), name).getAbsolutePath();
    }

    public static String[] getGroups() {
        File dir = new File(getDataDir(), "schemas");
        String[] list = dir.list();
        if (list == null)
            list = new String[0];
        return list;
    }

    public static void setGroup(String s) {
        mGroup = s;
        Function.saveString(LuaApplication.getInstance(), "select_schema_group", s);
    }

    public static String getTheme() {
        return getTheme(getKeyboardState());
    }

    public static String getTheme(KeyboardState state) {
        return getStateString("theme", state, "default");
    }

    public static void setTheme(String s) {
        setTheme(s, getKeyboardState());
    }

    public static void setTheme(String s, KeyboardState state) {
        Function.saveString(LuaApplication.getInstance(), state.key("theme"), s);
    }

    public static void clearTheme(KeyboardState state) {
        Function.getPref(LuaApplication.getInstance()).edit().remove(state.key("theme")).apply();
    }

    public static boolean hasThemeOverride(KeyboardState state) {
        return Function.getPref(LuaApplication.getInstance()).contains(state.key("theme"));
    }

    public static KeyboardState getKeyboardState() {
        TrimeService service = TrimeService.getInstance();
        // The IME service receives onConfigurationChanged and updates its
        // orientation before reloading the theme. Application resources can
        // briefly lag that callback, which would resolve the portrait theme,
        // keyboard cache and geometry while the host is already landscape.
        boolean landscape = service != null
                ? service.isLandscape()
                : LuaApplication.getInstance().getResources().getConfiguration().orientation == ORIENTATION_LANDSCAPE;
        return KeyboardState.of(
                landscape,
                isFloatMode(), isSmallMode());
    }

    private static String getStateString(String key, KeyboardState state, String fallback) {
        SharedPreferences preferences = Function.getPref(LuaApplication.getInstance());
        for (KeyboardState candidate = state; candidate != null; candidate = candidate.fallback()) {
            String value = preferences.getString(candidate.key(key), null);
            if (value != null) return value;
        }
        return fallback;
    }

    public static String getThemeDir() {
        File dir = new File(getDataDir(), "themes");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir.getAbsolutePath();
    }

    public static String getThemeDir(String s) {
        File dir = new File(getThemeDir(), s);
        return dir.getAbsolutePath();
    }

    public static String getThemePath(String s) {
        File dir = new File(getThemeDir(getTheme()), s);
        return dir.getAbsolutePath();
    }

    public static String getThemePath(String d, String s) {
        File dir = new File(getThemeDir(d), s);
        return dir.getAbsolutePath();
    }

    public static String getKeyboardDir() {
        File dir = new File(getThemeDir(getTheme()), "keyboards");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir.getAbsolutePath();
    }

    public static String[] getStyles() {
        return getStyles(getKeyboardState());
    }

    public static String[] getStyles(KeyboardState state) {
        File dir = new File(getThemeDir(getTheme(state)), "styles");
        String[] list = dir.list(new FilenameFilter() {
            @Override
            public boolean accept(File dir, String name) {
                return new File(dir, name + "/main.lua").exists();
            }
        });
        if (list == null)
            list = new String[0];

        return list;
    }

    public static String getStyleKey(String s) {
        return getStyleKey(s, getKeyboardState());
    }

    public static String getStyleKey(String theme, KeyboardState state) {
        return state.key(theme + (isNightMode() ? "_style_night" : "_style"));
    }

    private static boolean isNightMode() {
        TrimeService service = TrimeService.getInstance();
        int mode = (service == null ? LuaApplication.getInstance().getResources()
                : service.getResources()).getConfiguration().uiMode;
        return (mode & UI_MODE_NIGHT_MASK) == UI_MODE_NIGHT_YES;
    }

    public static String getStyleKey() {
        return getStyleKey(getTheme());
    }

    public static void setStyle(String s) {
        setStyle(s, getKeyboardState());
    }

    public static void setStyle(String s, KeyboardState state) {
        Function.saveString(LuaApplication.getInstance(), getStyleKey(getTheme(state), state), s);
    }

    public static void clearStyle(KeyboardState state) {
        Function.getPref(LuaApplication.getInstance()).edit().remove(getStyleKey(getTheme(state), state)).apply();
    }

    public static boolean hasStyleOverride(KeyboardState state) {
        return Function.getPref(LuaApplication.getInstance()).contains(getStyleKey(getTheme(state), state));
    }

    public static String getStyle() {
        return getStyle(getKeyboardState());
    }

    public static String getStyle(KeyboardState state) {
        String theme = getTheme(state);
        return getStyle(theme, state, ThemeManager.getDefaultStyle(theme));
    }

    public static String getStyle(String theme, KeyboardState state, String fallback) {
        SharedPreferences preferences = Function.getPref(LuaApplication.getInstance());
        for (KeyboardState candidate = state; candidate != null; candidate = candidate.fallback()) {
            String value;
            if (isNightMode()) {
                value = preferences.getString(candidate.key(theme + "_style_night"), null);
                if (value != null) return value;
            }
            value = preferences.getString(candidate.key(theme + "_style"), null);
            if (value != null) return value;
        }
        return fallback;
    }

    public static String getStyleDir() {
        File dir = new File(getThemeDir(getTheme()), "styles");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir.getAbsolutePath();
    }

    public static String getStyleDir(String s) {
        File dir = new File(getStyleDir(), s);
        return dir.getAbsolutePath();
    }

    public static String getStylePath(String d, String s) {
        File dir = new File(getStyleDir(d), s);
        return dir.getAbsolutePath();
    }

    public static String getStylePath(String s) {
        File dir = new File(getStyleDir(getStyle()), s);
        return dir.getAbsolutePath();
    }
    public static int getDialogTheme(){
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP_MR1) {
            return android.R.style.Theme_Material_Dialog;
        }
        if ((LuaApplication.getInstance().getResources().getConfiguration().uiMode & UI_MODE_NIGHT_MASK) == UI_MODE_NIGHT_YES) {
            return android.R.style.Theme_DeviceDefault_Dialog_Alert;
        } else {
            return android.R.style.Theme_DeviceDefault_Light_Dialog_Alert;
        }
    }

    public static String[] getThemes() {
        File dir = new File(getThemeDir());
        String[] list = dir.list(new FilenameFilter() {
            @Override
            public boolean accept(File dir, String name) {
                return new File(dir, name + "/main.lua").exists();
            }
        });
        if (list == null)
            list = new String[0];
        return list;
    }

    public static String getImagePath(String s) {
        return new File(getThemeDir(getTheme()), "images/" + s).getAbsolutePath();
    }

    /** 查找配色媒体：保留旧版相对路径，再查找配色专用媒体目录，最后回退主题。 */
    public static File findStyleMedia(String name, String folder) {
        String loadedStyle = ThemeManager.getLoadedStyleName();
        if (TextUtils.isEmpty(loadedStyle)) loadedStyle = getStyle();
        String loadedTheme = ThemeManager.getLoadedThemeName();
        if (TextUtils.isEmpty(loadedTheme)) loadedTheme = getTheme();
        return com.osfans.trime.theme.MediaResourcePaths.find(
                new File(getThemeDir(loadedTheme), "styles/" + loadedStyle),
                new File(getThemeDir(loadedTheme), folder), folder, name);
    }

    public static String findImagePath(String s) {
        File file = findStyleMedia(s, "images");
        if (file != null) return file.getAbsolutePath();
        file = new File(getDataDir(), "images/" + s);
        return file.isFile() ? file.getAbsolutePath() : "";
    }

    public static String getSoundPath(String s) {
        return new File(getThemeDir(getTheme()), "sounds/" + s).getAbsolutePath();
    }

    public static String getFontPath(String s) {
        String loadedTheme = ThemeManager.getLoadedThemeName();
        if (TextUtils.isEmpty(loadedTheme)) loadedTheme = getTheme();
        String loadedStyle = ThemeManager.getLoadedStyleName();
        if (TextUtils.isEmpty(loadedStyle)) loadedStyle = getStyle();
        File f = new File(getThemeDir(loadedTheme), "styles/" + loadedStyle + "/" + s);
        if (f.exists())
            return f.getAbsolutePath();
        f = new File(getThemeDir(loadedTheme), "fonts/" + s);
        if (f.exists())
            return f.getAbsolutePath();
        f = new File(getDataDir(), "fonts/" + s);
        if (f.exists())
            return f.getAbsolutePath();
        return "null";
    }

    public static String getKeyboard() {
        return getKeyboard(Rime.getCurrentRimeSchema());
    }

    public static String getKeyboard(String id) {
        return getKeyboard(id, getKeyboardState());
    }

    public static String getKeyboard(String id, KeyboardState state) {
        return getKeyboard(getTheme(state), id, state);
    }

    public static String getKeyboard(String theme, String id, KeyboardState state) {
        try {
            String assigned = com.osfans.trime.theme.SchemaKeyboardConfig.resolve(
                    new File(getThemeDir(theme)), id, state);
            if (assigned != null) return assigned;
        } catch (IOException e) {
            Log.w("Config", "Unable to read theme schema keyboards", e);
        }
        String preferred = getKeyboardPreference(theme, id, state);
        return preferred.isEmpty() || com.osfans.trime.theme.KeyboardCatalog.isLockable(new File(getThemeDir(theme)), preferred) ? preferred : "";
    }

    public static String getKeyboardPreference(String theme, String id, KeyboardState state) {
        return getStateString(theme + "_" + id + "_keyboard", state, "");
    }

    public static void setKeyboard(String s) {
        setKeyboard(s, getKeyboardState());
    }

    public static void setKeyboard(String s, KeyboardState state) {
        setKeyboard(Rime.getCurrentRimeSchema(), s, state);
    }

    public static void setKeyboard(String id, String s) {
        setKeyboard(id, s, getKeyboardState());
    }

    public static void setKeyboard(String id, String s, KeyboardState state) {
        Function.saveString(LuaApplication.getInstance(), state.key(getTheme(state) + "_" + id + "_keyboard"), s);
    }

    public static void clearKeyboard(KeyboardState state) {
        clearKeyboard(Rime.getCurrentRimeSchema(), state);
    }

    public static void clearKeyboard(String id, KeyboardState state) {
        clearKeyboard(getTheme(state), id, state);
    }

    public static void clearKeyboard(String theme, String id, KeyboardState state) {
        String key = theme + "_" + id + "_keyboard";
        Function.getPref(LuaApplication.getInstance()).edit().remove(state.key(key)).apply();
    }

    public static boolean hasKeyboardOverride(KeyboardState state) {
        return hasKeyboardOverride(Rime.getCurrentRimeSchema(), state);
    }

    public static boolean hasKeyboardOverride(String id, KeyboardState state) {
        String key = getTheme(state) + "_" + id + "_keyboard";
        return Function.getPref(LuaApplication.getInstance()).contains(state.key(key));
    }

    public static String[] getKeyboards() {
        return getKeyboards(getKeyboardState());
    }

    public static String[] getKeyboards(KeyboardState state) {
        String[] list = new File(getThemeDir(getTheme(state)), "keyboards").list(new FilenameFilter() {
            @Override
            public boolean accept(File dir, String name) {
                return name.endsWith(".lua") && !com.osfans.trime.editor.LuaPatchManager.isPatch(name);
            }
        });
        return list == null ? new String[0] : list;
    }


    public static String getKeyboardPath(String keyboardId) {
        return getKeyboardPath(keyboardId, getKeyboardState());
    }

    public static String getKeyboardPath(String keyboardId, KeyboardState state) {
        return new File(new File(getThemeDir(getTheme(state)), "keyboards"), keyboardId + ".lua").getAbsolutePath();
    }

    public static int getSmallModeGravity() {
        return Function.getPref(LuaApplication.getInstance()).getInt("small_mode_gravity", Gravity.LEFT);
    }

    public static void setSmallModeGravity(int g) {
        Function.getPref(LuaApplication.getInstance()).edit().putInt("small_mode_gravity", g).commit();
    }

    public static boolean isSmallMode() {
        return !isFloatMode() && Rime.getRimeOption("small_mode");
        //return Function.getPref(LuaApplication.getInstance()).getBoolean("small_mode", false)|| isFloatMode();
    }

    public static void setSmallMode(boolean b) {
        Function.getPref(LuaApplication.getInstance()).edit().putBoolean("small_mode", b).commit();
    }


    public static int getSmallModeWidth() {
        return getSmallModeWidth(TrimeService.getInstance().getMaxWidth());
    }

    public static int getSmallModeWidth(int availableWidth) {
        return Function.getPref(LuaApplication.getInstance()).getInt(getKey("small_mode_width"), Function.getPref(LuaApplication.getInstance()).getInt("small_mode_width", (int) (availableWidth * 0.8)));
    }

    public static void setSmallModeWidth(int w) {
        Function.getPref(LuaApplication.getInstance()).edit().putInt(getKey("small_mode_width"), w).commit();
    }

    public static void setFloatMode(boolean b) {
        Function.getPref(LuaApplication.getInstance()).edit().putBoolean("float_mode", b).commit();
    }

    public static boolean isFloatMode() {
        return Rime.getRimeOption("float_mode");
        //return Function.getPref(LuaApplication.getInstance()).getBoolean("float_mode", false);
    }

    public static void setFloatModeX(float x) {
        Function.getPref(LuaApplication.getInstance()).edit().putFloat(getKey("float_mode_x"), x).commit();
    }

    public static void setFloatModeY(float y) {
        Function.getPref(LuaApplication.getInstance()).edit().putFloat(getKey("float_mode_y"), y).commit();
    }

    public static float getFloatModeX() {
        return Function.getPref(LuaApplication.getInstance()).getFloat(getKey("float_mode_x"),  Function.getPref(LuaApplication.getInstance()).getFloat("float_mode_x", 0));
    }

    public static float getFloatModeY() {
        return Function.getPref(LuaApplication.getInstance()).getFloat(getKey("float_mode_y"), Function.getPref(LuaApplication.getInstance()).getFloat("float_mode_y", 0));
    }

    /** Clear geometry overrides for every mode, including the unsuffixed fallback values. */
    public static void resetKeyboardSize() {
        SharedPreferences.Editor edit = Function.getPref(LuaApplication.getInstance()).edit();
        for (String key : new String[]{"keyboard_height", "float_mode_y", "float_mode_x", "small_mode_width"}) {
            for (KeyboardState state : KeyboardState.values()) edit.remove(state.key(key));
        }
        edit.apply();
    }

    public static void setKeyboardHeightScale(float height) {
        height = getKeyboardHeightScale() * height;
        if (height < 0.5)
            height = 0.5f;
        else if (height > 2) {
            height = 2f;
        }
        Function.getPref(LuaApplication.getInstance()).edit().putFloat(getKey("keyboard_height"), height).commit();
    }

    public static float getKeyboardHeightScale() {
        TrimeService service = TrimeService.getInstance();
        int height = (service == null ? LuaApplication.getInstance().getResources()
                : service.getResources()).getDisplayMetrics().heightPixels;
        float scale = Function.getPref(LuaApplication.getInstance()).getFloat(getKey("keyboard_height"), Function.getPref(LuaApplication.getInstance()).getFloat("keyboard_height", 1f));
        if (Float.isNaN(scale) || Float.isInfinite(scale) || scale <= 0) scale = 1f;
        int raw=ThemeManager.getRawContentHeight();
        if(raw>0&&height>0&&raw*scale>height*0.95){
            return height*0.95f/raw;
        }
        return scale;
    }

    private static String getKey(String s) {
        return getKeyboardState().key(s);
    }
    private static boolean _hide_comment;
    public static void set_hide_comment(boolean b) {
        _hide_comment=b;
    }

    public static boolean is_hide_comment() {
        return _hide_comment;
    }

    private static boolean _hide_key_hint;
    public static void set_hide_key_hint(boolean b) {
        _hide_key_hint=b;
    }

    public static boolean is_hide_key_hint() {
        return _hide_key_hint;
    }

    // Runtime gates are separate from cached style settings; toggling never rewrites a style.
    private static volatile boolean vibrationDisabled;
    private static volatile boolean soundDisabled;

    /** Apply feedback switches immediately without changing the style's defaults. */
    public static void updateFeedbackOption(String option, boolean disabled) {
        if ("_disable_vibration".equals(option)) {
            vibrationDisabled = disabled;
        } else if ("_disable_sound".equals(option)) {
            soundDisabled = disabled;
        }
    }

    public static void resetFeedbackState() {
        setFeedbackDisabled(false, false);
    }

    public static void setFeedbackDisabled(boolean vibration, boolean sound) {
        vibrationDisabled = vibration;
        soundDisabled = sound;
    }

    public static boolean isVibrationDisabled() { return vibrationDisabled; }
    public static boolean isSoundDisabled() { return soundDisabled; }

    public static boolean isVibrationEnabled(boolean enabledByStyle) {
        return isStyleStateEnabled(enabledByStyle, vibrationDisabled);
    }

    public static boolean isSoundEnabled(boolean enabledByStyle) {
        return isStyleStateEnabled(enabledByStyle, soundDisabled);
    }

}
