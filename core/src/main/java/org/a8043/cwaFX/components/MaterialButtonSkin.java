package org.a8043.cwaFX.components;

import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.beans.InvalidationListener;
import javafx.beans.value.ChangeListener;
import javafx.css.PseudoClass;
import javafx.event.EventHandler;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.skin.LabeledSkinBase;
import javafx.scene.input.*;
import javafx.scene.layout.Pane;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Rectangle;
import javafx.stage.Window;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Default skin using the same label layout and measurements as JavaFX buttons.
 */
public class MaterialButtonSkin extends LabeledSkinBase<MaterialButton> {
    private static final boolean MAC = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("mac");
    private static final KeyCombination DEFAULT_KEY = new KeyCodeCombination(KeyCode.ENTER);
    private static final KeyCombination CANCEL_KEY = new KeyCodeCombination(KeyCode.ESCAPE);
    private static final double CORNER_RADIUS = 20;
    private static final PseudoClass HOVER_MOTION = PseudoClass.getPseudoClass("cwa-hover-motion");

    private final Group content = new Group();
    private final Pane rippleLayer = new Pane();
    private final Rectangle rippleClip = new Rectangle();
    private final MaterialSpinner spinner = new MaterialSpinner(18);
    private final List<Timeline> ripples = new ArrayList<>();
    private final List<Node> observedTree = new ArrayList<>();
    private Scene observedScene;
    private Window observedWindow;
    private boolean mouseDown;
    private KeyCode armedKey;
    private boolean disposed;
    private final InvalidationListener hierarchyChanged = _ -> observeTree();
    private final ChangeListener<Window> windowChanged = (_, _, current) -> observeWindow(current);
    private final InvalidationListener showingChanged = _ -> updateState();
    private final Runnable defaultAction = this::fireIfShowing;
    private final Runnable cancelAction = this::fireIfShowing;
    private final EventHandler<MouseEvent> mousePressed = this::mousePressed;
    private final EventHandler<MouseEvent> mouseReleased = this::mouseReleased;
    private final EventHandler<MouseEvent> mouseEntered = _ -> {
        if (mouseDown) getSkinnable().arm();
    };
    private final EventHandler<MouseEvent> mouseExited = _ -> {
        if (mouseDown) getSkinnable().disarm();
    };
    private final EventHandler<KeyEvent> keyPressed = this::keyPressed;
    private final EventHandler<KeyEvent> keyReleased = this::keyReleased;

    /**
     * Creates the default skin with input handling, press ripples, and a loading indicator.
     *
     * @param button the button managed by this skin
     */
    public MaterialButtonSkin(MaterialButton button) {
        super(button);
        content.getStyleClass().add("button-content");
        content.setAutoSizeChildren(false);
        content.setManaged(false);
        rippleLayer.getStyleClass().add("button-ripple-layer");
        rippleLayer.setManaged(false);
        rippleLayer.setMouseTransparent(true);
        rippleLayer.setClip(rippleClip);
        spinner.getStyleClass().add("button-loading-indicator");
        spinner.setManaged(false);
        spinner.colorProperty().bind(button.textFillProperty());
        updateChildren();

        button.addEventHandler(MouseEvent.MOUSE_PRESSED, mousePressed);
        button.addEventHandler(MouseEvent.MOUSE_RELEASED, mouseReleased);
        button.addEventHandler(MouseEvent.MOUSE_ENTERED, mouseEntered);
        button.addEventHandler(MouseEvent.MOUSE_EXITED, mouseExited);
        button.addEventHandler(KeyEvent.KEY_PRESSED, keyPressed);
        button.addEventHandler(KeyEvent.KEY_RELEASED, keyReleased);
        registerChangeListener(button.loadingProperty(), _ -> updateState());
        registerChangeListener(button.disabledProperty(), _ -> updateState());
        registerChangeListener(button.hoverProperty(), _ ->
            button.pseudoClassStateChanged(HOVER_MOTION, isShowing() && canActivate()));
        registerChangeListener(button.focusedProperty(), _ -> {
            if (!button.isFocused()) cancelPress();
        });
        registerChangeListener(button.rippleEnabledProperty(), _ -> {
            if (!button.isRippleEnabled()) clearRipples();
        });
        registerChangeListener(button.sceneProperty(), _ -> observeScene(button.getScene()));
        registerChangeListener(button.defaultButtonProperty(), _ ->
            updateAccelerator(DEFAULT_KEY, button.isDefaultButton(), defaultAction));
        registerChangeListener(button.cancelButtonProperty(), _ ->
            updateAccelerator(CANCEL_KEY, button.isCancelButton(), cancelAction));
        observeScene(button.getScene());
        observeTree();
    }

    @Override
    protected void updateChildren() {
        super.updateChildren();
        // The superclass calls this method before this skin's fields have been initialized.
        if (content != null) {
            List<Node> nodes = List.copyOf(getChildren());
            getChildren().clear();
            content.getChildren().setAll(nodes);
            getChildren().setAll(content, rippleLayer, spinner);
        }
    }

    @Override
    protected void layoutChildren(double x, double y, double width, double height) {
        super.layoutChildren(x, y, width, height);
        // LabeledSkinBase may append a mnemonic underline during label layout.
        for (Node child : List.copyOf(getChildren())) {
            if (child != content && child != rippleLayer && child != spinner) {
                getChildren().remove(child);
                content.getChildren().add(child);
            }
        }
        MaterialButton button = getSkinnable();
        rippleLayer.resizeRelocate(0, 0, button.getWidth(), button.getHeight());
        rippleClip.setWidth(button.getWidth());
        rippleClip.setHeight(button.getHeight());
        double arc = Math.min(2 * CORNER_RADIUS, Math.min(button.getWidth(), button.getHeight()));
        rippleClip.setArcWidth(arc);
        rippleClip.setArcHeight(arc);
        double size = Math.max(0, Math.min(18, Math.min(width, height)));
        spinner.resizeRelocate((button.getWidth() - size) / 2, (button.getHeight() - size) / 2, size, size);
    }

    private boolean canActivate() {
        MaterialButton button = getSkinnable();
        return !button.isDisabled() && !button.isLoading();
    }

    private void mousePressed(MouseEvent event) {
        if (event.getButton() != MouseButton.PRIMARY || event.isSecondaryButtonDown()
            || event.isMiddleButtonDown() || !canActivate() || armedKey != null) return;
        MaterialButton button = getSkinnable();
        mouseDown = true;
        if (button.isFocusTraversable()) button.requestFocus();
        button.arm();
        playRipple(event.getX(), event.getY());
    }

    private void mouseReleased(MouseEvent event) {
        if (event.getButton() != MouseButton.PRIMARY || !mouseDown) return;
        MaterialButton button = getSkinnable();
        boolean fire = button.isArmed() && button.contains(event.getX(), event.getY());
        cancelPress();
        if (fire) button.fire();
    }

    private static boolean activationKey(KeyCode code) {
        return code == KeyCode.SPACE || !MAC && code == KeyCode.ENTER;
    }

    private void keyPressed(KeyEvent event) {
        if (!activationKey(event.getCode()) || event.isAltDown() || event.isControlDown()
            || event.isMetaDown() || event.isShiftDown() || !canActivate()) return;
        if (armedKey == null && !mouseDown) {
            armedKey = event.getCode();
            getSkinnable().arm();
        }
        event.consume();
    }

    private void keyReleased(KeyEvent event) {
        if (event.getCode() != armedKey) return;
        boolean fire = getSkinnable().isArmed();
        cancelPress();
        if (fire) getSkinnable().fire();
        event.consume();
    }

    private void cancelPress() {
        mouseDown = false;
        armedKey = null;
        getSkinnable().disarm();
    }

    private boolean isShowing() {
        if (observedWindow == null || !observedWindow.isShowing()) return false;
        for (Node node : observedTree) {
            if (!node.isVisible()) return false;
        }
        return true;
    }

    private void fireIfShowing() {
        if (isShowing()) getSkinnable().fire();
    }

    private void playRipple(double x, double y) {
        MaterialButton button = getSkinnable();
        Duration duration = button.getRippleDuration();
        if (!button.isRippleEnabled() || !isShowing() || duration == null
            || !Double.isFinite(duration.toMillis()) || duration.lessThanOrEqualTo(Duration.ZERO)) return;
        Circle circle = new Circle(x, y, 0, button.getRippleColor());
        circle.setManaged(false);
        circle.setOpacity(0.6);
        rippleLayer.getChildren().add(circle);
        Timeline animation = new Timeline(
            new KeyFrame(Duration.ZERO, new KeyValue(circle.radiusProperty(), 0),
                new KeyValue(circle.opacityProperty(), 0.6)),
            new KeyFrame(duration,
                new KeyValue(circle.radiusProperty(), Math.hypot(button.getWidth(), button.getHeight())),
                new KeyValue(circle.opacityProperty(), 0)));
        ripples.add(animation);
        animation.setOnFinished(_ -> {
            rippleLayer.getChildren().remove(circle);
            ripples.remove(animation);
        });
        animation.play();
    }

    private void clearRipples() {
        ripples.forEach(Timeline::stop);
        ripples.clear();
        rippleLayer.getChildren().clear();
    }

    private void updateState() {
        MaterialButton button = getSkinnable();
        boolean showing = isShowing();
        if (!showing || !canActivate()) {
            button.pseudoClassStateChanged(HOVER_MOTION, false);
            cancelPress();
            clearRipples();
        }
        content.setVisible(!button.isLoading());
        spinner.setVisible(button.isLoading());
        spinner.setRunning(button.isLoading() && showing);
        button.requestLayout();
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
        cancelPress();
        clearRipples();
        if (observedScene != null) {
            observedScene.windowProperty().removeListener(windowChanged);
            removeAccelerators();
            removeMnemonics();
        }
        observedScene = scene;
        if (scene != null) scene.windowProperty().addListener(windowChanged);
        observeWindow(scene == null ? null : scene.getWindow());
        MaterialButton button = getSkinnable();
        updateAccelerator(DEFAULT_KEY, button.isDefaultButton(), defaultAction);
        updateAccelerator(CANCEL_KEY, button.isCancelButton(), cancelAction);
    }

    private void observeWindow(Window window) {
        if (observedWindow != null) observedWindow.showingProperty().removeListener(showingChanged);
        observedWindow = window;
        if (window != null) window.showingProperty().addListener(showingChanged);
        updateState();
    }

    private void updateAccelerator(KeyCombination key, boolean enabled, Runnable action) {
        if (observedScene == null) return;
        if (enabled) observedScene.getAccelerators().put(key, action);
        else observedScene.getAccelerators().remove(key, action);
    }

    private void removeAccelerators() {
        observedScene.getAccelerators().remove(DEFAULT_KEY, defaultAction);
        observedScene.getAccelerators().remove(CANCEL_KEY, cancelAction);
    }

    private void removeMnemonics() {
        // LabeledSkinBase registers mnemonics during layout but leaves them in a detached scene.
        List<Mnemonic> mnemonics = observedScene.getMnemonics().values().stream()
            .flatMap(List::stream).filter(mnemonic -> mnemonic.getNode() == getSkinnable()).toList();
        mnemonics.forEach(observedScene::removeMnemonic);
    }

    /**
     * Releases input listeners, scene accelerators, mnemonics, and animations installed by this skin.
     */
    @Override
    public void dispose() {
        if (disposed) return;
        disposed = true;
        MaterialButton button = getSkinnable();
        button.pseudoClassStateChanged(HOVER_MOTION, false);
        cancelPress();
        clearRipples();
        unobserveTree();
        if (observedScene != null) {
            observedScene.windowProperty().removeListener(windowChanged);
            removeAccelerators();
            removeMnemonics();
            observedScene = null;
        }
        if (observedWindow != null) {
            observedWindow.showingProperty().removeListener(showingChanged);
            observedWindow = null;
        }
        spinner.setRunning(false);
        spinner.colorProperty().unbind();
        button.removeEventHandler(MouseEvent.MOUSE_PRESSED, mousePressed);
        button.removeEventHandler(MouseEvent.MOUSE_RELEASED, mouseReleased);
        button.removeEventHandler(MouseEvent.MOUSE_ENTERED, mouseEntered);
        button.removeEventHandler(MouseEvent.MOUSE_EXITED, mouseExited);
        button.removeEventHandler(KeyEvent.KEY_PRESSED, keyPressed);
        button.removeEventHandler(KeyEvent.KEY_RELEASED, keyReleased);
        super.dispose();
        content.getChildren().clear();
    }
}
