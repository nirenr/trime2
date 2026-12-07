package com.osfans.trime.keyboard;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Movie;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.util.LruCache;

import java.io.File;

/** Small, transparent press effects. Decoded sources are shared, playback is per key. */
@SuppressWarnings("deprecation")
public final class GifMaskDrawable extends Drawable implements Animatable, Runnable {
    private static final LruCache<String,Movie> SOURCES = new LruCache<>(4);
    private static final int FRAME_MS = 50;
    private final Movie movie;
    private final int duration;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private boolean running;
    private long started;
    private int frameTime = -1;
    private Bitmap frame;

    private GifMaskDrawable(Movie source) {
        movie = source;
        duration = Math.max(FRAME_MS, source.duration());
    }

    public static GifMaskDrawable load(File file) {
        if (file == null) return null;
        String key = file.getAbsolutePath() + ":" + file.lastModified() + ":" + file.length();
        Movie source = SOURCES.get(key);
        if (source == null) {
            source = Movie.decodeFile(file.getAbsolutePath());
            if (source == null || source.width() <= 0 || source.height() <= 0) return null;
            SOURCES.put(key, source);
        }
        return new GifMaskDrawable(source);
    }

    @Override public void start() {
        unscheduleSelf(this);
        started = SystemClock.uptimeMillis();
        frameTime = -1;
        running = true;
        invalidateSelf();
    }

    @Override public void stop() {
        running = false;
        unscheduleSelf(this);
        frame = null;
        frameTime = -1;
    }

    @Override public boolean isRunning() { return running; }

    @Override public void draw(Canvas canvas) {
        if (!running || !isVisible() || getBounds().isEmpty()) return;
        int time = (int)((SystemClock.uptimeMillis() - started) % duration);
        time = time / FRAME_MS * FRAME_MS;
        if (frame == null || frameTime != time) {
            frameTime = time;
            // Decode on a software canvas, then upload a bitmap on hardware canvases.
            // Do not recycle a previous frame while RenderThread may still reference it.
            float scale = Math.min(1f, 384f / Math.max(movie.width(), movie.height()));
            Bitmap next = Bitmap.createBitmap(Math.max(1, Math.round(movie.width()*scale)),
                    Math.max(1, Math.round(movie.height()*scale)), Bitmap.Config.ARGB_8888);
            Canvas decoded = new Canvas(next);
            decoded.scale((float)next.getWidth()/movie.width(), (float)next.getHeight()/movie.height());
            synchronized (movie) { movie.setTime(time); movie.draw(decoded, 0, 0); }
            frame = next;
        }
        canvas.drawBitmap(frame, null, getBounds(), paint);
        unscheduleSelf(this);
        if (getCallback() != null) scheduleSelf(this, SystemClock.uptimeMillis() + FRAME_MS);
    }

    @Override public void run() { if (running && isVisible()) invalidateSelf(); }
    @Override public boolean setVisible(boolean visible, boolean restart) {
        boolean changed = super.setVisible(visible, restart);
        if (!visible) stop();
        else if (restart && running) start();
        return changed;
    }
    @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); invalidateSelf(); }
    @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); invalidateSelf(); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    @Override public int getIntrinsicWidth() { return movie.width(); }
    @Override public int getIntrinsicHeight() { return movie.height(); }
}
