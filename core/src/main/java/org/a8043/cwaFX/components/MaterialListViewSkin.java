package org.a8043.cwaFX.components;

import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.beans.value.ChangeListener;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.collections.WeakListChangeListener;
import javafx.event.EventHandler;
import javafx.geometry.NodeOrientation;
import javafx.geometry.Orientation;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ListCell;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.skin.ListViewSkin;
import javafx.scene.control.skin.VirtualFlow;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.transform.Translate;
import javafx.stage.Window;
import javafx.util.Duration;

import java.util.BitSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

final class MaterialListViewSkin<T> extends ListViewSkin<T> {
    private static final double DEFAULT_CELL_LENGTH = 48;
    private static final double INSERT_DISTANCE = 12;
    private static final double LOADING_FOOTER_PADDING = 6;
    private static final Duration INSERT_DURATION = Duration.millis(180);
    private static final Duration SCROLL_DURATION = Duration.millis(150);

    private final MaterialListView<T> list;
    private final ListFlow<T> flow;
    private final MaterialListCellMotion<T> cellMotion;
    private final MaterialSpinner spinner = new MaterialSpinner(22);
    private final Map<ListCell<T>, EntryMotion> entries = new IdentityHashMap<>();
    private final ListChangeListener<T> itemsChanged = this::itemsChanged;
    private final WeakListChangeListener<T> weakItemsChanged = new WeakListChangeListener<>(itemsChanged);
    private final EventHandler<? super ScrollEvent> nativeScroll;
    private final EventHandler<ScrollEvent> emptyScroll = this::handleEmptyScroll;
    private final EventHandler<MouseEvent> stopWheelMotion = _ -> stopSmoothScroll();
    private final Runnable postLayout = this::afterLayout;
    private final ChangeListener<Window> sceneWindowChanged = (_, _, value) -> observeWindow(value);
    private final ChangeListener<Boolean> windowShowingChanged = (_, _, _) -> updateVisibility();

    private BitSet pendingAdditions = new BitSet();
    private ObservableList<T> observedItems;
    private Scene scene;
    private Window window;
    private double contentWidth;
    private double contentHeight;
    private boolean loadingFooterLaidOut;
    private Timeline scrollAnimation;
    private double remainingScroll;
    private Timeline bounceAnimation;
    private Node bouncingContent;
    private final Translate bounceOffset = new Translate();
    private boolean viewportCheckQueued;
    private boolean endLoadQueued;
    private boolean disposed;

    MaterialListViewSkin(MaterialListView<T> list) {
        this(list, Duration.millis(180));
    }

    MaterialListViewSkin(MaterialListView<T> list, Duration selectionDuration) {
        super(list);
        this.list = list;
        flow = (ListFlow<T>) getVirtualFlow();
        cellMotion = new MaterialListCellMotion<>(flow, list, selectionDuration, this::isShowing);
        nativeScroll = flow.getOnScroll();
        spinner.getStyleClass().add("material-list-view-spinner");
        spinner.setManaged(false);
        spinner.setVisible(false);
        spinner.setAccessibleRole(AccessibleRole.PROGRESS_INDICATOR);
        getChildren().add(spinner);

        observeItems();
        observeScene();
        registerInvalidationListener(list.itemsProperty(), _ -> observeItems());
        registerChangeListener(list.sceneProperty(), _ -> observeScene());
        registerChangeListener(list.visibleProperty(), _ -> updateVisibility());
        registerChangeListener(list.loadingProperty(), _ -> updateVisibility());
        registerChangeListener(list.orientationProperty(), _ -> stopMotion());
        registerChangeListener(list.smoothScrollEnabledProperty(), _ -> stopSmoothScroll());
        registerChangeListener(flow.positionProperty(), _ -> {
            if (flow.verticalBar().isPressed() && flow.getPosition() >= 1 && isVertical()) reachEnd();
        });
        flow.setOnScroll(this::handleScroll);
        flow.addEventFilter(MouseEvent.MOUSE_PRESSED, stopWheelMotion);
        list.addEventHandler(ScrollEvent.SCROLL, emptyScroll);
    }

    @Override
    protected VirtualFlow<ListCell<T>> createVirtualFlow() {
        return new ListFlow<>();
    }

    private void observeItems() {
        if (observedItems != null) observedItems.removeListener(weakItemsChanged);
        observedItems = list.getItems();
        if (observedItems != null) observedItems.addListener(weakItemsChanged);
        stopMotion();
    }

    private int itemCount() {
        return observedItems == null ? 0 : observedItems.size();
    }

    private void itemsChanged(ListChangeListener.Change<? extends T> change) {
        if (!isShowing()) {
            pendingAdditions.clear();
            return;
        }
        while (change.next()) {
            if (change.wasUpdated()) continue;

            int from = change.getFrom();
            boolean inserted = change.wasAdded() && !change.wasReplaced();
            if (from >= pendingAdditions.length()) {
                if (inserted) pendingAdditions.set(from, change.getTo());
                continue;
            }
            BitSet shifted = new BitSet();
            for (int index = pendingAdditions.nextSetBit(0); index >= 0;
                 index = pendingAdditions.nextSetBit(index + 1)) {
                if (change.wasPermutated()) {
                    shifted.set(index >= from && index < change.getTo() ? change.getPermutation(index) : index);
                } else if (index < from) {
                    shifted.set(index);
                } else if (index >= from + change.getRemovedSize()) {
                    shifted.set(index - change.getRemovedSize() + change.getAddedSize());
                }
            }
            if (inserted) shifted.set(from, change.getTo());
            pendingAdditions = shifted;
        }
    }

    private void playInsertions(double viewportLength) {
        if (pendingAdditions.isEmpty() || flow.getCellCount() != itemCount()) return;

        int order = 0;
        for (ListCell<T> cell : flow.realizedCells()) {
            int index = cell.getIndex();
            if (index >= 0 && pendingAdditions.get(index) && intersectsViewport(cell, viewportLength)) {
                EntryMotion previous = entries.get(cell);
                if (previous != null) previous.stop();
                EntryMotion motion = new EntryMotion(cell, Duration.millis(30L * order++));
                entries.put(cell, motion);
                motion.animation.play();
            }
        }
        pendingAdditions.clear();
    }

    private final class EntryMotion {
        private final ListCell<T> cell;
        private final Translate offset;
        private final Timeline animation;
        private final InvalidationListener reuse = _ -> stop();

        EntryMotion(ListCell<T> cell, Duration delay) {
            this.cell = cell;
            double direction = flow.getEffectiveNodeOrientation() == NodeOrientation.RIGHT_TO_LEFT ? 1 : -1;
            offset = new Translate(direction * INSERT_DISTANCE, 0);
            animation = new Timeline(new KeyFrame(INSERT_DURATION,
                new KeyValue(offset.xProperty(), 0, MaterialEasing.STANDARD_DECELERATE)));
            animation.setDelay(delay);
            animation.setOnFinished(_ -> stop());
            cell.getTransforms().add(offset);
            cell.indexProperty().addListener(reuse);
            cell.itemProperty().addListener(reuse);
            cell.emptyProperty().addListener(reuse);
        }

        void stop() {
            animation.stop();
            cell.indexProperty().removeListener(reuse);
            cell.itemProperty().removeListener(reuse);
            cell.emptyProperty().removeListener(reuse);
            cell.getTransforms().remove(offset);
            entries.remove(cell);
        }
    }

    private void handleScroll(ScrollEvent event) {
        double amount = -event.getDeltaY();
        boolean verticalInput = isVertical() && isShowing() && !list.isDisabled()
            && Double.isFinite(amount) && amount != 0 && Math.abs(amount) >= Math.abs(event.getDeltaX())
            && !event.isShiftDown() && !event.isControlDown() && !event.isAltDown() && !event.isMetaDown();
        if (!verticalInput) {
            nativeScroll.handle(event);
            return;
        }

        boolean downward = amount > 0;
        boolean atBoundary = downward ? atEnd() : flow.getPosition() <= 0;
        if (atBoundary || !flow.verticalBar().isVisible() || event.getDeltaX() != 0 || event.isDirect() || event.isInertia()
            || !list.isSmoothScrollEnabled()) {
            stopSmoothScroll();
            nativeScroll.handle(event);
            if (downward && atEnd()) reachEnd();
            return;
        }

        double length = viewportLength();
        amount = switch (event.getTextDeltaYUnits()) {
            case PAGES -> -event.getTextDeltaY() * length;
            case LINES -> -event.getTextDeltaY() * Math.min(cellLength(length), length / 8);
            case NONE -> amount;
        };
        if (!Double.isFinite(amount) || amount == 0) return;
        event.consume();
        smoothScroll(amount);
    }

    private void handleEmptyScroll(ScrollEvent event) {
        if (itemCount() == 0 && isVertical() && event.getDeltaY() < 0 && !event.isShiftDown()) reachEnd();
    }

    private void smoothScroll(double amount) {
        double queued = Math.signum(remainingScroll) == Math.signum(amount) ? remainingScroll : 0;
        stopSmoothScroll();
        double limit = 2 * viewportLength();
        remainingScroll = Math.clamp(queued + amount, -limit, limit);
        var distance = new SimpleDoubleProperty();
        var animation = new Timeline(new KeyFrame(SCROLL_DURATION,
            new KeyValue(distance, remainingScroll, MaterialEasing.STANDARD)));
        distance.addListener((_, previous, value) -> {
            if (scrollAnimation != animation) return;
            double step = value.doubleValue() - previous.doubleValue();
            remainingScroll -= step;
            flow.scrollPixels(step);
            if (step > 0 && atEnd()) {
                stopSmoothScroll();
                reachEnd();
            } else if (step < 0 && flow.getPosition() <= 0) {
                stopSmoothScroll();
            }
        });
        scrollAnimation = animation;
        animation.setOnFinished(_ -> stopSmoothScroll());
        animation.play();
    }

    private void stopSmoothScroll() {
        Timeline previous = scrollAnimation;
        scrollAnimation = null;
        if (previous != null) previous.stop();
        remainingScroll = 0;
    }

    private boolean atEnd() {
        return !flow.verticalBar().isVisible() || flow.getPosition() >= 1;
    }

    private void reachEnd() {
        if (!isShowing() || list.isDisabled()) return;
        playBounce();
        if (endLoadQueued || !list.canLoadMore()) return;
        endLoadQueued = true;
        Platform.runLater(() -> {
            endLoadQueued = false;
            if (isShowing() && isVertical() && atEnd()) list.requestMore();
        });
    }

    private void playBounce() {
        if (bounceAnimation != null) return;
        ListCell<T> first = flow.getFirstVisibleCell();
        if (first == null) return;

        // Shift the clipped cell sheet without moving the scrollbar or changing the flow position.
        bouncingContent = first.getParent();
        bouncingContent.getTransforms().add(bounceOffset);
        bounceAnimation = new Timeline(
            new KeyFrame(Duration.millis(75), new KeyValue(bounceOffset.yProperty(), -8, MaterialEasing.STANDARD_DECELERATE)),
            new KeyFrame(Duration.millis(220), new KeyValue(bounceOffset.yProperty(), 0, MaterialEasing.STANDARD)));
        bounceAnimation.setOnFinished(_ -> stopBounce());
        bounceAnimation.play();
    }

    private void stopBounce() {
        if (bounceAnimation == null) return;
        bounceAnimation.stop();
        bounceAnimation = null;
        bouncingContent.getTransforms().remove(bounceOffset);
        bouncingContent = null;
        bounceOffset.setY(0);
    }

    private void stopMotion() {
        stopSmoothScroll();
        stopBounce();
        List.copyOf(entries.values()).forEach(EntryMotion::stop);
        cellMotion.stop();
        pendingAdditions.clear();
    }

    @Override
    protected void layoutChildren(double x, double y, double width, double height) {
        boolean showFooter = spinner.isVisible();
        // A list that fits before loading may need to scroll once the footer takes up space.
        boolean keepEnd = showFooter && !loadingFooterLaidOut && isVertical() && itemCount() > 0 && atEnd();
        loadingFooterLaidOut = showFooter;
        double padding = 2 * LOADING_FOOTER_PADDING;
        double size = Math.min(spinner.prefWidth(-1), Math.max(0, Math.min(width, height - padding)));
        double footerHeight = showFooter ? Math.min(height, size + padding) : 0;
        contentWidth = width;
        contentHeight = height - footerHeight;
        flow.setLoadingFooterHeight(footerHeight);
        super.layoutChildren(x, y, width, contentHeight);
        if (keepEnd) flow.setPosition(1);
        if (showFooter) {
            spinner.resizeRelocate(x + (width - size) / 2, y + contentHeight + (footerHeight - size) / 2, size, size);
            spinner.toFront();
        }
        if (scene == null || window == null) updateCapacity(viewportLength());
    }

    private void afterLayout() {
        updateVisibility();
        double length = viewportLength();
        updateCapacity(length);
        if (!isShowing() || length <= 0) return;
        playInsertions(length);
        if (isVertical() && list.needsViewportLoadCheck() && !viewportCheckQueued) {
            viewportCheckQueued = true;
            Platform.runLater(() -> {
                viewportCheckQueued = false;
                if (isShowing() && isVertical() && viewportLength() > 0 && flow.getCellCount() == itemCount()) {
                    list.checkViewportLoad(itemCount() == 0 || !flow.verticalBar().isVisible());
                }
            });
        }
    }

    private void updateCapacity(double length) {
        int count = length > 0 ? (int) Math.max(1, Math.floor(length / cellLength(length))) : 0;
        list.setEstimatedViewportItemCount(count);
    }

    private double viewportLength() {
        if (contentWidth <= 0 || contentHeight <= 0) return 0;
        double length = flow.getViewportLength();
        if (itemCount() > 0 && length > 0) return length;
        return isVertical() ? contentHeight : contentWidth;
    }

    private double cellLength(double viewportLength) {
        double fixedSize = list.getFixedCellSize();
        if (fixedSize > 0 && Double.isFinite(fixedSize)) return fixedSize;

        double total = 0;
        int count = 0;
        for (ListCell<T> cell : flow.realizedCells()) {
            if (intersectsViewport(cell, viewportLength)) {
                total += isVertical() ? cell.getHeight() : cell.getWidth();
                count++;
            }
        }
        return total > 0 ? total / count : DEFAULT_CELL_LENGTH;
    }

    private boolean intersectsViewport(ListCell<T> cell, double length) {
        double start = isVertical() ? cell.getLayoutY() : cell.getLayoutX();
        double size = isVertical() ? cell.getHeight() : cell.getWidth();
        return !cell.isEmpty() && size > 0 && start < length && start + size > 0;
    }

    private boolean isVertical() {
        return list.getOrientation() == Orientation.VERTICAL;
    }

    private boolean isShowing() {
        if (disposed || window == null || !window.isShowing()) return false;
        for (Node node = list; node != null; node = node.getParent()) {
            if (!node.isVisible()) return false;
        }
        return true;
    }

    private void updateVisibility() {
        boolean showing = isShowing();
        boolean showSpinner = showing && list.isLoading();
        if (spinner.isVisible() != showSpinner) {
            spinner.setVisible(showSpinner);
            list.requestLayout();
        }
        if (!showing) stopMotion();
    }

    private void observeScene() {
        if (scene != null) {
            scene.removePostLayoutPulseListener(postLayout);
            scene.windowProperty().removeListener(sceneWindowChanged);
        }
        scene = disposed ? null : list.getScene();
        if (scene != null) {
            scene.addPostLayoutPulseListener(postLayout);
            scene.windowProperty().addListener(sceneWindowChanged);
        }
        observeWindow(scene == null ? null : scene.getWindow());
    }

    private void observeWindow(Window value) {
        if (window != null) window.showingProperty().removeListener(windowShowingChanged);
        window = value;
        if (window != null) window.showingProperty().addListener(windowShowingChanged);
        updateVisibility();
    }

    @Override
    public void dispose() {
        if (disposed) return;
        disposed = true;
        observeScene();
        if (observedItems != null) observedItems.removeListener(weakItemsChanged);
        flow.setOnScroll(nativeScroll);
        flow.removeEventFilter(MouseEvent.MOUSE_PRESSED, stopWheelMotion);
        cellMotion.dispose();
        list.removeEventHandler(ScrollEvent.SCROLL, emptyScroll);
        list.setEstimatedViewportItemCount(0);
        getChildren().remove(spinner);
        super.dispose();
    }

    private static final class ListFlow<T> extends VirtualFlow<ListCell<T>> {
        private double loadingFooterHeight;

        void setLoadingFooterHeight(double height) {
            if (loadingFooterHeight == height) return;
            loadingFooterHeight = height;
            if (height == 0 && isVertical() && getVbar().isVisible()) {
                // The flow itself can stay the same height if the list is resized at the same time.
                double trackHeight = getHbar().isVisible() ? getHbar().getLayoutY() : getViewportLength();
                getVbar().resize(getVbar().getWidth(), trackHeight);
            }
            requestLayout();
        }

        @Override
        protected void layoutChildren() {
            super.layoutChildren();
            extendVerticalBar();
        }

        @Override
        public double scrollPixels(double delta) {
            double scrolled = super.scrollPixels(delta);
            extendVerticalBar();
            return scrolled;
        }

        private void extendVerticalBar() {
            ScrollBar bar = getVbar();
            if (loadingFooterHeight <= 0 || !isVertical() || !bar.isVisible()) return;

            bar.resize(bar.getWidth(), getHeight() + loadingFooterHeight);
            if (getHbar().isVisible()) bar.toFront();
        }

        List<ListCell<T>> realizedCells() {
            return getCells();
        }

        ScrollBar verticalBar() {
            return getVbar();
        }
    }
}
