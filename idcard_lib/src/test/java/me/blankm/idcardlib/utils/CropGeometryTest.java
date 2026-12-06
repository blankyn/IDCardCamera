package me.blankm.idcardlib.utils;

import org.junit.Test;
import static org.junit.Assert.*;

public class CropGeometryTest {
    @Test public void landscapeFrameIsConstrainedByHeight() {
        assertArrayEquals(new int[]{276, 10, 448, 280},
                CropGeometry.fitAspect(1000, 300, 10, 8, 5));
    }
    @Test public void portraitFrameIsConstrainedByWidth() {
        assertArrayEquals(new int[]{10, 412, 280, 175},
                CropGeometry.fitAspect(300, 1000, 10, 8, 5));
    }
    @Test public void circularFrameFitsNarrowWindow() {
        assertArrayEquals(new int[]{10, 360, 280, 280},
                CropGeometry.fitAspect(300, 1000, 10, 1, 1));
    }
    @Test public void unusableFrameIsRejected() {
        assertNull(CropGeometry.fitAspect(100, 100, 50, 8, 5));
        assertNull(CropGeometry.fitAspect(100, 0, 0, 8, 5));
        assertNull(CropGeometry.fitAspect(100, 100, 0, 0, 5));
    }

    @Test public void portraitSelectionUsesImageDimensions() {
        assertArrayEquals(new int[]{100, 400, 800, 1000},
                CropGeometry.toPixels(.1, .2, .9, .7, 1000, 2000));
    }
    @Test public void landscapeSelectionUsesImageDimensions() {
        assertArrayEquals(new int[]{200, 100, 1600, 800},
                CropGeometry.toPixels(.1, .1, .9, .9, 2000, 1000));
    }
    @Test public void partiallyOutsideSelectionIsClamped() {
        assertArrayEquals(new int[]{0, 0, 100, 50},
                CropGeometry.toPixels(-.2, -.1, 1.2, 1.1, 100, 50));
    }
    @Test public void emptyOrInvalidSelectionIsRejected() {
        assertNull(CropGeometry.toPixels(.8, .2, .1, .9, 100, 50));
        assertNull(CropGeometry.toPixels(2, 0, 3, 1, 100, 50));
        assertNull(CropGeometry.toPixels(0, 0, 1, 1, 0, 50));
        assertNull(CropGeometry.toPixels(Double.NaN, 0, 1, 1, 100, 50));
    }
}
