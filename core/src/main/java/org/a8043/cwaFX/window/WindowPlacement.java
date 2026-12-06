package org.a8043.cwaFX.window;

import javafx.geometry.Rectangle2D;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Screen-independent calculations in JavaFX logical coordinates. */
final class WindowPlacement {
    private static final double MIN_WIDTH = 160;
    private static final double MIN_HEIGHT = 100;
    private static final double TITLE_WIDTH = 64;
    private static final double TITLE_HEIGHT = 32;

    private WindowPlacement() { }

    static WindowStatus correct(WindowStatus saved, int defaultWidth, int defaultHeight,
                                List<Rectangle2D> screens, Rectangle2D primary) {
        if (defaultWidth <= 0 || defaultHeight <= 0) {
            throw new IllegalArgumentException("Default window dimensions must be positive.");
        }
        Objects.requireNonNull(primary, "primary");
        // Primary first also provides a deterministic tie-breaker for overlapping screens.
        List<Rectangle2D> ordered = new ArrayList<>();
        ordered.add(primary);
        for (Rectangle2D screen : screens) {
            if (!ordered.contains(screen)) ordered.add(screen);
        }
        for (Rectangle2D screen : ordered) {
            if (!Double.isFinite(screen.getMinX()) || !Double.isFinite(screen.getMinY())
                || !Double.isFinite(screen.getMaxX()) || !Double.isFinite(screen.getMaxY())
                || !positiveFinite(screen.getWidth()) || !positiveFinite(screen.getHeight())) {
                throw new IllegalArgumentException("Screen bounds must be finite and nonempty.");
            }
        }

        double width = saved != null && positiveFinite(saved.getWidth()) ? saved.getWidth() : defaultWidth;
        double height = saved != null && positiveFinite(saved.getHeight()) ? saved.getHeight() : defaultHeight;
        boolean maximized = saved != null && saved.isMaximized();
        if (saved == null || !Double.isFinite(saved.getX()) || !Double.isFinite(saved.getY())) {
            width = fit(width, MIN_WIDTH, primary.getWidth());
            height = fit(height, MIN_HEIGHT, primary.getHeight());
            return new WindowStatus(width, height,
                primary.getMinX() + (primary.getWidth() - width) / 2,
                primary.getMinY() + (primary.getHeight() - height) / 2, maximized);
        }

        double x = saved.getX();
        double y = saved.getY();
        for (Rectangle2D screen : ordered) {
            double fittedWidth = fit(width, MIN_WIDTH, screen.getWidth());
            double fittedHeight = fit(height, MIN_HEIGHT, screen.getHeight());
            if (hasAccessibleTitle(x, y, fittedWidth, fittedHeight, screen)) {
                return new WindowStatus(fittedWidth, fittedHeight, x, y, maximized);
            }
        }

        Rectangle2D nearest = primary;
        double nearestDistance = distance(x, y, primary);
        for (Rectangle2D screen : ordered) {
            double distance = distance(x, y, screen);
            if (distance < nearestDistance) {
                nearest = screen;
                nearestDistance = distance;
            }
        }
        width = fit(width, MIN_WIDTH, nearest.getWidth());
        height = fit(height, MIN_HEIGHT, nearest.getHeight());
        return new WindowStatus(width, height,
            clamp(x, nearest.getMinX(), nearest.getMaxX() - width),
            clamp(y, nearest.getMinY(), nearest.getMaxY() - height), maximized);
    }

    private static boolean hasAccessibleTitle(double x, double y, double width, double height,
                                              Rectangle2D screen) {
        double visibleWidth = Math.min(x + width, screen.getMaxX()) - Math.max(x, screen.getMinX());
        double titleHeight = Math.min(TITLE_HEIGHT, height);
        double visibleHeight = Math.min(y + titleHeight, screen.getMaxY()) - Math.max(y, screen.getMinY());
        return visibleWidth >= Math.min(TITLE_WIDTH, width) && visibleHeight >= titleHeight;
    }

    private static double distance(double x, double y, Rectangle2D screen) {
        return Math.hypot(x - clamp(x, screen.getMinX(), screen.getMaxX()),
            y - clamp(y, screen.getMinY(), screen.getMaxY()));
    }

    private static boolean positiveFinite(double value) {
        return Double.isFinite(value) && value > 0;
    }

    private static double fit(double value, double minimum, double available) {
        return clamp(value, Math.min(minimum, available), available);
    }

    private static double clamp(double value, double minimum, double maximum) {
        return Math.max(minimum, Math.min(value, maximum));
    }
}
