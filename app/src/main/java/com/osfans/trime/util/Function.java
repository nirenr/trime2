/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.util;

import static android.content.Intent.FLAG_ACTIVITY_NEW_TASK;

import android.annotation.TargetApi;
import android.app.AlertDialog;
import android.app.SearchManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.icu.util.Calendar;
import android.icu.util.ULocale;
import android.net.Uri;
import android.os.Build.*;
import android.preference.PreferenceManager;
import android.text.TextUtils;
import android.util.Log;
import android.util.SparseArray;
import android.view.ActionMode;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Toast;

import com.androlua.LuaApplication;
import com.osfans.trime.AiClient;
import com.osfans.trime.BuildConfig;
import com.osfans.trime.Config;
import com.osfans.trime.PrefLauncher;
import com.osfans.trime.TrimeService;
import com.osfans.trime.VivoGpt;
import com.osfans.trime.core.DataManager;
import com.osfans.trime.core.Rime;
import com.osfans.trime.dialog.DeployDialog;
import com.osfans.trime.theme.ThemeManager;

import org.luaj.LuaTable;

import java.io.File;
import java.text.FieldPosition;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 實現打開指定程序、打開 輸入法全局設置對話框等功能
 */
public class Function {
    private static String TAG = Function.class.getSimpleName();
    private static SparseArray<String> sApplicationLaunchKeyCategories;

    static {
        sApplicationLaunchKeyCategories = new SparseArray<String>();
        sApplicationLaunchKeyCategories.append(
                KeyEvent.KEYCODE_EXPLORER, "android.intent.category.APP_BROWSER");
        sApplicationLaunchKeyCategories.append(
                KeyEvent.KEYCODE_ENVELOPE, "android.intent.category.APP_EMAIL");
        sApplicationLaunchKeyCategories.append(207, "android.intent.category.APP_CONTACTS");
        sApplicationLaunchKeyCategories.append(208, "android.intent.category.APP_CALENDAR");
        sApplicationLaunchKeyCategories.append(209, "android.intent.category.APP_EMAIL");
        sApplicationLaunchKeyCategories.append(210, "android.intent.category.APP_CALCULATOR");
    }

    @TargetApi(VERSION_CODES.ICE_CREAM_SANDWICH_MR1)
    public static boolean openCategory(Context context, int keyCode) {
        String category = sApplicationLaunchKeyCategories.get(keyCode);
        if (category != null) {
            Intent intent = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, category);
            intent.setFlags(FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_HISTORY);
            try {
                context.startActivity(intent);
            } catch (Exception ex) {
                Log.e(TAG, "Start Activity Exception" + ex);
            }
            return true;
        }
        return false;
    }

    private static void startIntent(Context context, String arg) {
        Intent intent;
        try {
            if (arg.indexOf(':') >= 0) {
                // The argument is a URI.  Fully parse it, and use that result
                // to fill in any data not specified so far.
                intent = Intent.parseUri(arg, Intent.URI_INTENT_SCHEME);
            } else if (arg.indexOf('/') >= 0) {
                // The argument is a component name.  Build an Intent to launch
                // it.
                intent = new Intent(Intent.ACTION_MAIN);
                intent.addCategory(Intent.CATEGORY_LAUNCHER);
                intent.setComponent(ComponentName.unflattenFromString(arg));
            } else {
                // Assume the argument is a package name.
                intent = context.getPackageManager().getLaunchIntentForPackage(arg);
            }
            intent.setFlags(FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_HISTORY);
            context.startActivity(intent);
        } catch (Exception ex) {
            Log.e(TAG, "Start Activity Exception" + ex);
        }
    }

    private static void startIntent(Context context, String action, String arg) {
        action = "android.intent.action." + action.toUpperCase(Locale.getDefault());
        try {
            Intent intent = new Intent(action);
            switch (action) {
                case Intent.ACTION_WEB_SEARCH:
                case Intent.ACTION_SEARCH:
                    if (arg.startsWith("http")) { //web_search無法直接打開網址
                        startIntent(context, arg);
                        return;
                    }
                    intent.putExtra(SearchManager.QUERY, arg);
                    break;
                case Intent.ACTION_SEND: //分享文本
                    intent.setType("text/plain");
                    intent.putExtra(Intent.EXTRA_TEXT, arg);
                    break;
                default:
                    if (!TextUtils.isEmpty(arg)) intent.setData(Uri.parse(arg));
                    break;
            }
            intent.setFlags(FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_HISTORY);
            context.startActivity(intent);
        } catch (Exception ex) {
            Log.e(TAG, "Start Activity Exception" + ex);
        }
    }


    public static String getDate(String option) {
        String s = "";
        String locale = "";
        if (option.contains("@")) {
            String[] ss = option.split(" ", 2);
            if (ss.length == 2 && ss[0].contains("@")) {
                locale = ss[0];
                option = ss[1];
            } else if (ss.length == 1) {
                locale = ss[0];
                option = "";
            }
        }
        if (VERSION.SDK_INT >= VERSION_CODES.N && !TextUtils.isEmpty(locale)) {
            ULocale ul = new ULocale(locale);
            Calendar cc = Calendar.getInstance(ul);
            android.icu.text.DateFormat df;
            if (TextUtils.isEmpty(option)) {
                df = android.icu.text.DateFormat.getDateInstance(android.icu.text.DateFormat.LONG, ul);
            } else {
                df = new android.icu.text.SimpleDateFormat(option, ul);
            }
            s = df.format(cc, new StringBuffer(256), new FieldPosition(0)).toString();
        } else {
            s = new SimpleDateFormat(option, Locale.getDefault()).format(new Date()); //時間
        }
        return s;
    }

    public static boolean setAll(SharedPreferences preferences, Map<String, Object> map) {
        Set<Map.Entry<String, Object>> sets = map.entrySet();
        SharedPreferences.Editor editor = preferences.edit();
        for (Map.Entry<String, Object> entry : sets) {
            String key = entry.getKey();
            Object newValue = entry.getValue();
            if (newValue instanceof String)
                editor.putString(key, (String) newValue);
            else if (newValue instanceof Integer)
                editor.putInt(key, (Integer) newValue);
            else if (newValue instanceof Long)
                editor.putLong(key, (Long) newValue);
            else if (newValue instanceof Float)
                editor.putFloat(key, (Float) newValue);
            else if (newValue instanceof Set)
                editor.putStringSet(key, (Set<String>) newValue);
            else if (newValue instanceof Boolean)
                editor.putBoolean(key, (Boolean) newValue);
        }
        return editor.commit();
    }

    public static String getVersion(Context context) {
        try {
            return context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return null;
        }
    }

    public static boolean isAppAvailable(Context context, String app) {
        final PackageManager packageManager = context.getPackageManager();
        List<PackageInfo> pinfo = packageManager.getInstalledPackages(0);
        if (pinfo != null) {
            for (int i = 0; i < pinfo.size(); i++) {
                String pn = pinfo.get(i).packageName;
                if (pn.equals(app)) {
                    return true;
                }
            }
        }
        return false;
    }

    public static SharedPreferences getPref(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context);
    }

    public static boolean isDiffVer(Context context) {
        String version = getVersion(context);
        SharedPreferences pref = PreferenceManager.getDefaultSharedPreferences(context);
        String pref_ver = pref.getString("version_name", "");
        boolean isDiff = !version.contentEquals(pref_ver);
        if (isDiff) {
            SharedPreferences.Editor edit = pref.edit();
            edit.putString("version_name", version);
            edit.apply();
        }
        return isDiff;
    }

    public static void printStackTrace(String text) {
        if (!BuildConfig.DEBUG)
            return;
        try {
            throw new RuntimeException(text + "");
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public static String getUserDataDir(Context context) {
        return DataManager.getUserDataDir().getAbsolutePath();
    }

    public static String handle(TrimeService context, String command, Object... option) {
        String s = null;
        if (command == null)
            return s;
        String path = Config.getScriptsPath(command);
        Log.w(TAG, "handle: " + path);
        if (new File(path).exists()) {
            Object ret = context.doFile(path, option);
            if (ret == null)
                return null;
            if (ret instanceof LuaTable) {
                context.setCandidates(new ArrayList<String>((Collection<? extends String>) ((LuaTable) ret).checktable().values()));
                return null;
            }
            return ret.toString();
        }
        return handle(context, command, "");
    }

    public static String handle(TrimeService context, String command, String option) {
        String s = null;
        if (command == null)
            return s;
        String path = Config.getScriptsPath(command);
        Log.w(TAG, "handle: " + path);
        if (new File(path).exists()) {
            Object ret = context.doFile(path, option);
            if (ret == null)
                return null;
            if (ret instanceof LuaTable) {
                //context.setCandidates(new ArrayList<String>(((LuaTable) ret).values()));
                return null;
            }
            return ret.toString();
        }
        switch (command) {
            case "gpt":
            case "gpt1":
            case "gpt2": {
                if (TextUtils.isEmpty(option)) {
                    Toast.makeText(context, "输入内容不能为空，请输入一些文字后重试", Toast.LENGTH_SHORT).show();
                    return null;
                }
                AiResultDialog.start(context, command, option);
                break;
            }
            case "gpt3": {
                if (TextUtils.isEmpty(option)) {
                    Toast.makeText(context, "输入内容不能为空，请输入一些文字后重试", Toast.LENGTH_SHORT).show();
                    return null;
                }
                Toast.makeText(context, "正在生成，请稍后...", Toast.LENGTH_SHORT).show();
                AiClient aiClient = ThemeManager.getAiClient();
                if (aiClient != null) {
                    aiClient.chat(option, new AiClient.AiCallback() {
                        @Override
                        public void onSuccess(String result) {
                            if (!context.isInputViewShown())
                                return;
                            context.commitTextAndClearComposition(result);
                        }

                        @Override
                        public void onFailure(Exception e) {
                            Toast.makeText(context,e.getMessage(),Toast.LENGTH_SHORT).show();
                        }
                    });
                    break;
                }

                VivoGpt.gpt(option, new HttpUtil.HttpCallback() {
                    @Override
                    public void onDone(HttpUtil.HttpResult result) {
                        context.getHandler().post(new Runnable() {
                            @Override
                            public void run() {
                                if (result == null) {
                                    Toast.makeText(context, "生成完成。", Toast.LENGTH_SHORT).show();
                                    return;
                                }
                                if (!context.isInputViewShown())
                                    return;
                                context.commitTextAndClearComposition(result.text);
                            }
                        });
                    }
                });
                break;
            }
            case "date":
                s = getDate(option);
                break;
            case "run":
                if (option.startsWith("http")) {
                    try {
                        context.startActivity(new Intent(Intent.ACTION_VIEW).addFlags(FLAG_ACTIVITY_NEW_TASK).setData(Uri.parse(option)));
                    } catch (Exception e) {
                        Log.w(TAG, "handle: " + option);
                        e.printStackTrace();
                        Toast.makeText(context, e.toString(), Toast.LENGTH_SHORT).show();
                    }
                    break;
                }
                startIntent(context, option); //啓動程序
                break;
            case "deploy":
                new DeployDialog(context).show(context.getToken());
                break;
            case "sync":
                com.osfans.trime.dialog.UserDataSyncDialog.show(context);
                break;
            case "broadcast":
                if(option.equals("com.osfans.trime.action.SYNC_USER_DATA")){
                    com.osfans.trime.dialog.UserDataSyncDialog.show(context);
                } else if (option.equals("com.osfans.trime.action.DEPLOY"))
                    new DeployDialog(context).show(context.getToken());
                else
                    context.sendBroadcast(new Intent(option)); //廣播
                break;
            case "add_phrase":
                TrimeService.getInstance().addPhrase(option); //新建短语
                Toast.makeText(context, "已添加到短语 " + option, Toast.LENGTH_SHORT).show();
                break;
            case "commit":
                s = option;
                break;
            default:
                startIntent(context, command, option); //其他intent
                break;
        }
        return s;
    }

    public static void showPrefDialog(Context trimeService) {
        Intent intent = new Intent(trimeService, PrefLauncher.class)
                .setAction(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .addFlags(FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        trimeService.startActivity(intent);
    }

    public static void saveString(Context context, String id, String s) {
        getPref(context).edit().putString(id, s).apply();
    }

    public static String loadString(Context context, String id, String def) {
        return getPref(context).getString(id, def);
    }

    public static void saveBoolean(Context context, String id, boolean s) {
        getPref(context).edit().putBoolean(id, s).apply();
    }

    public static boolean loadBoolean(Context context, String id, boolean def) {
        return getPref(context).getBoolean(id, def);
    }
}
