package org.a8043.cwaFX.window;

import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Control;
import javafx.scene.control.Label;
import lombok.Value;

import java.util.ArrayList;
import java.util.List;

/**
 * Immutable scene-coordinate snapshot, safe for the Windows native message thread.
 */
@Value
class TitleBarGeometry {
    double width;
    double height;
    boolean resizable;
    boolean fullScreen;
    List<Area> areas;

    static final TitleBarGeometry EMPTY = new TitleBarGeometry(0, 0, false, false, List.of());

    TitleBarGeometry(double width, double height, boolean resizable, boolean fullScreen, List<Area> areas) {
        this.width = width;
        this.height = height;
        this.resizable = resizable;
        this.fullScreen = fullScreen;
        this.areas = List.copyOf(areas);
    }

    @Value
    static class Area {
        double left;
        double top;
        double right;
        double bottom;
        TitleBarRole role;

        boolean contains(double x, double y) {
            return x >= left && x < right && y >= top && y < bottom;
        }

        Area intersect(Bounds bounds) {
            return new Area(Math.max(left, bounds.getMinX()), Math.max(top, bounds.getMinY()),
                Math.min(right, bounds.getMaxX()), Math.min(bottom, bounds.getMaxY()), role);
        }
    }

    static TitleBarGeometry capture(Node titleBar, Scene scene, boolean resizable, boolean fullScreen) {
        List<Area> areas = new ArrayList<>();
        if (titleBar != null && !fullScreen) {
            Area clip = new Area(0, 0, scene.getWidth(), scene.getHeight(), TitleBarRole.CLIENT);
            collect(titleBar, TitleBarRole.CLIENT, clip, areas);
        }
        return new TitleBarGeometry(scene.getWidth(), scene.getHeight(), resizable, fullScreen, areas);
    }

    private static void collect(Node node, TitleBarRole inherited, Area clip, List<Area> areas) {
        if (!node.isVisible() || node.isMouseTransparent()) return;
        TitleBarRole explicit = TitleBarRole.get(node);
        TitleBarRole role = node.isDisabled() ? TitleBarRole.CLIENT
            : explicit != null ? explicit
            : node instanceof Control && !(node instanceof Label) ? TitleBarRole.CLIENT : inherited;
        // Legacy JavaFX button roles no longer impersonate the system caption buttons.
        if (role == TitleBarRole.MINIMIZE || role == TitleBarRole.MAXIMIZE || role == TitleBarRole.CLOSE) {
            role = TitleBarRole.CLIENT;
        }
        if (node.getClip() != null) {
            clip = clip.intersect(node.localToScene(node.getClip().getBoundsInParent()));
        }
        Bounds bounds = node.localToScene(node.getBoundsInLocal());
        Area area = new Area(bounds.getMinX(), bounds.getMinY(), bounds.getMaxX(), bounds.getMaxY(), role);
        area = new Area(Math.max(area.getLeft(), clip.getLeft()), Math.max(area.getTop(), clip.getTop()),
            Math.min(area.getRight(), clip.getRight()), Math.min(area.getBottom(), clip.getBottom()), role);
        if (area.getRight() > area.getLeft() && area.getBottom() > area.getTop()) areas.add(area);
        if (node instanceof Parent parent) {
            // JavaFX paints smaller viewOrder values last. Snapshot in back-to-front order.
            List<Node> children = new ArrayList<>(parent.getChildrenUnmodifiable());
            children.sort(java.util.Comparator.comparingDouble(Node::getViewOrder).reversed());
            for (Node child : children) collect(child, role, clip, areas);
        }
    }

    TitleBarRole hit(double clientX, double clientY, double clientWidth, double clientHeight) {
        if (fullScreen || width <= 0 || height <= 0 || clientWidth <= 0 || clientHeight <= 0) {
            return TitleBarRole.CLIENT;
        }
        double x = clientX * width / clientWidth;
        double y = clientY * height / clientHeight;
        for (int i = areas.size() - 1; i >= 0; i--) {
            Area area = areas.get(i);
            if (area.contains(x, y)) {
                if (area.getRole() == TitleBarRole.MAXIMIZE && !resizable) return TitleBarRole.CLIENT;
                return area.getRole();
            }
        }
        return TitleBarRole.CLIENT;
    }

    /**
     * Window-coordinate resize test, using physical pixels and per-window system metrics.
     */
    static int resizeHit(int x, int y, int width, int height, int borderX, int borderY) {
        if (x < 0 || y < 0 || x >= width || y >= height) return 0;
        boolean left = x >= 0 && x < borderX, right = x < width && x >= width - borderX;
        boolean top = y >= 0 && y < borderY, bottom = y < height && y >= height - borderY;
        if (top) return left ? 13 : right ? 14 : 12;
        if (bottom) return left ? 16 : right ? 17 : 15;
        return left ? 10 : right ? 11 : 0;
    }
}
