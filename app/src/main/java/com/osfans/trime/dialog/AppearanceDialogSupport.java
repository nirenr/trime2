/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.osfans.trime.dialog;

import android.app.AlertDialog;
import android.os.IBinder;
import android.view.Window;
import android.view.WindowManager;
import com.androlua.LuaApplication;
import com.osfans.trime.Config;
import com.osfans.trime.TrimeService;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import org.luaj.lib.ResourceFinder;

/** Shared window handling and pending selection for the three appearance dialogs. */
final class AppearanceDialogSupport {
    private AppearanceDialogSupport() {}

    interface OnSave {
        void save(int index);
    }

    static void choices(AlertDialog.Builder builder, String[] labels, int checked, OnSave onSave) {
        int[] pending = {checked};
        builder.setSingleChoiceItems(labels, checked, (dialog, index) -> pending[0] = index);
        builder.setPositiveButton("保存", (dialog, which) -> {
            if (pending[0] >= 0 && pending[0] < labels.length) onSave.save(pending[0]);
        });
    }

    static void refreshKeyboard(Runnable onSaved) {
        TrimeService service = TrimeService.getInstance();
        if (service != null) service.reloadTheme();
        if (onSaved != null) onSaved.run();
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

    static void show(AlertDialog dialog, IBinder token) {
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
