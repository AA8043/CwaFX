package org.a8043.cwaFX.window;

import javafx.scene.paint.Color;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class TitleBarModelTest {
    @Test
    void captionMetricsConvertPhysicalPixelsAndPreserveMaximizedContentOffset() {
        var metrics = new TitleBarMetrics(1600, 1200, 1324, 0, 1600, 72, 16);
        assertEquals(138, metrics.reservedWidth(800));
        assertEquals(36, metrics.minimumHeight(600));
        assertEquals(8, metrics.contentOffset(600));
        assertEquals(0, TitleBarMetrics.EMPTY.reservedWidth(800));
        assertEquals(0, TitleBarMetrics.EMPTY.minimumHeight(600));
    }

    @Test
    void windowsVersionsExposeOnlyDocumentedFeatures() {
        TitleBarCapabilities old = WindowsTitleBarBackend.capabilitiesFor(6, 7601);
        assertEquals(Set.of(TitleBarMode.SYSTEM), old.getModes());
        TitleBarCapabilities ten = WindowsTitleBarBackend.capabilitiesFor(10, 19045);
        assertTrue(ten.supports(TitleBarMode.CUSTOM));
        assertFalse(ten.supports(TitleBarCapabilities.Feature.THEME));
        assertFalse(ten.supports(TitleBarCapabilities.Feature.SNAP_LAYOUTS));
        TitleBarCapabilities eleven = WindowsTitleBarBackend.capabilitiesFor(10, 22000);
        assertTrue(eleven.supports(TitleBarCapabilities.Feature.SNAP_LAYOUTS));
        assertTrue(eleven.supports(TitleBarCapabilities.Feature.CAPTION_COLOR));
        assertThrows(UnsupportedOperationException.class, () -> ten.validate(TitleBarMode.NATIVE,
            new TitleBarAppearance(TitleBarAppearance.Theme.DARK, null, null, null, TitleBarAppearance.Corners.SYSTEM)));
        assertThrows(UnsupportedOperationException.class, () -> ten.validate(TitleBarMode.NATIVE,
            new TitleBarAppearance(TitleBarAppearance.Theme.SYSTEM, Color.RED, null, null, TitleBarAppearance.Corners.SYSTEM)));
        assertThrows(UnsupportedOperationException.class, () -> ten.validate(TitleBarMode.CUSTOM,
            new TitleBarAppearance(TitleBarAppearance.Theme.SYSTEM, null, null, null, TitleBarAppearance.Corners.ROUND)));
        ten.validate(TitleBarMode.CUSTOM, TitleBarAppearance.DEFAULT);
    }

    @Test
    void invalidCombinationsDoNotSilentlyIgnoreConfiguration() {
        assertThrows(IllegalArgumentException.class, () -> new TitleBarAppearance(
            TitleBarAppearance.Theme.SYSTEM, Color.color(1, 0, 0, 0.5), null, null, TitleBarAppearance.Corners.SYSTEM));
        assertThrows(IllegalArgumentException.class, () -> WindowOptions.system().withAppearance(
            new TitleBarAppearance(TitleBarAppearance.Theme.DARK, null, null, null, TitleBarAppearance.Corners.SYSTEM)));
        assertThrows(IllegalArgumentException.class, () -> WindowsTitleBarBackend.capabilitiesFor(10, 22000)
            .validate(TitleBarMode.CUSTOM, new TitleBarAppearance(TitleBarAppearance.Theme.SYSTEM,
                Color.BLUE, null, null, TitleBarAppearance.Corners.SYSTEM)));
        assertEquals(TitleBarMode.SYSTEM, WindowOptions.system().getTitleBarMode());
        assertNull(WindowOptions.customTitleBar().getTitleBarContent());
        assertEquals(0x332211, WindowsTitleBarBackend.colorRef(Color.rgb(0x11, 0x22, 0x33)));
        assertEquals(-1, WindowsTitleBarBackend.colorRef(null));
    }

    @Test
    void hitTestingUsesClientPixelsAndChildPrecedence() {
        var geometry = new TitleBarGeometry(800, 600, true, false, List.of(
            new TitleBarGeometry.Area(0, 0, 800, 40, TitleBarRole.CAPTION),
            new TitleBarGeometry.Area(100, 0, 300, 40, TitleBarRole.CLIENT),
            new TitleBarGeometry.Area(754, 0, 800, 40, TitleBarRole.CLOSE)));
        assertEquals(TitleBarRole.CAPTION, geometry.hit(50, 10, 800, 600));
        assertEquals(TitleBarRole.CLIENT, geometry.hit(150, 10, 800, 600));
        assertEquals(TitleBarRole.CLOSE, geometry.hit(1550, 20, 1600, 1200));
        assertEquals(TitleBarRole.CLIENT, geometry.hit(100, 100, 800, 600));
        assertEquals(TitleBarRole.CLIENT, geometry.hit(0, 0, 0, 0));
        var max = List.of(new TitleBarGeometry.Area(0, 0, 50, 40, TitleBarRole.MAXIMIZE));
        assertEquals(TitleBarRole.CLIENT, new TitleBarGeometry(800, 600, false, false, max).hit(10, 10, 800, 600));
        assertEquals(TitleBarRole.CLIENT, new TitleBarGeometry(800, 600, true, true, max).hit(10, 10, 800, 600));
    }

    @Test
    void physicalResizeBordersCoverEdgesAndCornersWithoutNegativeCoordinateWrapping() {
        assertEquals(13, TitleBarGeometry.resizeHit(2, 2, 1200, 900, 12, 12));
        assertEquals(14, TitleBarGeometry.resizeHit(1199, 2, 1200, 900, 12, 12));
        assertEquals(16, TitleBarGeometry.resizeHit(2, 899, 1200, 900, 12, 12));
        assertEquals(17, TitleBarGeometry.resizeHit(1199, 899, 1200, 900, 12, 12));
        assertEquals(10, TitleBarGeometry.resizeHit(2, 400, 1200, 900, 12, 12));
        assertEquals(11, TitleBarGeometry.resizeHit(1199, 400, 1200, 900, 12, 12));
        assertEquals(12, TitleBarGeometry.resizeHit(400, 2, 1200, 900, 12, 12));
        assertEquals(15, TitleBarGeometry.resizeHit(400, 899, 1200, 900, 12, 12));
        assertEquals(0, TitleBarGeometry.resizeHit(400, 400, 1200, 900, 12, 12));
        assertEquals(0, TitleBarGeometry.resizeHit(-100, -100, 1200, 900, 12, 12));
    }
}
