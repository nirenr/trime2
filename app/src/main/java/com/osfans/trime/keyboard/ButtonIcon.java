/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.keyboard;

import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.DynamicDrawableSpan;
import android.text.style.ImageSpan;
import android.widget.TextView;

/** Shared icon binding for menu cards and toolbar keys, including editor previews. */
public final class ButtonIcon {
    public interface Images {
        void icon(TextView target, String name, int color, int pixels);
    }

    private ButtonIcon() {}

    public static void bind(TextView target, String image, String fallback, String label,
                            int color, int pixels, Images images) {
        SpannableString span = new SpannableString(" ");
        span.setSpan(new ImageSpan(new MenuIconDrawable(fallback, label, color, pixels),
                        DynamicDrawableSpan.ALIGN_CENTER),
                0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        target.setText(span);
        // Runtime images are synchronous; editor previews may load them asynchronously.
        if (images != null) images.icon(target, image, color, pixels);
    }
}
