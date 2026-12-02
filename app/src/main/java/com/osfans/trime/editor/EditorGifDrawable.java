package com.osfans.trime.editor;

import android.graphics.Canvas;
import android.graphics.Bitmap;
import android.graphics.Paint;
import android.graphics.ColorFilter;
import android.graphics.Movie;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import com.osfans.trime.keyboard.GlassFrameSource;

/** 编辑器专用动图背景。Movie 按文件缓存；每个视图拥有独立 Drawable 与回调。 */
@SuppressWarnings("deprecation")
final class EditorGifDrawable extends Drawable implements GlassFrameSource {
    private final Movie movie;
    private final int duration;
    private int time;
    private long version;
    private Bitmap frame;
    private final Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Runnable tick = this::invalidateSelf;
    EditorGifDrawable(Movie movie) { this.movie=movie;duration=Math.max(1,movie.duration()); }
    @Override public void draw(Canvas canvas) {
        if(!isVisible())return;
        int next=(int)(((SystemClock.uptimeMillis()/33)*33)%duration);
        if(next!=time||frame==null){
            time=next;version++;
            // Movie 用软件 Canvas 解码，避免硬件 Canvas 上的兼容性问题。
            // 旧帧交由 GC，不能回收 RenderThread 可能仍引用的纹理。
            float scale=Math.min(1f,720f/Math.max(movie.width(),movie.height()));
            frame=Bitmap.createBitmap(Math.max(1,Math.round(movie.width()*scale)),Math.max(1,Math.round(movie.height()*scale)),Bitmap.Config.ARGB_8888);
            Canvas decoded=new Canvas(frame);decoded.scale((float)frame.getWidth()/movie.width(),(float)frame.getHeight()/movie.height());
            synchronized(movie){movie.setTime(time);movie.draw(decoded,0,0);}
        }
        drawGlassFrame(canvas);
        // Drawable 脱离视图后回调为空，不继续刷新；滑块重建时不重复解码。
        unscheduleSelf(tick);if(getCallback()!=null)scheduleSelf(tick,SystemClock.uptimeMillis()+33);
    }
    @Override public boolean hasDynamicGlassFrames(){return true;}
    @Override public long getGlassFrameVersion(){return version;}
    @Override public void drawGlassFrame(Canvas canvas){
        Rect b=getBounds();if(b.isEmpty()||frame==null)return;
        canvas.drawBitmap(frame,null,b,paint);
    }
    @Override public boolean setVisible(boolean visible,boolean restart){if(!visible)unscheduleSelf(tick);return super.setVisible(visible,restart);}
    @Override public void setAlpha(int alpha){}
    @Override public void setColorFilter(ColorFilter filter){}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
}
