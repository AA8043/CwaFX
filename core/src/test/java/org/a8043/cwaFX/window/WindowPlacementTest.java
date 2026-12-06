package org.a8043.cwaFX.window;

import javafx.geometry.Rectangle2D;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class WindowPlacementTest {
    private static final Rectangle2D PRIMARY = new Rectangle2D(0, 0, 1920, 1040);

    @Test
    void preservesAccessibleLayoutsAndDoesNotMutateInput() {
        Rectangle2D left = new Rectangle2D(-1920, 0, 1920, 1080);
        Rectangle2D above = new Rectangle2D(0, -1080, 1920, 1080);
        for (WindowStatus saved : List.of(
            state(800, 600, 150, 200), state(800, 600, -1600, 100),
            state(800, 600, 400, -700), state(800, 600, 1800, 100),
            state(800, 600, -700, 100))) {
            WindowStatus copy = state(saved.getWidth(), saved.getHeight(), saved.getX(), saved.getY());
            WindowStatus corrected = correct(saved, List.of(PRIMARY, left, above));
            assertEquals(copy, saved);
            assertEquals(saved, corrected);
            assertNotSame(saved, corrected);
        }
    }

    @Test
    void bringsWindowBackAfterSecondaryScreenIsDisconnected() {
        assertEquals(state(800, 600, 1120, 100),
            correct(state(800, 600, 2500, 100), List.of(PRIMARY)));
        assertEquals(state(800, 600, 0, 100),
            correct(state(800, 600, -1600, 100), List.of(PRIMARY)));
    }

    @Test
    void usesNearestScreenAndPrimaryBreaksDistanceTies() {
        Rectangle2D right = new Rectangle2D(2200, 0, 1280, 1000);
        assertEquals(state(160, 600, 2200, 100),
            correct(state(160, 600, 2100, 100), List.of(PRIMARY, right)));
        assertEquals(state(160, 600, 1760, 100),
            correct(state(160, 600, 2060, 100), List.of(right, PRIMARY)));
    }

    @Test
    void titleMustBeAccessibleEvenWhenBodyOverlapsAScreen() {
        assertEquals(state(800, 600, 100, 0),
            correct(state(800, 600, 100, -100), List.of(PRIMARY)));
        assertEquals(state(800, 600, 100, 1008),
            correct(state(800, 600, 100, 1008), List.of(PRIMARY)));
        assertEquals(state(800, 600, 100, 440),
            correct(state(800, 600, 100, 1009), List.of(PRIMARY)));
        assertEquals(state(800, 600, 1856, 100),
            correct(state(800, 600, 1856, 100), List.of(PRIMARY)));
        assertEquals(state(800, 600, 1120, 100),
            correct(state(800, 600, 1857, 100), List.of(PRIMARY)));
    }

    @Test
    void fitsOversizedWindowToReducedResolutionAndRaisesTinyDimensions() {
        Rectangle2D small = new Rectangle2D(0, 0, 1024, 728);
        assertEquals(state(1024, 728, 0, 0),
            correct(state(3000, 2000, 1500, 900), List.of(small), small));
        assertEquals(state(160, 100, 100, 100),
            correct(state(1, 2, 100, 100), List.of(PRIMARY)));
    }

    @Test
    void screensSmallerThanMinimumDimensionsStillProduceStablePlacement() {
        Rectangle2D tiny = new Rectangle2D(-10, -20, 40, 25);
        WindowStatus result = correct(state(800, 600, -100, 100), List.of(tiny), tiny);
        assertEquals(state(40, 25, -10, -20), result);
        assertEquals(result, correct(result, List.of(tiny), tiny));
    }

    @Test
    void invalidDimensionsUseDefaultsAndInvalidCoordinatesCenterOnPrimary() {
        for (double bad : new double[] {Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, 0, -100}) {
            assertEquals(state(800, 600, 100, 100),
                correct(state(bad, bad, 100, 100), List.of(PRIMARY)));
        }
        for (double bad : new double[] {Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            assertEquals(state(800, 600, 560, 220),
                correct(state(800, 600, bad, 100), List.of(PRIMARY)));
            assertEquals(state(800, 600, 560, 220),
                correct(state(800, 600, 100, bad), List.of(PRIMARY)));
        }
        assertEquals(state(800, 600, 560, 220), correct(null, List.of(PRIMARY)));
    }

    @Test
    void defaultsCenterOnPrimaryEvenWithNegativeOrigin() {
        Rectangle2D primary = new Rectangle2D(-2000, -1000, 1920, 1040);
        assertEquals(state(800, 600, -1440, -780), correct(null, List.of(PRIMARY, primary), primary));
        assertThrows(IllegalArgumentException.class,
            () -> WindowPlacement.correct(null, 0, 600, List.of(PRIMARY), PRIMARY));
        assertThrows(IllegalArgumentException.class,
            () -> WindowPlacement.correct(null, 800, -1, List.of(PRIMARY), PRIMARY));
    }

    @Test
    void correctionIsIdempotentAndKeepsMaximizedFlagForExtremeValues() {
        for (double x : new double[] {-Double.MAX_VALUE, -2000, 1800, Double.MAX_VALUE, Double.NaN}) {
            WindowStatus saved = new WindowStatus(Double.MAX_VALUE, Double.MAX_VALUE, x, x, true);
            WindowStatus corrected = correct(saved, List.of(PRIMARY));
            assertTrue(corrected.isMaximized());
            assertTrue(Double.isFinite(corrected.getX()));
            assertTrue(Double.isFinite(corrected.getY()));
            assertEquals(corrected, correct(corrected, List.of(PRIMARY)));
        }
    }

    private static WindowStatus state(double width, double height, double x, double y) {
        return new WindowStatus(width, height, x, y, false);
    }

    private static WindowStatus correct(WindowStatus saved, List<Rectangle2D> screens) {
        return correct(saved, screens, PRIMARY);
    }

    private static WindowStatus correct(WindowStatus saved, List<Rectangle2D> screens, Rectangle2D primary) {
        return WindowPlacement.correct(saved, 800, 600, screens, primary);
    }
}
