package org.a8043.cwaFX.components;

import javafx.beans.DefaultProperty;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.css.PseudoClass;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.input.InputEvent;
import javafx.scene.layout.Background;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;

/**
 * Wraps a single content node with a translucent white cover and a top-aligned,
 * indeterminate {@link MaterialProgressBar} while busy. Busy content is disabled
 * through an internal parent, preserving the content's own disable property and bindings.
 * Construct and use on the JavaFX application thread.
 */
@DefaultProperty("content")
public class BusyPane extends Region {
    private static final PseudoClass BUSY = PseudoClass.getPseudoClass("busy");

    private final StackPane contentHolder = new StackPane();
    private final Region overlay = new Region();
    private final MaterialProgressBar progressBar = new MaterialProgressBar();
    private final BooleanProperty busy = new SimpleBooleanProperty(this, "busy", false) {
        @Override
        protected void invalidated() {
            pseudoClassStateChanged(BUSY, get());
        }
    };
    private final ObjectProperty<Node> content = new SimpleObjectProperty<>(this, "content") {
        @Override
        protected void invalidated() {
            Node node = get();
            if (node == null) contentHolder.getChildren().clear();
            else contentHolder.getChildren().setAll(node);
            requestLayout();
        }
    };

    /**
     * Creates an empty, non-busy pane.
     */
    public BusyPane() {
        getStyleClass().add("busy-pane");
        overlay.getStyleClass().add("busy-pane-overlay");
        overlay.setBackground(Background.fill(Color.color(1, 1, 1, 0.6)));
        overlay.setManaged(false);
        overlay.setPickOnBounds(true);
        overlay.visibleProperty().bind(busy);

        progressBar.getStyleClass().add("busy-pane-progress-bar");
        progressBar.setManaged(false);
        progressBar.setMouseTransparent(true);
        progressBar.visibleProperty().bind(busy);

        contentHolder.disableProperty().bind(busy);
        getChildren().addAll(contentHolder, overlay, progressBar);
        // Also blocks events directed at an already-focused descendant and keeps
        // scroll, touch, and context-menu gestures from reaching busy content.
        addEventFilter(InputEvent.ANY, event -> {
            if (isBusy()) event.consume();
        });
    }

    /**
     * Creates a non-busy pane wrapping the supplied content.
     *
     * @param content the content node, or {@code null} for an empty pane
     */
    public BusyPane(Node content) {
        this();
        setContent(content);
    }

    /**
     * {@return whether the content is covered and unavailable for interaction}
     */
    public final boolean isBusy() {
        return busy.get();
    }

    /**
     * Shows or hides the cover and progress bar without changing the content's layout.
     *
     * @param value whether the pane is busy
     */
    public final void setBusy(boolean value) {
        busy.set(value);
    }

    /**
     * {@return the bindable busy state, initially false}
     */
    public final BooleanProperty busyProperty() {
        return busy;
    }

    /**
     * {@return the wrapped node, or null when empty}
     */
    public final Node getContent() {
        return content.get();
    }

    /**
     * Replaces the wrapped content. Resizable content fills the available area within
     * its size constraints, and other content is centered, as in a {@link StackPane}.
     *
     * @param value the content node, or {@code null} to clear the pane
     */
    public final void setContent(Node value) {
        content.set(value);
    }

    /**
     * {@return the bindable content property, initially null}
     */
    public final ObjectProperty<Node> contentProperty() {
        return content;
    }

    @Override
    public Orientation getContentBias() {
        return contentHolder.getContentBias();
    }

    @Override
    protected void layoutChildren() {
        double width = getWidth();
        double height = getHeight();
        double left = snappedLeftInset();
        double top = snappedTopInset();
        contentHolder.resizeRelocate(left, top,
            Math.max(0, width - left - snappedRightInset()),
            Math.max(0, height - top - snappedBottomInset()));
        overlay.resizeRelocate(0, 0, width, height);
        progressBar.resizeRelocate(0, 0, width, Math.min(height, progressBar.prefHeight(width)));
    }

    @Override
    protected double computeMinWidth(double height) {
        double contentHeight = height < 0 ? -1 : Math.max(0, height - snappedTopInset() - snappedBottomInset());
        return snappedLeftInset() + contentHolder.minWidth(contentHeight) + snappedRightInset();
    }

    @Override
    protected double computeMinHeight(double width) {
        double contentWidth = width < 0 ? -1 : Math.max(0, width - snappedLeftInset() - snappedRightInset());
        return snappedTopInset() + contentHolder.minHeight(contentWidth) + snappedBottomInset();
    }

    @Override
    protected double computePrefWidth(double height) {
        double contentHeight = height < 0 ? -1 : Math.max(0, height - snappedTopInset() - snappedBottomInset());
        return snappedLeftInset() + contentHolder.prefWidth(contentHeight) + snappedRightInset();
    }

    @Override
    protected double computePrefHeight(double width) {
        double contentWidth = width < 0 ? -1 : Math.max(0, width - snappedLeftInset() - snappedRightInset());
        return snappedTopInset() + contentHolder.prefHeight(contentWidth) + snappedBottomInset();
    }
}
