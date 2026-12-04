/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.osfans.trime;

/** The suffix order is shared by appearance, keyboard and geometry preferences. */
public enum KeyboardState {
    PORTRAIT("竖屏(默认)", ""),
    PORTRAIT_FLOAT("竖屏悬浮", "_float"),
    PORTRAIT_SMALL("竖屏单手", "_small"),
    LANDSCAPE("横屏", "_landscape"),
    LANDSCAPE_FLOAT("横屏悬浮", "_landscape_float"),
    LANDSCAPE_SMALL("横屏单手", "_landscape_small");

    public final String label;
    private final String suffix;

    KeyboardState(String label, String suffix) {
        this.label = label;
        this.suffix = suffix;
    }

    public String key(String name) {
        return name + suffix;
    }

    public KeyboardState fallback() {
        if (this == PORTRAIT) return null;
        if (this == LANDSCAPE_FLOAT || this == LANDSCAPE_SMALL) return LANDSCAPE;
        return PORTRAIT;
    }

    public static KeyboardState of(boolean landscape, boolean floating, boolean small) {
        if (landscape) return floating ? LANDSCAPE_FLOAT : small ? LANDSCAPE_SMALL : LANDSCAPE;
        return floating ? PORTRAIT_FLOAT : small ? PORTRAIT_SMALL : PORTRAIT;
    }
}
