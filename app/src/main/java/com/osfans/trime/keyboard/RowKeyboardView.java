/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.keyboard;

import android.content.Context;
import android.util.Log;
import android.view.View;

import androidx.annotation.NonNull;

import com.osfans.trime.Key;
import com.osfans.trime.theme.ThemeManager;

import org.luaj.Globals;
import org.luaj.LuaTable;

public class RowKeyboardView extends PercentKeyboardView implements View.OnClickListener, View.OnLongClickListener {

    private final Globals globals;
    private LuaTable mRows;
    private double mRowHeight;
    private double mTop;
    private double mKeyWidth;
    private LuaTable mLayout;
    private double mLeft;

    public RowKeyboardView(@NonNull Context context, Globals globals) {
        super(context, globals);
        this.globals = globals;
        String style = globals.get("style").optjstring("keyboard");
        long time=System.currentTimeMillis();
        setBackground(ThemeManager.getStyle().getBoolean("shared_background", false) ? null : ThemeManager.getStyle().getStyle(style).getBackground(0xffdddddd));
        LiquidGlassFrameLayout.configureBackdrop(this, ThemeManager.getStyle().getStyle(style));
        loadRows();
        Log.w("RowKeyboardView", "init time: "+(System.currentTimeMillis()-time) );
    }

    private void loadRows() {
        mLayout = globals.get("layout").opttable(null);
        mRows = globals.get("rows").checktable();
        int len = mRows.length();
        mRowHeight = 100.0 / Math.max(1, len);
        mRowHeight = globals.get("key_height").optdouble(mRowHeight);
        int firstKeyCount = len > 0 && mRows.get(1).istable() && mRows.get(1).get("keys").istable() ? mRows.get(1).get("keys").length() : 0;
        mKeyWidth = globals.get("key_width").optdouble(100.0 / Math.max(1, firstKeyCount));
        mTop=0;
        for (int i = 0; i < len; i++) {
            loadRow(mRows.get(i + 1).checktable());
        }
    }

    private void loadRow(LuaTable row) {
        double height = row.get("height").optdouble(mRowHeight);
        double width = row.get("width").optdouble(mKeyWidth);
        LuaTable keys = row.get("keys").checktable();
        int len = keys.length();
        mLeft=0;
        // Row style is a container background, independent of individual Key styles.
        if (row.get("style").type() == org.luaj.LuaValue.TSTRING) {
            View background = new View(getContext());
            background.setBackground(ThemeManager.getStyle().getStyle(row.get("style").tojstring()).getBackground(0));
            background.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            addPercentView(background,0,mTop,100,height,true);
        }
        for (int i = 0; i < len; i++) {
            loadKey(keys.get(i+1).checktable(),width,height);
        }
        mTop+=height;
    }

    private void loadKey(LuaTable key, double width, double height) {
        //LuaTable layout=key.get("layout").opttable(mLayout);
        width = key.get("width").optdouble(width);
        height = key.get("height").optdouble(height);
        KeyView keyView = new KeyView(getContext(),new Key(key));

        addPercentView(keyView,mLeft,mTop,width,height,false);
        mLeft+=width;
    }

    @Override
    public void onClick(View v) {

    }

    @Override
    public boolean onLongClick(View v) {
        return false;
    }
}
