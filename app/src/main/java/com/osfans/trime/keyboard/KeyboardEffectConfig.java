/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.keyboard;

import org.luaj.LuaTable;
import org.luaj.LuaValue;

/** Data-only definitions shared by the renderer, menu and style editor. */
public final class KeyboardEffectConfig {
    private KeyboardEffectConfig() {}
    public static final String PREFIX = "keyboard_effect_";
    public static final String[] NAMES = {"snow","rain","starlight","meteor","firefly","sakura","fullscreen"};
    public static final String[] LABELS = {"飘雪","下雨","星光","流星","萤火虫","樱花","全屏"};
    public static final int[] COLORS = {0xffeff7ff,0xff8acbff,0xfff6e9ac,0xffffefb0,0xffffd985,0xfff5b8d1};
    public static final float[] SIZES = {2.5f,2.2f,2.2f,2.2f,3.2f,6.4f};
    public static int index(String name) {
        for (int i=0;i<NAMES.length;i++) if ((PREFIX+NAMES[i]).equals(name)) return i;
        return -1;
    }
    public static String[] toggleNames() {
        String[] out=new String[NAMES.length];
        for(int i=0;i<out.length;i++)out[i]=PREFIX+NAMES[i];
        return out;
    }
    public static boolean defaultEnabled(LuaValue root, String toggle) {
        LuaValue config=root.istable()?root.get("keyboard_effects"):LuaValue.NIL;
        if (!config.istable()) return false;
        int index=index(toggle);
        if(index<0)return false;
        if(index==6)return config.get("fullscreen").optboolean(false);
        LuaValue effect=config.get(NAMES[index]);
        return effect.istable()&&effect.get("enabled").optboolean(false);
    }
    public static LuaTable action(int index) {
        LuaTable out=new LuaTable(), states=new LuaTable();
        out.set("send","Mode_switch");out.set("toggle",PREFIX+NAMES[index]);
        states.set(1,LABELS[index]+"关");states.set(2,LABELS[index]+"开");out.set("states",states);
        out.set("label_auto",LuaValue.TRUE);out.set("icon_auto",LuaValue.TRUE);
        return out;
    }
}
