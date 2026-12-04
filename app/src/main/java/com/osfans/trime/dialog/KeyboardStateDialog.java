/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.osfans.trime.dialog;

import android.app.AlertDialog;
import android.content.Context;
import android.os.IBinder;
import android.view.Window;
import android.view.WindowManager;
import com.androlua.LuaApplication;
import com.osfans.trime.Config;
import com.osfans.trime.KeyboardState;
import com.osfans.trime.TrimeService;
import com.osfans.trime.core.Rime;
import com.osfans.trime.theme.ThemeManager;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import org.luaj.lib.ResourceFinder;

/** Configure any state without changing the keyboard's current orientation or mode. */
public class KeyboardStateDialog {
    private final Context context;

    public KeyboardStateDialog(Context context) {
        this.context = context;
    }

    public void show() {
        show(null);
    }

    public void show(IBinder token) {
        KeyboardState[] states = KeyboardState.values();
        KeyboardState current = Config.getKeyboardState();
        String[] labels = new String[states.length];
        for (int i = 0; i < states.length; i++) {
            KeyboardState state = states[i];
            labels[i] = state.label + (state == current ? "（当前）" : "")
                    + "\n主题：" + Config.getTheme(state);
        }
        AlertDialog dialog = new AlertDialog.Builder(context, ThemeManager.getDialogTheme())
                .setTitle("主题与键盘 · 六种状态")
                .setItems(labels, (d, index) -> showState(states[index], token))
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        showWindow(dialog, token);
    }

    private void showState(KeyboardState state, IBinder token) {
        String keyboard = Config.getKeyboard(Rime.getCurrentRimeSchema(), state);
        String[] labels = {
                "键盘主题：" + Config.getTheme(state),
                "配色样式：" + Config.getStyle(state),
                "默认键盘：" + (keyboard.isEmpty() ? "自动匹配" : keyboard)
        };
        AlertDialog dialog = new AlertDialog.Builder(context, ThemeManager.getDialogTheme())
                .setTitle(state.label)
                .setItems(labels, (d, index) -> {
                    if (index == 0) new ThemeDialog(context, state).show(token);
                    else if (index == 1) new StyleDialog(context, state).show(token);
                    else new KeyboardDialog(context, state).show(token);
                })
                .setNeutralButton("返回六种状态", (d, which) -> show(token))
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        showWindow(dialog, token);
    }

    static void refreshKeyboard() {
        TrimeService service = TrimeService.getInstance();
        if (service != null) service.reloadTheme();
    }

    static ResourceFinder finder(String theme) {
        return new ResourceFinder() {
            @Override public InputStream findResource(String name) {
                if (name == null || name.isEmpty()) return null;
                try {
                    File file = new File(name);
                    if (file.isAbsolute() && file.isFile()) return new FileInputStream(file);
                    file = new File(Config.getThemeDir(theme), name);
                    if (file.isFile()) return new FileInputStream(file);
                    if (name.startsWith("themes/default/"))
                        return LuaApplication.getInstance().getAssets().open(name);
                } catch (Exception ignored) {
                    // The caller reports a missing resource with the corresponding theme ID.
                }
                return null;
            }

            @Override public String findFile(String name) {
                if (name == null || name.isEmpty()) return null;
                File file = new File(name);
                return file.isAbsolute() ? name : new File(Config.getThemeDir(theme), name).getAbsolutePath();
            }
        };
    }

    static void showWindow(AlertDialog dialog, IBinder token) {
        Window window = dialog.getWindow();
        if (token != null && window != null) {
            WindowManager.LayoutParams params = window.getAttributes();
            params.type = WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG;
            params.token = token;
            window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
            window.setAttributes(params);
        }
        dialog.show();
    }
}
