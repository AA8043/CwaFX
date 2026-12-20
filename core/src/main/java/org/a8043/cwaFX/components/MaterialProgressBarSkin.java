package org.a8043.cwaFX.components;

import javafx.animation.AnimationTimer;
import javafx.beans.InvalidationListener;
import javafx.beans.value.ChangeListener;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.SkinBase;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.shape.Rectangle;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.List;

/**
 * Default skin with clipped, phase-shifted indicators and a single pulse-driven animation.
 */
public class MaterialProgressBarSkin extends SkinBase<MaterialProgressBar> {
    private final Region track = region("track");
    private final Region determinateBar = region("bar", "determinate-bar");
    private final Region primaryBar = region("bar", "indeterminate-bar", "primary-bar");
    private final Region secondaryBar = region("bar", "indeterminate-bar", "secondary-bar");
    private final Pane indicatorLayer = new Pane(determinateBar, primaryBar, secondaryBar);
    private final Rectangle clip = new Rectangle();
    private final MaterialProgressMotion motion;
    private final List<Node> observedTree = new ArrayList<>();
    private Scene observedScene;
    private Window observedWindow;
    private boolean running;
    private boolean disposed;
    private final InvalidationListener hierarchyChanged = _ -> observeTree();
    private final InvalidationListener showingChanged = _ -> updateState();
    private final ChangeListener<Window> windowChanged = (_, _, window) -> observeWindow(window);
    private final AnimationTimer timer = new AnimationTimer() {
        @Override
        public void handle(long now) {
            MaterialProgressBar bar = getSkinnable();
            motion.tick(now / 1_000_000.0, bar.getProgress(), bar.effectiveAnimationMillis());
            render();
            if (!motion.isActive()) stopTimer();
        }
    };

    /**
     * Creates a Material progress skin.
     *
     * @param bar the progress bar managed by this skin
     */
    public MaterialProgressBarSkin(MaterialProgressBar bar) {
        super(bar);
        motion = new MaterialProgressMotion(bar.getProgress());
        indicatorLayer.getStyleClass().add("progress-indicators");
        indicatorLayer.setManaged(false);
        indicatorLayer.setMouseTransparent(true);
        indicatorLayer.setClip(clip);
        getChildren().addAll(track, indicatorLayer);
        registerChangeListener(bar.progressProperty(), _ -> updateState());
        registerChangeListener(bar.animatedProperty(), _ -> updateState());
        registerChangeListener(bar.animationDurationProperty(), _ -> updateState());
        registerChangeListener(bar.sceneProperty(), _ -> observeScene(bar.getScene()));
        observeScene(bar.getScene());
        observeTree();
        render();
    }

    private static Region region(String... classes) {
        Region region = new Region();
        region.getStyleClass().setAll(classes);
        region.setManaged(false);
        region.setMouseTransparent(true);
        return region;
    }

    private void updateState() {
        if (disposed) return;
        MaterialProgressBar bar = getSkinnable();
        boolean showing = observedWindow != null && observedWindow.isShowing()
                          && observedTree.stream().allMatch(Node::isVisible);
        if (!showing || !bar.isAnimated()) {
            stopTimer();
            motion.settle(bar.getProgress());
            render();
        } else if (!running) {
            // Property changes only wake this timer. A burst of updates is consumed once
            // on the next pulse, including changes supplied by a bound Task property.
            motion.resetClock();
            running = true;
            timer.start();
        }
    }

    private void stopTimer() {
        timer.stop();
        running = false;
        motion.resetClock();
    }

    // Package-private for lifecycle verification without relying on timer internals.
    boolean isAnimationRunning() {
        return running;
    }

    private void render() {
        double determinateOpacity = motion.determinateOpacity();
        double indeterminateOpacity = motion.indeterminateOpacity();
        determinateBar.setOpacity(determinateOpacity);
        determinateBar.setVisible(determinateOpacity > 0);
        for (Region bar : List.of(primaryBar, secondaryBar)) {
            bar.setOpacity(indeterminateOpacity);
            bar.setVisible(indeterminateOpacity > 0);
        }
        getSkinnable().requestLayout();
    }

    @Override
    protected void layoutChildren(double x, double y, double width, double height) {
        track.resizeRelocate(x, y, width, height);
        indicatorLayer.resizeRelocate(x, y, width, height);
        clip.setWidth(width);
        clip.setHeight(height);
        clip.setArcWidth(height);
        clip.setArcHeight(height);
        determinateBar.resizeRelocate(0, 0, width * motion.displayed(), height);
        // Static indeterminate progress uses a representative frame, while pausing or
        // hiding an animated bar preserves the animation phase for the next appearance.
        double phase = getSkinnable().isAnimated() ? motion.phase() : 0.22;
        layoutSegment(primaryBar, MaterialProgressMotion.segment(phase), width, height);
        layoutSegment(secondaryBar, MaterialProgressMotion.segment(phase + 0.5), width, height);
    }

    private static void layoutSegment(Region bar, MaterialProgressMotion.Segment segment,
                                      double width, double height) {
        // Clip the geometry as well as the parent: no huge nodes or pixel snapping at
        // the end of a cycle, and exactly zero width when a segment is off the track.
        double left = Math.clamp(segment.tail(), 0, 1);
        double right = Math.clamp(segment.head(), 0, 1);
        bar.resizeRelocate(left * width, 0, Math.max(0, right - left) * width, height);
    }

    @Override
    protected double computeMinWidth(double height, double top, double right, double bottom, double left) {
        return left + right;
    }

    @Override
    protected double computeMinHeight(double width, double top, double right, double bottom, double left) {
        return top + 4 + bottom;
    }

    @Override
    protected double computePrefWidth(double height, double top, double right, double bottom, double left) {
        return left + 200 + right;
    }

    @Override
    protected double computePrefHeight(double width, double top, double right, double bottom, double left) {
        return top + 4 + bottom;
    }

    @Override
    protected double computeMaxWidth(double height, double top, double right, double bottom, double left) {
        return Double.MAX_VALUE;
    }

    @Override
    protected double computeMaxHeight(double width, double top, double right, double bottom, double left) {
        return getSkinnable().prefHeight(width);
    }

    private void observeTree() {
        unobserveTree();
        for (Node node = getSkinnable(); node != null; node = node.getParent()) {
            observedTree.add(node);
            node.visibleProperty().addListener(hierarchyChanged);
            node.parentProperty().addListener(hierarchyChanged);
        }
        updateState();
    }

    private void unobserveTree() {
        for (Node node : observedTree) {
            node.visibleProperty().removeListener(hierarchyChanged);
            node.parentProperty().removeListener(hierarchyChanged);
        }
        observedTree.clear();
    }

    private void observeScene(Scene scene) {
        if (observedScene != null) observedScene.windowProperty().removeListener(windowChanged);
        observedScene = scene;
        if (scene != null) scene.windowProperty().addListener(windowChanged);
        observeWindow(scene == null ? null : scene.getWindow());
    }

    private void observeWindow(Window window) {
        if (observedWindow != null) observedWindow.showingProperty().removeListener(showingChanged);
        observedWindow = window;
        if (window != null) window.showingProperty().addListener(showingChanged);
        updateState();
    }

    @Override
    public void dispose() {
        if (disposed) return;
        disposed = true;
        stopTimer();
        unobserveTree();
        if (observedScene != null) observedScene.windowProperty().removeListener(windowChanged);
        if (observedWindow != null) observedWindow.showingProperty().removeListener(showingChanged);
        observedScene = null;
        observedWindow = null;
        super.dispose();
    }
}
