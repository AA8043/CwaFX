package org.a8043.cwaFX.components;

import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.beans.InvalidationListener;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.event.EventHandler;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.geometry.Rectangle2D;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ComboBox;
import javafx.scene.control.IndexedCell;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.Skin;
import javafx.scene.control.skin.ComboBoxListViewSkin;
import javafx.scene.control.skin.VirtualFlow;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.shape.Rectangle;
import javafx.stage.PopupWindow;
import javafx.stage.Screen;
import javafx.stage.Window;
import javafx.stage.WindowEvent;
import javafx.util.Callback;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;

final class MaterialComboBoxSkin<T> extends ComboBoxListViewSkin<T> {
    private static final Duration ENTER_DURATION = Duration.millis(180);
    private static final Duration EXIT_DURATION = Duration.millis(120);
    private static final Duration SELECTION_DURATION = Duration.millis(100);

    private final ComboBox<T> comboBox;
    private final ListView<T> nativeList;
    private final MaterialListView<T> popupContent;
    private final Node arrow;
    private final Rectangle revealClip = new Rectangle();
    private final Region popupBoundsSpacer = new Region();
    private final DoubleProperty reveal = new SimpleDoubleProperty();
    private final List<Node> observedHierarchy = new ArrayList<>();
    private final InvalidationListener hierarchyChanged = _ -> observeHierarchy();
    private final InvalidationListener ownerChanged = _ -> checkOwner();
    private final InvalidationListener ownerPositionChanged = _ -> positionOverOwner();
    private final EventHandler<MouseEvent> outsidePress = event -> dismissOutside(event.getTarget());
    private final EventHandler<ScrollEvent> outsideScroll = event -> dismissOutside(event.getTarget());
    private final EventHandler<MouseEvent> popupPress = this::dismissFromPopupBackground;
    private final EventHandler<MouseEvent> popupRelease = this::dismissAfterSelection;
    private final EventHandler<KeyEvent> escapePressed = event -> {
        if (event.getCode() == KeyCode.ESCAPE && getSkinnable().isShowing()) {
            getSkinnable().hide();
            event.consume();
        }
    };
    private final EventHandler<WindowEvent> popupHidden = _ -> onPopupHidden();

    private PopupWindow popup;
    private Scene ownerScene;
    private Window ownerWindow;
    private Timeline animation;
    private double collapsedTop;
    private double collapsedBottom;
    private double menuOffset = Double.NaN;
    private Insets shadowInsets = Insets.EMPTY;
    private boolean syncingSelection;
    private boolean closing;
    private boolean disposed;

    @SuppressWarnings("unchecked")
    MaterialComboBoxSkin(MaterialComboBox<T> comboBox) {
        super(comboBox);
        this.comboBox = comboBox;
        // The superclass keeps its list for value synchronization, default cells and row measurement.
        nativeList = (ListView<T>) super.getPopupContent();
        nativeList.setVisible(false);
        popupContent = new MaterialListView<>() {
            @Override
            protected Skin<?> createDefaultSkin() {
                return new MaterialListViewSkin<>(this, SELECTION_DURATION);
            }

            @Override
            protected double computeMinHeight(double width) {
                return nativeList.minHeight(width);
            }

            @Override
            protected double computePrefHeight(double width) {
                return nativeList.prefHeight(width);
            }
        };
        configurePopupList();
        arrow = comboBox.lookup(".arrow-button > .arrow");
        popupBoundsSpacer.setManaged(false);
        popupBoundsSpacer.setMouseTransparent(true);
        registerInvalidationListener(reveal, _ -> updateClip());
        registerInvalidationListener(popupContent.layoutBoundsProperty(), _ -> {
            if (popupBoundsSpacer.getParent() != null) resizePopupBoundsSpacer();
            updateClip();
        });
        registerChangeListener(comboBox.disabledProperty(), _ -> checkOwner());
        registerChangeListener(comboBox.sceneProperty(), _ -> checkOwner());
        if (comboBox.isShowing()) show();
    }

    private void configurePopupList() {
        for (ListView<T> view : List.of(nativeList, popupContent)) {
            view.getStyleClass().add("material-combo-box-popup");
            view.getStylesheets().add(MaterialComboBox.STYLESHEET);
        }
        popupContent.setId(nativeList.getId());
        popupContent.setManaged(false);
        popupContent.setFocusTraversable(false);
        // Keep the keyboard mappings JavaFX installs on combo box lists.
        for (String key : List.of("selectFirstRowByDefault", "editableComboBox")) {
            popupContent.getProperties().put(key, nativeList.getProperties().get(key));
        }
        popupContent.itemsProperty().bind(nativeList.itemsProperty());
        popupContent.placeholderProperty().bind(nativeList.placeholderProperty());
        updatePopupCellFactory();
        popupContent.setOnKeyPressed(nativeList.getOnKeyPressed());
        popupContent.addEventFilter(MouseEvent.MOUSE_RELEASED, popupRelease);
        registerChangeListener(nativeList.getSelectionModel().selectedIndexProperty(), _ -> syncPopupSelection());
        registerChangeListener(popupContent.getSelectionModel().selectedIndexProperty(), _ -> {
            if (syncingSelection || !comboBox.isShowing() && popup == null) return;
            syncingSelection = true;
            try {
                int selected = popupContent.getSelectionModel().getSelectedIndex();
                if (selected < 0) nativeList.getSelectionModel().clearSelection();
                else nativeList.getSelectionModel().clearAndSelect(selected);
            } finally {
                syncingSelection = false;
            }
        });
        registerChangeListener(comboBox.visibleRowCountProperty(), _ -> popupContent.requestLayout());
        registerChangeListener(comboBox.cellFactoryProperty(), _ -> updatePopupCellFactory());
        registerChangeListener(comboBox.converterProperty(), _ -> popupContent.refresh());
    }

    private void updatePopupCellFactory() {
        Callback<ListView<T>, ListCell<T>> factory = nativeList.getCellFactory();
        popupContent.setCellFactory(factory);
        nativeList.setCellFactory(_ -> factory.call(popupContent));
    }

    private void syncPopupSelection() {
        if (syncingSelection) return;
        int index = nativeList.getSelectionModel().getSelectedIndex();
        if (index == popupContent.getSelectionModel().getSelectedIndex()) return;
        syncingSelection = true;
        try {
            if (index < 0) popupContent.getSelectionModel().clearSelection();
            else popupContent.getSelectionModel().clearAndSelect(index);
        } finally {
            syncingSelection = false;
        }
    }

    @Override
    public Node getPopupContent() {
        return popupContent == null ? super.getPopupContent() : popupContent;
    }

    @Override
    public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
        if (attribute == AccessibleAttribute.FOCUS_ITEM && popupContent != null && comboBox.isShowing()) {
            return popupContent.queryAccessibleAttribute(attribute, parameters);
        }
        return super.queryAccessibleAttribute(attribute, parameters);
    }

    @Override
    public void show() {
        // ComboBoxListViewSkin can call show() from its constructor.
        if (popupContent == null) return;
        Scene scene = comboBox.getScene();
        if (disposed || scene == null || !canShow(scene.getWindow())) return;
        if (popup != null && !closing) return;

        syncPopupSelection();
        if (popup == null) {
            nativeList.applyCss();
            // Measuring the native list's width refreshes its virtual flow's item count.
            nativeList.prefWidth(-1);
            popupContent.requestLayout();
            Bounds owner = comboBox.localToScreen(comboBox.getLayoutBounds());
            setMenuWidth(owner == null ? comboBox.getWidth() : owner.getWidth());
            popupContent.setOpacity(0);
            super.show();
            Scene popupScene = popupContent.getScene();
            if (popupScene == null || !(popupScene.getWindow() instanceof PopupWindow window) || !window.isShowing()) {
                setMenuWidth(Region.USE_COMPUTED_SIZE);
                popupContent.setOpacity(1);
                return;
            }
            // Align using the menu body, including when the popup has a shadow.
            window.setAnchorLocation(PopupWindow.AnchorLocation.CONTENT_TOP_LEFT);
            observePopup(window, scene);
            if (popup == null) return;
            prepareReveal();
            popupContent.setOpacity(1);
        } else {
            closing = false;
            popupContent.setMouseTransparent(false);
            popupContent.requestFocus();
        }
        animate(true);
    }

    @Override
    public void hide() {
        if (popup == null) return;
        if (disposed || !canShow(ownerWindow) || getSkinnable().getScene() != ownerScene) {
            super.hide();
        } else if (!closing) {
            closing = true;
            popupContent.setMouseTransparent(true);
            // The popup stays onscreen briefly. Redirected owner keystrokes now reach
            // the popup root instead of the list, which could otherwise change the value.
            popup.getScene().getRoot().requestFocus();
            animate(false);
        }
    }

    private void animate(boolean opening) {
        double previousReveal = reveal.get();
        double rotation = arrow.getRotate();
        stopAnimation();
        if (popupContent.getClip() != revealClip) startClipping();
        animation = new Timeline(
            new KeyFrame(Duration.ZERO,
                new KeyValue(reveal, previousReveal, MaterialEasing.STANDARD),
                new KeyValue(arrow.rotateProperty(), rotation, MaterialEasing.STANDARD)),
            new KeyFrame(opening ? ENTER_DURATION : EXIT_DURATION,
                new KeyValue(reveal, opening ? 1 : 0,
                    opening ? MaterialEasing.STANDARD : MaterialEasing.STANDARD_ACCELERATE),
                new KeyValue(arrow.rotateProperty(), opening ? 180 : 0, MaterialEasing.STANDARD)));
        animation.setOnFinished(_ -> {
            animation = null;
            if (opening) stopClipping();
            else super.hide();
        });
        animation.play();
    }

    private void prepareReveal() {
        Bounds owner = comboBox.localToScreen(comboBox.getLayoutBounds());
        if (owner != null) alignMenuHorizontally(owner);
        popup.getScene().getRoot().applyCss();
        popup.getScene().getRoot().layout();
        if (owner != null) alignSelectedRow(owner);

        double top = popupContent.localToScreen(0, 0).getY();
        double height = popupContent.getHeight();
        if (owner != null && Double.isFinite(menuOffset) && height > 0) {
            collapsedTop = Math.clamp((owner.getMinY() - top) / height, 0, 1);
            collapsedBottom = Math.clamp((owner.getMaxY() - top) / height, 0, 1);
        } else {
            collapsedTop = owner != null && top < owner.getMinY() ? 1 : 0;
            collapsedBottom = collapsedTop;
        }
        reveal.set(0);
    }

    private void startClipping() {
        Bounds paintedBounds = popupContent.getBoundsInLocal();
        shadowInsets = new Insets(-paintedBounds.getMinY(), paintedBounds.getMaxX() - popupContent.getWidth(),
            paintedBounds.getMaxY() - popupContent.getHeight(), -paintedBounds.getMinX());
        // Keep the popup window at its full painted size while the list's clip changes.
        if (popupContent.getParent() instanceof Pane root) {
            resizePopupBoundsSpacer();
            root.getChildren().add(popupBoundsSpacer);
        }
        updateClip();
        popupContent.setClip(revealClip);
    }

    private void resizePopupBoundsSpacer() {
        Bounds bounds = popupContent.localToParent(new BoundingBox(-shadowInsets.getLeft(), -shadowInsets.getTop(),
            popupContent.getWidth() + shadowInsets.getLeft() + shadowInsets.getRight(),
            popupContent.getHeight() + shadowInsets.getTop() + shadowInsets.getBottom()));
        popupBoundsSpacer.resizeRelocate(bounds.getMinX(), bounds.getMinY(), bounds.getWidth(), bounds.getHeight());
    }

    private void stopClipping() {
        popupContent.setClip(null);
        if (popupBoundsSpacer.getParent() instanceof Pane root) root.getChildren().remove(popupBoundsSpacer);
    }

    private void alignSelectedRow(Bounds owner) {
        int index = comboBox.getSelectionModel() == null ? -1 : comboBox.getSelectionModel().getSelectedIndex();
        if (index < 0 || index >= popupContent.getItems().size()
            || !(popupContent.lookup(".virtual-flow") instanceof VirtualFlow<?> flow)) return;

        // Ask the virtual flow for the actual cell, including the height supplied by a custom cell factory.
        flow.scrollTo(index);
        flow.layout();
        IndexedCell<?> selected = flow.getVisibleCell(index);
        if (selected == null) return;

        Rectangle2D screen = screenBounds(owner);
        double height = popupContent.getHeight();
        double idealTop = owner.getCenterY() - rowCenter(selected);
        double fittedTop = fitToScreen(idealTop, height, screen);
        if (Math.abs(fittedTop - idealTop) >= 1) {
            flow.scrollPixels(fittedTop - idealTop);
            flow.layout();
            selected = flow.getVisibleCell(index);
            if (selected == null) return;
            idealTop = owner.getCenterY() - rowCenter(selected);
        }
        menuOffset = idealTop - owner.getCenterY();
        setMenuTop(fitToScreen(idealTop, height, screen));
    }

    private double rowCenter(IndexedCell<?> cell) {
        return popupContent.sceneToLocal(cell.localToScene(cell.getLayoutBounds())).getCenterY();
    }

    private void positionOverOwner() {
        if (popup == null) return;
        Bounds owner = comboBox.localToScreen(comboBox.getLayoutBounds());
        if (owner == null) return;
        alignMenuHorizontally(owner);
        if (Double.isFinite(menuOffset)) {
            setMenuTop(fitToScreen(owner.getCenterY() + menuOffset, popupContent.getHeight(), screenBounds(owner)));
        }
    }

    private void alignMenuHorizontally(Bounds owner) {
        double width = owner.getWidth();
        setMenuWidth(width);
        popupContent.resize(width, popupContent.getHeight());
        Bounds menu = popupContent.localToScreen(popupContent.getLayoutBounds());
        double offset = owner.getMinX() - menu.getMinX();
        if (Math.abs(offset) >= 0.5) popup.setAnchorX(popup.getAnchorX() + offset);
    }

    private void setMenuWidth(double width) {
        popupContent.setMinWidth(width);
        popupContent.setPrefWidth(width);
        popupContent.setMaxWidth(width);
    }

    private void setMenuTop(double top) {
        double currentTop = popupContent.localToScreen(0, 0).getY();
        if (Math.abs(top - currentTop) >= 0.5) popup.setAnchorY(popup.getAnchorY() + top - currentTop);
    }

    private static Rectangle2D screenBounds(Bounds owner) {
        var screens = Screen.getScreensForRectangle(owner.getCenterX(), owner.getCenterY(), 1, 1);
        return (screens.isEmpty() ? Screen.getPrimary() : screens.getFirst()).getVisualBounds();
    }

    private static double fitToScreen(double top, double height, Rectangle2D screen) {
        return Math.clamp(top, screen.getMinY(), Math.max(screen.getMinY(), screen.getMaxY() - height));
    }

    private void updateClip() {
        double height = popupContent.getHeight();
        double progress = reveal.get();
        double remaining = 1 - progress;
        double top = height * collapsedTop * remaining - shadowInsets.getTop() * progress;
        double bottom = height * (collapsedBottom * remaining + progress) + shadowInsets.getBottom() * progress;
        revealClip.setX(-shadowInsets.getLeft());
        revealClip.setY(top);
        revealClip.setWidth(popupContent.getWidth() + shadowInsets.getLeft() + shadowInsets.getRight());
        revealClip.setHeight(Math.max(0, bottom - top));
    }

    @Override
    protected void layoutChildren(double x, double y, double width, double height) {
        // The superclass may clear and reselect the same value while laying out its list.
        boolean wasSyncing = syncingSelection;
        syncingSelection = true;
        try {
            super.layoutChildren(x, y, width, height);
        } finally {
            syncingSelection = wasSyncing;
        }
        syncPopupSelection();
        positionOverOwner();
    }

    private void stopAnimation() {
        if (animation != null) {
            animation.stop();
            animation = null;
        }
    }

    private void observePopup(PopupWindow window, Scene scene) {
        popup = window;
        ownerScene = scene;
        ownerWindow = window.getOwnerWindow();
        // The native auto-hide paths close the window before notifying the combo box.
        // Route dismissal through ComboBox.hide() so the skin can finish the animation.
        popup.setAutoHide(false);
        popup.setHideOnEscape(false);
        popup.addEventFilter(MouseEvent.MOUSE_PRESSED, popupPress);
        popup.addEventFilter(KeyEvent.KEY_PRESSED, escapePressed);
        popup.addEventHandler(WindowEvent.WINDOW_HIDDEN, popupHidden);
        ownerWindow.addEventFilter(MouseEvent.MOUSE_PRESSED, outsidePress);
        ownerWindow.addEventFilter(ScrollEvent.SCROLL, outsideScroll);
        ownerWindow.addEventFilter(KeyEvent.KEY_PRESSED, escapePressed);
        ownerWindow.showingProperty().addListener(ownerChanged);
        ownerWindow.focusedProperty().addListener(ownerChanged);
        ownerWindow.xProperty().addListener(ownerPositionChanged);
        ownerWindow.yProperty().addListener(ownerPositionChanged);
        scene.windowProperty().addListener(ownerChanged);
        comboBox.localToSceneTransformProperty().addListener(ownerPositionChanged);
        observeHierarchy();
    }

    private void dismissOutside(Object target) {
        if (getSkinnable().isShowing() && !isWithin(target, getSkinnable())) {
            getSkinnable().hide();
        }
    }

    private void dismissFromPopupBackground(MouseEvent event) {
        if (getSkinnable().isShowing() && !isWithin(event.getTarget(), popupContent)) {
            getSkinnable().hide();
        }
    }

    private void dismissAfterSelection(MouseEvent event) {
        if (!isHideOnClick()) return;
        for (Node node = event.getTarget() instanceof Node target ? target : null;
             node != null && node != popupContent; node = node.getParent()) {
            if (node instanceof ScrollBar) return;
        }
        comboBox.hide();
    }

    private static boolean isWithin(Object target, Node ancestor) {
        for (Node node = target instanceof Node source ? source : null; node != null; node = node.getParent()) {
            if (node == ancestor) return true;
        }
        return false;
    }

    private boolean canShow(Window window) {
        if (window == null || !window.isShowing() || getSkinnable().isDisabled()) return false;
        for (Node node = getSkinnable(); node != null; node = node.getParent()) {
            if (!node.isVisible()) return false;
        }
        return true;
    }

    private void checkOwner() {
        if (popup != null && (!canShow(ownerWindow) || !ownerWindow.isFocused()
            || getSkinnable().getScene() != ownerScene || ownerScene.getWindow() != ownerWindow)) {
            super.hide();
        }
    }

    private void observeHierarchy() {
        unobserveHierarchy();
        for (Node node = getSkinnable(); node != null; node = node.getParent()) {
            observedHierarchy.add(node);
            node.parentProperty().addListener(hierarchyChanged);
            node.visibleProperty().addListener(hierarchyChanged);
        }
        if (!canShow(ownerWindow)) super.hide();
    }

    private void unobserveHierarchy() {
        for (Node node : observedHierarchy) {
            node.parentProperty().removeListener(hierarchyChanged);
            node.visibleProperty().removeListener(hierarchyChanged);
        }
        observedHierarchy.clear();
    }

    private void onPopupHidden() {
        stopAnimation();
        unobserveHierarchy();
        popup.removeEventFilter(MouseEvent.MOUSE_PRESSED, popupPress);
        popup.removeEventFilter(KeyEvent.KEY_PRESSED, escapePressed);
        popup.removeEventHandler(WindowEvent.WINDOW_HIDDEN, popupHidden);
        ownerWindow.removeEventFilter(MouseEvent.MOUSE_PRESSED, outsidePress);
        ownerWindow.removeEventFilter(ScrollEvent.SCROLL, outsideScroll);
        ownerWindow.removeEventFilter(KeyEvent.KEY_PRESSED, escapePressed);
        ownerWindow.showingProperty().removeListener(ownerChanged);
        ownerWindow.focusedProperty().removeListener(ownerChanged);
        ownerWindow.xProperty().removeListener(ownerPositionChanged);
        ownerWindow.yProperty().removeListener(ownerPositionChanged);
        ownerScene.windowProperty().removeListener(ownerChanged);
        comboBox.localToSceneTransformProperty().removeListener(ownerPositionChanged);
        stopClipping();
        setMenuWidth(Region.USE_COMPUTED_SIZE);
        popup.setAnchorLocation(PopupWindow.AnchorLocation.WINDOW_TOP_LEFT);
        popup = null;
        ownerScene = null;
        ownerWindow = null;
        closing = false;
        menuOffset = Double.NaN;
        popupContent.setMouseTransparent(false);
        popupContent.setOpacity(1);
        arrow.setRotate(0);
        getSkinnable().hide();
    }

    @Override
    public void dispose() {
        disposed = true;
        super.hide();
        popupContent.removeEventFilter(MouseEvent.MOUSE_RELEASED, popupRelease);
        popupContent.setOnKeyPressed(null);
        popupContent.itemsProperty().unbind();
        popupContent.placeholderProperty().unbind();
        popupContent.setSkin(null);
        super.dispose();
    }
}
