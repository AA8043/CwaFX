package org.a8043.cwaFX.kit;

import javafx.beans.binding.Bindings;
import javafx.beans.binding.DoubleBinding;
import javafx.beans.property.ReadOnlyDoubleProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.layout.Region;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.function.ToDoubleFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Static helpers for JavaFX layout. */
public final class LayoutUtil {
    private static final BigDecimal MAX_PERCENT = BigDecimal.valueOf(100);
    private static final String DECIMAL = "[0-9]+(?:\\.[0-9]+)?|\\.[0-9]+";
    private static final Pattern PERCENT_SIZE = Pattern.compile(
        "\\s*(" + DECIMAL + ")\\s*%\\s*,\\s*(" + DECIMAL + ")\\s*%\\s*"
    );

    private LayoutUtil() {
    }

    /**
     * Binds a node's width and height to percentages of its direct parent's content area.
     * The binding follows changes to the parent's dimensions, insets, and identity.
     * Resizable regions use the result for all three layout size constraints. Other nodes
     * use their scale properties and retain their original layout bounds for positioning.
     * The parent must be a {@link Region} with a size allocated by its own layout.
     * Without such a parent, the size constraints use computed sizes and the scale factors use 1.
     *
     * @param node the node whose size constraints or scale properties will be bound
     * @param size comma-separated width and height percentages, for example {@code "50%, 25%"}
     * @throws NullPointerException if the node is null
     * @throws IllegalArgumentException if the size is malformed or a percentage is outside 0–100
     */
    public static void setPercentSize(Node node, String size) {
        Objects.requireNonNull(node, "node");
        if (size == null) {
            throw new IllegalArgumentException("Percent size is required, for example '50%, 25%'");
        }

        Matcher matcher = PERCENT_SIZE.matcher(size);
        if (!matcher.matches()) {
            throw new IllegalArgumentException("Expected width and height percentages, for example '50%, 25%'");
        }
        BigDecimal widthPercent = new BigDecimal(matcher.group(1));
        BigDecimal heightPercent = new BigDecimal(matcher.group(2));
        if (widthPercent.compareTo(MAX_PERCENT) > 0 || heightPercent.compareTo(MAX_PERCENT) > 0) {
            throw new IllegalArgumentException("Width and height percentages must be between 0% and 100%");
        }

        ObservableValue<Number> width = percentOfParent(node, widthPercent.movePointLeft(2).doubleValue(), true);
        ObservableValue<Number> height = percentOfParent(node, heightPercent.movePointLeft(2).doubleValue(), false);
        if (node instanceof Region region && region.isResizable()) {
            ObservableValue<Number> layoutWidth = width.orElse(Region.USE_COMPUTED_SIZE);
            ObservableValue<Number> layoutHeight = height.orElse(Region.USE_COMPUTED_SIZE);
            region.minWidthProperty().bind(layoutWidth);
            region.prefWidthProperty().bind(layoutWidth);
            region.maxWidthProperty().bind(layoutWidth);
            region.minHeightProperty().bind(layoutHeight);
            region.prefHeightProperty().bind(layoutHeight);
            region.maxHeightProperty().bind(layoutHeight);
        } else {
            node.scaleXProperty().bind(scaleTo(node, width, Bounds::getWidth));
            node.scaleYProperty().bind(scaleTo(node, height, Bounds::getHeight));
        }
    }

    private static ObservableValue<Number> percentOfParent(Node node, double fraction, boolean horizontal) {
        return node.parentProperty().flatMap(parent -> {
            if (!(parent instanceof Region container)) {
                return null;
            }

            ReadOnlyDoubleProperty outerSize = horizontal ? container.widthProperty() : container.heightProperty();
            return Bindings.createDoubleBinding(() -> {
                double insets = horizontal
                    ? container.snappedLeftInset() + container.snappedRightInset()
                    : container.snappedTopInset() + container.snappedBottomInset();
                return Math.max(0, outerSize.get() - insets) * fraction;
            }, outerSize, container.insetsProperty(), container.snapToPixelProperty());
        });
    }

    private static DoubleBinding scaleTo(Node node, ObservableValue<Number> size, ToDoubleFunction<Bounds> extent) {
        ReadOnlyObjectProperty<Bounds> layoutBounds = node.layoutBoundsProperty();
        return Bindings.createDoubleBinding(() -> {
            Number target = size.getValue();
            if (target == null) {
                return 1.0;
            }

            double scale = target.doubleValue() / extent.applyAsDouble(layoutBounds.get());
            return Double.isFinite(scale) ? scale : 1.0;
        }, size, layoutBounds);
    }
}
