/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.theme;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.util.Log;
import android.util.LruCache;
import com.caverock.androidsvg.SVG;
import com.caverock.androidsvg.SVGParseException;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.Locale;

/** Static SVG backgrounds; software rasterization also works with hardware and glass canvases. */
public final class SvgBackgroundDrawable extends Drawable {
    private static final int MAX_EDGE = 4096;
    private static final long MAX_PIXELS = 2L * 1024 * 1024;
    private static final long MAX_SOURCE_BYTES = 4L * 1024 * 1024;
    private static final LruCache<String, Document> DOCUMENTS = new LruCache<>(8);
    private static final LruCache<String, Bitmap> FRAMES = new LruCache<String, Bitmap>(12 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap value) { return value.getByteCount(); }
    };

    static { SVG.setInternalEntitiesEnabled(false); }

    private static final class Document {
        final SVG svg;
        final String key;
        final int width, height;
        Document(SVG svg, String key, int width, int height) {
            this.svg = svg; this.key = key; this.width = width; this.height = height;
        }
    }

    private final Document document;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private boolean renderFailed;

    private SvgBackgroundDrawable(Document document) { this.document = document; }

    public static boolean isSvg(String path) {
        return path != null && path.toLowerCase(Locale.ROOT).endsWith(".svg");
    }

    public static SvgBackgroundDrawable load(File file) throws IOException {
        if (!file.isFile() || file.length() <= 0 || file.length() > MAX_SOURCE_BYTES)
            throw new IOException("SVG 文件无效或超过 4 MB");
        String key = file.getAbsolutePath() + ":" + file.lastModified() + ":" + file.length();
        Document document = DOCUMENTS.get(key);
        if (document == null) {
            try (FileInputStream input = new FileInputStream(file)) {
                SVG svg = SVG.getFromInputStream(input);
                RectF view = svg.getDocumentViewBox();
                boolean hasView = view != null && view.width() > 0 && view.height() > 0;
                double[] logical = SvgImageSizing.logical(svg.getDocumentWidth(), svg.getDocumentHeight(),
                        hasView ? view.width() : -1, hasView ? view.height() : -1);
                if (!hasView) svg.setDocumentViewBox(0, 0, (float) logical[0], (float) logical[1]);
                // Fixed export dimensions must not prevent the background from following its view's bounds.
                svg.setDocumentWidth("100%");
                svg.setDocumentHeight("100%");
                int[] intrinsic = SvgImageSizing.fit(logical[0], logical[1], MAX_EDGE, MAX_PIXELS);
                document = new Document(svg, key, intrinsic[0], intrinsic[1]);
                DOCUMENTS.put(key, document);
            } catch (SVGParseException | IllegalArgumentException e) {
                throw new IOException("无法解析 SVG 图片", e);
            }
        }
        return new SvgBackgroundDrawable(document);
    }

    private Bitmap render(int width, int height) {
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        try {
            synchronized (document) {
                document.svg.renderToCanvas(new Canvas(bitmap), new RectF(0, 0, width, height));
            }
            return bitmap;
        } catch (RuntimeException e) {
            bitmap.recycle();
            throw e;
        }
    }

    /** The caller owns this thumbnail; it is separate from the shared drawing cache. */
    public Bitmap thumbnail(int maxEdge) throws IOException {
        int[] size = SvgImageSizing.fit(document.width, document.height, maxEdge, (long) maxEdge * maxEdge);
        try { return render(size[0], size[1]); }
        catch (RuntimeException e) { throw new IOException("无法绘制 SVG 图片", e); }
    }

    @Override public void draw(Canvas canvas) {
        Rect bounds = getBounds();
        if (bounds.isEmpty() || renderFailed) return;
        int[] size = SvgImageSizing.fit(bounds.width(), bounds.height(), MAX_EDGE, MAX_PIXELS);
        String key = document.key + ":" + size[0] + "x" + size[1];
        try {
            Bitmap frame = FRAMES.get(key);
            if (frame == null) {
                frame = render(size[0], size[1]);
                FRAMES.put(key, frame);
            }
            canvas.drawBitmap(frame, null, bounds, paint);
        } catch (RuntimeException e) {
            renderFailed = true;
            Log.w("SvgBackground", "无法绘制 SVG 背景", e);
        }
    }

    @Override public int getIntrinsicWidth() { return document.width; }
    @Override public int getIntrinsicHeight() { return document.height; }
    @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); invalidateSelf(); }
    @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); invalidateSelf(); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
