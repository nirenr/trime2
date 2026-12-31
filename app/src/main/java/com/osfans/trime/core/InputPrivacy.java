/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.core;

import android.text.InputType;
import android.view.inputmethod.EditorInfo;

/** Editor restrictions are independent of the schema's own learning switches. */
public final class InputPrivacy {
    private InputPrivacy() {}

    public static boolean disablesLearning(int inputType, int imeOptions) {
        if ((imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0) return true;
        int type = inputType & InputType.TYPE_MASK_CLASS;
        int variation = inputType & InputType.TYPE_MASK_VARIATION;
        if (type == InputType.TYPE_CLASS_NUMBER)
            return variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD;
        return type == InputType.TYPE_CLASS_TEXT &&
                (variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                 variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                 variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD);
    }
}
