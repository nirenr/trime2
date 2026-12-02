package com.osfans.trime.candidate;

import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import com.osfans.trime.keyboard.LiquidGlassFrameLayout;
import com.osfans.trime.theme.Style;

/** 两栏共享的玻璃外壳；不处理点击、滚动或输入业务。 */
final class GlassBar {
    private GlassBar() {}

    static void configure(LiquidGlassFrameLayout glass, Style style) {
        glass.configure(style);
    }

    static View wrap(View content, Style style) {
        if (android.os.Build.VERSION.SDK_INT < 33
                || !style.get("liquid_glass").optboolean(false)) return content;
        LiquidGlassFrameLayout panel = new LiquidGlassFrameLayout(content.getContext());
        configure(panel, style);
        panel.setBackdropPanel(true);
        LiquidGlassFrameLayout.configureBackdrop(panel, style);
        // 背景移到外壳：子项采样原始栏背景，而非文字或其他按键。
        android.graphics.drawable.Drawable background = content.getBackground();
        content.setBackground(null);
        panel.setBackground(background);
        panel.setElevation(content.getElevation());
        content.setElevation(0);
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            panel.setOutlineAmbientShadowColor(content.getOutlineAmbientShadowColor());
            panel.setOutlineSpotShadowColor(content.getOutlineSpotShadowColor());
        }
        panel.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return panel;
    }
}
