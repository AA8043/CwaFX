package org.a8043.cwaFX.window;

import javafx.scene.paint.Color;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class TitleBarModelTest {
    @Test
    void windowsVersionsExposeOnlyDocumentedFeatures() {
        TitleBarCapabilities old = WindowsTitleBarBackend.capabilitiesFor(6, 7601);
        assertEquals(Set.of(TitleBarMode.SYSTEM), old.getModes());
        TitleBarCapabilities ten = WindowsTitleBarBackend.capabilitiesFor(10, 19045);
        assertTrue(ten.supports(TitleBarMode.NATIVE));
        assertFalse(ten.supports(TitleBarCapabilities.Feature.THEME));
        assertFalse(ten.supports(TitleBarCapabilities.Feature.SNAP_LAYOUTS));
        TitleBarCapabilities eleven = WindowsTitleBarBackend.capabilitiesFor(10, 22000);
        assertTrue(eleven.supports(TitleBarCapabilities.Feature.SNAP_LAYOUTS));
        assertTrue(eleven.supports(TitleBarCapabilities.Feature.CAPTION_COLOR));
        assertThrows(UnsupportedOperationException.class, () -> ten.validate(TitleBarMode.NATIVE,
            new TitleBarAppearance(TitleBarAppearance.Theme.DARK, null, null, null, TitleBarAppearance.Corners.SYSTEM)));
        assertThrows(UnsupportedOperationException.class, () -> ten.validate(TitleBarMode.NATIVE,
            new TitleBarAppearance(TitleBarAppearance.Theme.SYSTEM, Color.RED, null, null, TitleBarAppearance.Corners.SYSTEM)));
        assertThrows(UnsupportedOperationException.class, () -> ten.validate(TitleBarMode.NATIVE,
            new TitleBarAppearance(TitleBarAppearance.Theme.SYSTEM, null, null, null, TitleBarAppearance.Corners.ROUND)));
        ten.validate(TitleBarMode.NATIVE, TitleBarAppearance.DEFAULT);
    }

    @Test
    void invalidCombinationsDoNotSilentlyIgnoreConfiguration() {
        assertThrows(IllegalArgumentException.class, () -> new TitleBarAppearance(
            TitleBarAppearance.Theme.SYSTEM, Color.color(1, 0, 0, 0.5), null, null, TitleBarAppearance.Corners.SYSTEM));
        assertThrows(IllegalArgumentException.class, () -> WindowOptions.system().withAppearance(
            new TitleBarAppearance(TitleBarAppearance.Theme.DARK, null, null, null, TitleBarAppearance.Corners.SYSTEM)));
        assertEquals(TitleBarMode.SYSTEM, WindowOptions.system().getTitleBarMode());
        assertEquals(0x332211, WindowsTitleBarBackend.colorRef(Color.rgb(0x11, 0x22, 0x33)));
        assertEquals(-1, WindowsTitleBarBackend.colorRef(null));
    }

}
