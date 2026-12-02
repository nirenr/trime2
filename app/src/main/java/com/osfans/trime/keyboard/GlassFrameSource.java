package com.osfans.trime.keyboard;

import android.graphics.Canvas;

/** 动态背景快照接口：读取当前已绘制帧，不推进播放时间。 */
public interface GlassFrameSource {
    boolean hasDynamicGlassFrames();
    long getGlassFrameVersion();
    void drawGlassFrame(Canvas canvas);
}
