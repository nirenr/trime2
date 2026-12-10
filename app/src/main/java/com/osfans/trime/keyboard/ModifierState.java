/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.keyboard;

import android.view.KeyEvent;

import com.osfans.trime.util.Function;

public class ModifierState {
private static boolean shift=false;

    public static boolean isShifted() {
        return shift;
    }

    public static void setShifted(boolean shift) {
        ModifierState.shift = shift;
    }
    private static boolean shiftLock=false;

    public static boolean isShiftLock() {
        return shiftLock;
    }

    public static void setShiftLock(boolean shiftLock) {
        ModifierState.shiftLock = shiftLock;
    }

    private static boolean ctrl=false;
    private static boolean ctrlLock=false;

    public static boolean isCtrl() {
        return ctrl;
    }

    public static void setCtrl(boolean ctrl) {
        ModifierState.ctrl = ctrl;
        if (!ctrl) ctrlLock = false;
    }

    public static boolean isCtrlLock() {
        return ctrlLock;
    }

    public static void setCtrlLock(boolean ctrlLock) {
        ModifierState.ctrlLock = ctrlLock;
    }

    private static boolean alt=false;
    private static boolean altLock=false;

    public static boolean isAlt() {
        return alt;
    }

    public static void setAlt(boolean alt) {
        ModifierState.alt = alt;
        if (!alt) altLock = false;
    }

    public static boolean isAltLock() {
        return altLock;
    }

    public static void setAltLock(boolean altLock) {
        ModifierState.altLock = altLock;
    }

    /** 当前待生效的 Ctrl/Alt 修饰状态，附加到下一次虚拟按键上。 */
    public static int getModifierMask() {
        int mask = 0;
        if (ctrl) mask |= KeyEvent.META_CTRL_ON;
        if (alt) mask |= KeyEvent.META_ALT_ON;
        return mask;
    }

    /** 单击修饰键后只生效一次，锁定的修饰键保持到下一条按键之后。 */
    public static void clearModifiers() {
        if (!ctrlLock) ctrl = false;
        if (!altLock) alt = false;
    }

    /** 切换键盘或输入框时全部复位，锁定状态也不保留。 */
    public static void resetModifiers() {
        ctrl = false;
        alt = false;
        ctrlLock = false;
        altLock = false;
    }
}
