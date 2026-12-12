package org.a8043.cwaFX.window;

import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;

/**
 * Reserves the system button cluster without changing the application's title bar node.
 */
final class CaptionPane extends Region {
    private final StackPane viewport = new StackPane();
    private double reservedWidth;
    private double minimumHeight;
    private double contentTop;

    CaptionPane() {
        getStyleClass().add("window-title-frame");
        TitleBarRole.set(this, TitleBarRole.CAPTION);
        // Unmarked application layouts inherit native caption behavior. Controls opt out in capture().
        TitleBarRole.set(viewport, TitleBarRole.CAPTION);
        viewport.setMinSize(0, 0);
        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(viewport.widthProperty());
        clip.heightProperty().bind(viewport.heightProperty());
        viewport.setClip(clip);
        getChildren().add(viewport);
    }

    void setContent(Node node) {
        if (node == null) viewport.getChildren().clear();
        else viewport.getChildren().setAll(node);
        requestLayout();
    }

    Color buttonBackground() {
        Color background = backgroundAt(this);
        return background != null && background.isOpaque() ? background : null;
    }

    static TitleBarAppearance.Theme buttonTheme(Color background) {
        if (background == null) return TitleBarAppearance.Theme.SYSTEM;
        double luminance = 0.2126 * linear(background.getRed())
                           + 0.7152 * linear(background.getGreen()) + 0.0722 * linear(background.getBlue());
        // At this crossover black and white have equal WCAG contrast.
        return luminance > 0.179 ? TitleBarAppearance.Theme.LIGHT : TitleBarAppearance.Theme.DARK;
    }

    private Color backgroundAt(Parent node) {
        Color color = null;
        if (node instanceof Region region && region.getBackground() != null) {
            var background = region.getBackground();
            // Images and gradients cannot be inferred reliably without sampling rendered pixels.
            if (!background.getImages().isEmpty()) return null;
            for (var fill : background.getFills()) {
                if (!(fill.getFill() instanceof Color layer)) return null;
                // Inset fills do not necessarily cover the native button area.
                if (!fill.getInsets().equals(Insets.EMPTY)) return null;
                color = over(layer, color);
            }
        }
        if (color != null && color.getOpacity() == 1) return color;
        Color behind = node.getParent() != null ? backgroundAt(node.getParent())
            : getScene() != null && getScene().getFill() instanceof Color fill ? fill : null;
        return over(color, behind);
    }

    private static Color over(Color front, Color back) {
        if (front == null || front.getOpacity() == 0) return back;
        if (front.getOpacity() == 1) return front;
        if (back == null) return front;
        double alpha = front.getOpacity() + back.getOpacity() * (1 - front.getOpacity());
        double weight = back.getOpacity() * (1 - front.getOpacity());
        return new Color((front.getRed() * front.getOpacity() + back.getRed() * weight) / alpha,
            (front.getGreen() * front.getOpacity() + back.getGreen() * weight) / alpha,
            (front.getBlue() * front.getOpacity() + back.getBlue() * weight) / alpha, alpha);
    }

    private static double linear(double value) {
        return value <= 0.04045 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
    }

    void setMetrics(TitleBarMetrics metrics, double sceneWidth, double sceneHeight) {
        double width = Math.ceil(metrics.reservedWidth(sceneWidth));
        double height = Math.ceil(metrics.minimumHeight(sceneHeight));
        double top = Math.ceil(metrics.contentOffset(sceneHeight));
        if (reservedWidth != width || minimumHeight != height || contentTop != top) {
            contentTop = top;
            reservedWidth = width;
            minimumHeight = height;
            requestLayout();
        }
    }

    @Override
    protected double computeMinWidth(double height) {
        return 0;
    }

    @Override
    protected double computePrefWidth(double height) {
        return viewport.prefWidth(height) + reservedWidth;
    }

    @Override
    protected double computeMinHeight(double width) {
        return Math.max(minimumHeight, contentTop + viewport.minHeight(Math.max(0, width - reservedWidth)));
    }

    @Override
    protected double computePrefHeight(double width) {
        return Math.max(minimumHeight, contentTop + viewport.prefHeight(Math.max(0, width - reservedWidth)));
    }

    @Override
    protected void layoutChildren() {
        viewport.resizeRelocate(0, contentTop, Math.max(0, getWidth() - reservedWidth), Math.max(0, getHeight() - contentTop));
    }
}
