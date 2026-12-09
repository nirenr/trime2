/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.osfans.trime.dialog;

import android.app.AlertDialog;
import android.app.Dialog;
import android.os.IBinder;
import android.view.Window;
import android.view.WindowManager;
import com.androlua.LuaApplication;
import com.osfans.trime.Config;
import com.osfans.trime.KeyboardState;
import com.osfans.trime.TrimeService;
import com.osfans.trime.core.Rime;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import org.luaj.lib.ResourceFinder;

/** Shared window handling and immediate selection for the three appearance dialogs. */
final class AppearanceDialogSupport {
    private AppearanceDialogSupport() {}

    interface OnSelect {
        void select(int index);
    }

    static void choices(AlertDialog.Builder builder, String[] labels, int checked, OnSelect onSelect) {
        builder.setSingleChoiceItems(labels, checked, (dialog, index) -> {
            if (index < 0 || index >= labels.length) return;
            dialog.dismiss();
            onSelect.select(index);
        });
    }

    enum Target { THEME, STYLE, KEYBOARD }

    private static String currentValue(Target target, String schema) {
        switch (target) {
            case THEME: return Config.getTheme();
            case STYLE: return Config.getStyle();
            default: return Config.getKeyboard(schema);
        }
    }

    static void apply(Target target, KeyboardState state, String schema, Runnable change, Runnable onChanged) {
        String activeSchema = Rime.getCurrentRimeSchema();
        String before = currentValue(target, activeSchema);
        change.run();
        TrimeService service = TrimeService.getInstance();
        boolean editingActive = state == Config.getKeyboardState()
                && (target != Target.KEYBOARD || java.util.Objects.equals(schema, activeSchema));
        if (service != null && (editingActive
                || !java.util.Objects.equals(before, currentValue(target, activeSchema)))) {
            switch (target) {
                case THEME: service.reloadTheme(true); break;
                case STYLE: service.reloadStyle(); break;
                case KEYBOARD: service.setKeyboard(Config.getKeyboard()); break;
            }
        }
        if (onChanged != null) onChanged.run();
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
                    // The caller reports a missing resource with its theme ID.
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

    static void show(Dialog dialog, IBinder token) {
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
