/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.theme;

/** SVG logical dimensions and bounded raster sizes, independent of Android views. */
public final class SvgImageSizing {
    private SvgImageSizing() {}

    private static boolean positive(double value) {
        return value > 0 && !Double.isInfinite(value) && !Double.isNaN(value);
    }

    public static double[] logical(double width, double height, double viewWidth, double viewHeight) {
        boolean hasWidth = positive(width), hasHeight = positive(height);
        boolean hasView = positive(viewWidth) && positive(viewHeight);
        if (hasWidth && hasHeight) return new double[]{width, height};
        if (hasView) {
            if (hasWidth) return new double[]{width, width * viewHeight / viewWidth};
            if (hasHeight) return new double[]{height * viewWidth / viewHeight, height};
            return new double[]{viewWidth, viewHeight};
        }
        return new double[]{hasWidth ? width : 512, hasHeight ? height : 512};
    }

    public static int[] fit(double width, double height, int maxEdge, long maxPixels) {
        if (!positive(width) || !positive(height) || maxEdge < 1 || maxPixels < 1)
            throw new IllegalArgumentException("Invalid SVG rendering dimensions");
        double scale = Math.min(1, Math.min(maxEdge / width, maxEdge / height));
        double scaledWidth = width * scale, scaledHeight = height * scale;
        double area = scaledWidth * scaledHeight;
        if (area > maxPixels) {
            double areaScale = Math.sqrt(maxPixels / area);
            scaledWidth *= areaScale;
            scaledHeight *= areaScale;
        }
        return new int[]{Math.max(1, (int) Math.floor(scaledWidth)), Math.max(1, (int) Math.floor(scaledHeight))};
    }
}
