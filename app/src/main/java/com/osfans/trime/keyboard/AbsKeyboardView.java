/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.keyboard;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;

import com.osfans.trime.Key;
import com.osfans.trime.theme.ThemeManager;

import org.luaj.Globals;
import org.luaj.LuaTable;

public class AbsKeyboardView extends PercentKeyboardView{

    private final double mRowHeight;
    private final double mKeyWidth;
    private LuaTable mKeys;
    private LuaTable mLayout;

    public AbsKeyboardView(@NonNull Context context, Globals globals) {
        super(context,globals);
        this.globals = globals;
        String style = globals.get("style").optjstring("keyboard");
        long time=System.currentTimeMillis();
        setBackground(ThemeManager.getStyle().getBoolean("shared_background", false) ? null : ThemeManager.getStyle().getStyle(style).getBackground(0xffdddddd));
        LiquidGlassFrameLayout.configureBackdrop(this, ThemeManager.getStyle().getStyle(style));
        mRowHeight = globals.get("key_height").optdouble(10);
        mKeyWidth = globals.get("key_width").optdouble(20);
        loadRows();
        Log.w("RowKeyboardView", "init time: "+(System.currentTimeMillis()-time) );
    }

    private void loadRows() {
        mLayout = globals.get("layout").opttable(null);
        mKeys = globals.get("keys").checktable();
        int len = mKeys.length();
        for (int i = 0; i < len; i++) {
            loadKey(mKeys.get(i + 1).checktable());
        }
    }
    private void loadKey(LuaTable key) {
        //LuaTable layout=key.get("layout").opttable(mLayout);
        double width = key.get("width").optdouble(mKeyWidth);
        double height = key.get("height").optdouble(mRowHeight);
        double x = key.get("x").optdouble(0);
        double y = key.get("y").optdouble(0);
        KeyView keyView = new KeyView(getContext(),new Key(key));
        keyView.setShapeDetectionEnabled(true);
        addPercentView(keyView,x,y,width,height,false);
    }
}
