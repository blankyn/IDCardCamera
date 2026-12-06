package me.blankm.idcardlib.utils;

/** Converts a normalized visible selection into bounded image pixel coordinates. */
public final class CropGeometry {
    private CropGeometry() { }

    private static boolean finite(double value) {
        return !Double.isNaN(value) && !Double.isInfinite(value);
    }

    /** Returns a centered aspect-ratio rectangle that fits both available dimensions. */
    public static int[] fitAspect(int width, int height, int padding, int aspectX, int aspectY) {
        if (width <= 0 || height <= 0 || aspectX <= 0 || aspectY <= 0) return null;
        long inset = Math.max(0, padding);
        long availableWidth = width - 2 * inset;
        long availableHeight = height - 2 * inset;
        if (availableWidth <= 0 || availableHeight <= 0) return null;
        double scale = Math.min(availableWidth / (double) aspectX,
                availableHeight / (double) aspectY);
        int cropWidth = Math.max(1, (int) Math.floor(aspectX * scale));
        int cropHeight = Math.max(1, (int) Math.floor(aspectY * scale));
        return new int[]{(width - cropWidth) / 2, (height - cropHeight) / 2, cropWidth, cropHeight};
    }

    public static int[] toPixels(double left, double top, double right, double bottom,
                                 int width, int height) {
        if (width <= 0 || height <= 0 || !finite(left) || !finite(top)
                || !finite(right) || !finite(bottom)) return null;
        int x = Math.max(0, (int) Math.floor(left * width));
        int y = Math.max(0, (int) Math.floor(top * height));
        int endX = Math.min(width, (int) Math.ceil(right * width));
        int endY = Math.min(height, (int) Math.ceil(bottom * height));
        if (endX <= x || endY <= y) return null;
        return new int[]{x, y, endX - x, endY - y};
    }
}
