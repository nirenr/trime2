package com.osfans.trime.keyboard;

import android.text.InputType;
import android.view.inputmethod.EditorInfo;

/** Field requirements override ordinary scheme layouts, including after a UI rebuild. */
public final class InputKeyboardPolicy {
    private InputKeyboardPolicy() {}
    public static String keyboard(EditorInfo info, String schema) {
        if (info == null) return schema == null ? "" : schema;
        int type = info.inputType & InputType.TYPE_MASK_CLASS;
        int variation = info.inputType & InputType.TYPE_MASK_VARIATION;
        if (type == InputType.TYPE_CLASS_NUMBER || type == InputType.TYPE_CLASS_PHONE || type == InputType.TYPE_CLASS_DATETIME) return "number";
        if (type == InputType.TYPE_CLASS_TEXT && (variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
                || variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS || variation == InputType.TYPE_TEXT_VARIATION_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD || variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)) return "ascii";
        return schema == null ? "" : schema;
    }
    public static boolean ascii(EditorInfo info) {
        String keyboard = keyboard(info, "");
        return "number".equals(keyboard) || "ascii".equals(keyboard);
    }

    public static String request(EditorInfo info, String schema) {
        String keyboard = keyboard(info, schema);
        return ascii(info) ? ".input." + keyboard : keyboard;
    }
}
