package org.a8043.cwaFX.window;

import animatefx.animation.*;
import cn.hutool.core.util.ReflectUtil;
import javafx.animation.*;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.event.EventHandler;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.Font;
import javafx.stage.Stage;
import javafx.util.Duration;
import lombok.Getter;
import org.a8043.cwaFX.I18n;
import org.a8043.cwaFX.annotations.bean.Bean;
import org.a8043.cwaFX.commands.CommandContext;
import org.a8043.cwaFX.commands.CommandPalette;
import org.a8043.cwaFX.commands.CommandRegistry;
import org.a8043.cwaFX.events.KeyPressEvent;
import org.a8043.cwaFX.keyMapping.KeyMappings;
import org.a8043.cwaFX.navigation.PageRegistry;
import org.a8043.cwaFX.navigation.WindowNavigation;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.Function;

@Bean(single = false)
public class Window {
    private final WindowCreator windowCreator;
    @Getter
    private final String name;
    /**
     * Underlying Stage for title, icon, size, window state and close-event configuration.
     * Use {@link #show()} to display NATIVE/CUSTOM windows so native initialization runs.
     * Do not replace their Scene/root, change StageStyle or install another native window procedure.
     *
     * @return this window's Stage
     */
    @Getter
    private final Stage stage;
    /**
     * Content container for pages, modals and notifications, separate from the title bar.
     * Navigation updates this container without replacing custom title bar content.
     *
     * @return the live application content pane
     */
    @Getter
    private final StackPane pane = new StackPane();
    private final Scene scene;
    private final WindowChrome chrome;
    private boolean applyingChrome;
    private VBox notificationContainer;
    @Getter
    private final WindowStatus status;
    private final int defaultWidth;
    private final int defaultHeight;
    private boolean resettingPlacement;
    private final WindowNavigation navigation;
    private final List<Runnable> listenerCleanup = new ArrayList<>();
    private final Set<ModalController<?>> modals = new LinkedHashSet<>();
    private ModalController<CommandPalette> commandPalette;
    private final Set<NotificationController> notifications = new LinkedHashSet<>();
    @Getter
    private boolean disposed;

    Window(WindowCreator windowCreator, String name, Stage stage, int defaultWidth, int defaultHeight) {
        this(windowCreator, name, stage, defaultWidth, defaultHeight, WindowOptions.system());
    }

    Window(WindowCreator windowCreator, String name, Stage stage, int defaultWidth, int defaultHeight, WindowOptions options) {
        this.windowCreator = windowCreator;
        this.name = name;
        this.stage = stage;
        this.defaultWidth = defaultWidth;
        this.defaultHeight = defaultHeight;
        scene = new Scene(pane);
        // An unshown Stage has NaN coordinates, which cannot be saved as JSON numbers.
        status = new WindowStatus(stage.getWidth(), stage.getHeight(),
            Double.isFinite(stage.getX()) ? stage.getX() : 0,
            Double.isFinite(stage.getY()) ? stage.getY() : 0, stage.isMaximized());
        navigation = new WindowNavigation(windowCreator.getContext().getBean(PageRegistry.class, "PageRegistry"),
            this::displayContent);

        listen(stage.widthProperty(), (obs, oldVal, newVal) -> {
            if (!recordGeometry() || !Double.isFinite(newVal.doubleValue()) || newVal.doubleValue() <= 0) return;
            status.setWidth(newVal.doubleValue());
            windowCreator.updateStatusJson(this);
        });
        listen(stage.heightProperty(), (obs, oldVal, newVal) -> {
            if (!recordGeometry() || !Double.isFinite(newVal.doubleValue()) || newVal.doubleValue() <= 0) return;
            status.setHeight(newVal.doubleValue());
            windowCreator.updateStatusJson(this);
        });
        listen(stage.xProperty(), (obs, oldVal, newVal) -> {
            if (!recordGeometry() || !Double.isFinite(newVal.doubleValue())) return;
            status.setX(newVal.doubleValue());
            windowCreator.updateStatusJson(this);
        });
        listen(stage.yProperty(), (obs, oldVal, newVal) -> {
            if (!recordGeometry() || !Double.isFinite(newVal.doubleValue())) return;
            status.setY(newVal.doubleValue());
            windowCreator.updateStatusJson(this);
        });
        listen(stage.maximizedProperty(), (obs, oldVal, newVal) -> {
            status.setMaximized(newVal);
            windowCreator.updateStatusJson(this);
        });

        KeyMappings keyMappings = windowCreator.getContext().getBean(KeyMappings.class, "KeyMappings");
        EventHandler<KeyEvent> keyHandler = event -> {
            var mapping = keyMappings.resolve(event, scene.getFocusOwner());
            if (mapping != null) {
                event.consume();
                windowCreator.getContext().getCwaFX().notifyEvent(new KeyPressEvent(mapping.getName()));
            }
        };
        scene.addEventHandler(KeyEvent.KEY_PRESSED, keyHandler);
        listenerCleanup.add(() -> scene.removeEventHandler(KeyEvent.KEY_PRESSED, keyHandler));

        stage.setScene(scene);
        updateStyle();
        setup(pane);
        chrome = new WindowChrome(stage, pane, options);
    }

    private boolean recordGeometry() {
        return !resettingPlacement && !applyingChrome && !stage.isMaximized() && !stage.isIconified() && !stage.isFullScreen();
    }

    void resetPlacement() {
        requireActive();
        WindowStatus placement = WindowCreator.correctPlacement(null, defaultWidth, defaultHeight);
        resettingPlacement = true;
        try {
            stage.setFullScreen(false);
            stage.setIconified(false);
            stage.setMaximized(false);
            stage.setWidth(placement.getWidth());
            stage.setHeight(placement.getHeight());
            stage.setX(placement.getX());
            stage.setY(placement.getY());
            status.setWidth(placement.getWidth());
            status.setHeight(placement.getHeight());
            status.setX(placement.getX());
            status.setY(placement.getY());
            status.setMaximized(false);
        } finally {
            resettingPlacement = false;
        }
        windowCreator.updateStatusJson(this);
    }

    /**
     * Shows this window on the FX thread, preparing and installing native title bar integration
     * before display in NATIVE/CUSTOM mode. Use this method for enhanced modes so initialization
     * and failure cleanup run; direct Stage {@code show()} or {@code showAndWait()} bypass them.
     *
     * <p>Hiding the Stage detaches native bindings; showing it again obtains a fresh native handle
     * and reinstalls them. If initialization fails, this display attempt is cleaned up and the
     * window is hidden; the caller may correct the cause and retry.
     *
     * @throws IllegalStateException if called outside the FX thread, the window is disposed,
     *                               native integration fails, or an earlier runtime title bar
     *                               failure prevents reuse
     */
    public void show() {
        requireActive();
        applyingChrome = chrome.mode() != TitleBarMode.SYSTEM;
        try {
            chrome.show();
        } finally {
            applyingChrome = false;
        }
    }

    /**
     * Returns the mode fixed at window creation; it cannot be changed at runtime.
     *
     * @return the non-null title bar mode
     */
    public TitleBarMode getTitleBarMode() {
        return chrome.mode();
    }

    /**
     * Returns the requested appearance, which may differ from the effective native theme
     * when CUSTOM mode automatically chooses button contrast from CSS.
     *
     * @return the non-null requested appearance
     */
    public TitleBarAppearance getTitleBarAppearance() {
        return chrome.appearance();
    }

    /**
     * Returns the current CUSTOM content, including a framework-created {@link WindowTitleBar}.
     * Native window buttons are outside this node. Modify attached content on the FX thread.
     *
     * @return the content node, or {@code null} in other modes or after disposal
     */
    public Node getTitleBarContent() {
        return chrome.content();
    }

    /**
     * Updates NATIVE/CUSTOM appearance on the FX thread. A hidden window stores the request
     * for its next display; a visible window applies it immediately. Unsupported explicit
     * attributes fail without fallback. CUSTOM caption and text colors must be styled with CSS.
     *
     * <p>If a native update fails, the previous configuration is retained and restoration is
     * attempted. If restoration also fails, the Stage is hidden to avoid a partially updated frame.
     *
     * @param appearance the non-null replacement appearance
     * @throws NullPointerException          if {@code appearance} is {@code null}
     * @throws IllegalArgumentException      if CUSTOM mode is given native caption or text colors
     * @throws UnsupportedOperationException if an explicit attribute is unsupported by the OS
     * @throws IllegalStateException         if called outside the FX thread, the window is disposed,
     *                                       the mode is SYSTEM, or a native update fails
     */
    public void setTitleBarAppearance(TitleBarAppearance appearance) {
        requireActive();
        chrome.setAppearance(appearance);
    }

    /**
     * Replaces CUSTOM title bar content on the FX thread, preserving the native window buttons.
     * Passing {@code null} creates a fresh built-in {@link WindowTitleBar}. Passing the current
     * non-null content has no effect. A replaced framework-created component is closed;
     * application-supplied bindings, listeners and component lifecycles remain the caller's responsibility.
     *
     * @param node unattached replacement content, the current content, or {@code null} for the default
     * @throws IllegalArgumentException if a different node already belongs to a parent or Scene
     * @throws IllegalStateException    if called outside the FX thread, the window is disposed,
     *                                  the mode is not CUSTOM, or native geometry updating fails
     * @see TitleBarRole
     */
    public void setTitleBarContent(Node node) {
        requireActive();
        chrome.setContent(node);
    }

    public <T> void navigate(String pageName, T parameter) {
        requireActive();
        navigation.navigate(pageName, parameter);
    }

    public <T, R> void navigate(String pageName, T parameter, Consumer<? super R> onResult) {
        requireActive();
        navigation.navigate(pageName, parameter, onResult);
    }

    public <T> void replace(String pageName, T parameter) {
        requireActive();
        navigation.replace(pageName, parameter);
    }

    public void back() {
        requireActive();
        navigation.back();
    }

    public <R> void back(R result) {
        requireActive();
        navigation.back(result);
    }

    public boolean canGoBack() {
        return navigation.canGoBack();
    }

    private void displayContent(Node node) {
        if (node == null) {
            pane.getChildren().clear();
            return;
        }
        Objects.requireNonNull(node, "The node to display must not be null.");
        if (pane.getChildren().isEmpty()) {
            pane.getChildren().add(node);
        } else {
            pane.getChildren().set(0, node);
        }
    }

    private <T> void listen(ObservableValue<T> property, ChangeListener<T> listener) {
        property.addListener(listener);
        listenerCleanup.add(() -> property.removeListener(listener));
    }

    static void requireFxThread() {
        if (!Platform.isFxApplicationThread()) {
            throw new IllegalStateException("Window operations require the JavaFX application thread.");
        }
    }

    private void requireActive() {
        requireFxThread();
        if (disposed) throw new IllegalStateException("Window has been disposed: " + name);
    }

    /**
     * Permanently releases this window on the FX thread. Repeated calls have no effect.
     * Hiding or closing the Stage alone preserves it for reuse. Cleanup continues after
     * callback failures, which are reported after all resources have been released.
     */
    public void dispose() {
        requireFxThread();
        if (disposed) return;
        disposed = true;
        List<Runnable> cleanup = new ArrayList<>();
        cleanup.add(chrome::close);
        cleanup.addAll(listenerCleanup);
        listenerCleanup.clear();
        for (ModalController<?> modal : List.copyOf(modals)) cleanup.add(modal::finishClose);
        for (NotificationController notice : List.copyOf(notifications)) cleanup.add(notice::dispose);
        cleanup.add(navigation::close);
        cleanup.add(() -> {
            pane.getChildren().clear();
            if (notificationContainer != null) notificationContainer.getChildren().clear();
            notificationContainer = null;
            scene.setRoot(new StackPane());
        });
        cleanup.add(stage::hide);
        cleanup.add(() -> stage.setScene(null));
        cleanup.add(() -> windowCreator.removeWindow(this));
        Throwable failure = null;
        for (Runnable action : cleanup) {
            try {
                action.run();
            } catch (RuntimeException | Error exception) {
                if (failure == null) failure = exception;
                else if (failure != exception) failure.addSuppressed(exception);
            }
        }
        if (failure instanceof Error error) throw error;
        if (failure != null) throw new IllegalStateException("Window cleanup failed: " + name, failure);
    }

    private static final Duration MODAL_OPEN_DURATION = Duration.millis(220);
    private static final Duration MODAL_CLOSE_DURATION = Duration.millis(180);

    /**
     * Opens the explicitly registered commands for this window. No shortcut is installed automatically.
     */
    public ModalController<CommandPalette> showCommandPalette() {
        requireActive();
        if (commandPalette != null && !commandPalette.isClosing()) {
            commandPalette.getNode().focusSearch();
            return commandPalette;
        }
        Node previousFocus = scene.getFocusOwner();
        CommandRegistry registry = windowCreator.getContext().getBean(CommandRegistry.class, "CommandRegistry");
        CommandPalette view = new CommandPalette(registry, new CommandContext(this));
        view.maxWidthProperty().bind(javafx.beans.binding.Bindings.max(160,
            javafx.beans.binding.Bindings.min(560, pane.widthProperty().subtract(64))));
        view.maxHeightProperty().bind(javafx.beans.binding.Bindings.max(120, pane.heightProperty().subtract(128)));
        ModalController<CommandPalette> controller = showModal(I18n.get("command.title"), view);
        commandPalette = controller;
        view.setOnCloseRequest(() -> {
            view.close();
            controller.close();
        });
        controller.addCleanup(() -> {
            view.close();
            view.maxWidthProperty().unbind();
            view.maxHeightProperty().unbind();
            if (commandPalette == controller) {
                commandPalette = null;
                if (!disposed && previousFocus != null && previousFocus.getScene() == scene)
                    previousFocus.requestFocus();
            }
        });
        Platform.runLater(view::focusSearch);
        return controller;
    }

    public <N extends Node> ModalController<N> showModal(String name, N node) {
        requireActive();
        VBox modal = new VBox();
        modal.getStyleClass().add("modal");

        Button closeButton = new Button("×");
        closeButton.getStyleClass().add("modal-close-button");

        Label titleLabel = new Label(name);
        titleLabel.getStyleClass().add("modal-title");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox titleBar = new HBox(titleLabel, spacer, closeButton);
        titleBar.getStyleClass().add("modal-header");
        titleBar.setAlignment(Pos.CENTER_LEFT);

        VBox contentBox = new VBox(node);
        contentBox.getStyleClass().add("modal-content");

        modal.getChildren().addAll(titleBar, contentBox);

        AnchorPane modalPane = new AnchorPane(modal);
        modalPane.getStyleClass().add("modal-bg");
        ModalController<N> controller = new ModalController<>(this, node, modalPane);

        Runnable recenter = () -> {
            double w = modal.getWidth();
            double h = modal.getHeight();
            if (w <= 0 || h <= 0) {
                return;
            }
            AnchorPane.setLeftAnchor(modal, (pane.getWidth() - w) / 2);
            AnchorPane.setTopAnchor(modal, (pane.getHeight() - h) / 2);
        };

        ChangeListener<Number> listener = (obs, o, n) -> recenter.run();
        modal.widthProperty().addListener(listener);
        modal.heightProperty().addListener(listener);
        pane.widthProperty().addListener(listener);
        pane.heightProperty().addListener(listener);
        controller.setCleanup(() -> {
            modal.widthProperty().removeListener(listener);
            modal.heightProperty().removeListener(listener);
            pane.widthProperty().removeListener(listener);
            pane.heightProperty().removeListener(listener);
            closeButton.setOnAction(null);
        });
        modals.add(controller);

        closeButton.setOnAction(e -> controller.close());

        modalPane.setOpacity(0);
        pane.getChildren().add(modalPane);

        pane.applyCss();
        pane.layout();
        recenter.run();

        Platform.runLater(() -> {
            if (disposed || controller.isClosing()) return;
            recenter.run();
            controller.play(buildOpenAnimation(modalPane, modal));
        });

        return controller;
    }

    private static Animation buildOpenAnimation(AnchorPane modalPane, Node modal) {
        FadeTransition bg = new FadeTransition(MODAL_OPEN_DURATION, modalPane);
        bg.setFromValue(0);
        bg.setToValue(1);

        Timeline content = new Timeline(
            new KeyFrame(Duration.ZERO,
                new KeyValue(modal.scaleXProperty(), 0.94, Interpolator.EASE_OUT),
                new KeyValue(modal.scaleYProperty(), 0.94, Interpolator.EASE_OUT),
                new KeyValue(modal.opacityProperty(), 0, Interpolator.EASE_OUT)),
            new KeyFrame(MODAL_OPEN_DURATION,
                new KeyValue(modal.scaleXProperty(), 1, Interpolator.EASE_OUT),
                new KeyValue(modal.scaleYProperty(), 1, Interpolator.EASE_OUT),
                new KeyValue(modal.opacityProperty(), 1, Interpolator.EASE_OUT))
        );

        return new ParallelTransition(bg, content);
    }

    void closeModal(ModalController<?> controller) {
        controller.stopAnimation();
        AnchorPane modalPane = controller.getModalPane();

        if (disposed || !pane.getChildren().contains(modalPane)) {
            controller.finishClose();
            return;
        }

        Node modal = modalPane.getChildren().isEmpty() ? null : modalPane.getChildren().get(0);

        FadeTransition bg = new FadeTransition(MODAL_CLOSE_DURATION, modalPane);
        bg.setToValue(0);

        Animation closeAnim;
        if (modal == null) {
            closeAnim = bg;
        } else {
            Timeline content = new Timeline(
                new KeyFrame(Duration.ZERO,
                    new KeyValue(modal.scaleXProperty(), modal.getScaleX(), Interpolator.EASE_IN),
                    new KeyValue(modal.scaleYProperty(), modal.getScaleY(), Interpolator.EASE_IN),
                    new KeyValue(modal.opacityProperty(), modal.getOpacity(), Interpolator.EASE_IN)),
                new KeyFrame(MODAL_CLOSE_DURATION,
                    new KeyValue(modal.scaleXProperty(), 0.94, Interpolator.EASE_IN),
                    new KeyValue(modal.scaleYProperty(), 0.94, Interpolator.EASE_IN),
                    new KeyValue(modal.opacityProperty(), 0, Interpolator.EASE_IN))
            );
            closeAnim = new ParallelTransition(bg, content);
        }

        closeAnim.setOnFinished(e -> controller.finishClose());
        controller.play(closeAnim);
    }

    void removeModal(ModalController<?> controller) {
        pane.getChildren().remove(controller.getModalPane());
        modals.remove(controller);
    }

    public void showTipModal(String text) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.setFont(new Font(12));
        Button button = new Button(I18n.get("modal.ok"));
        VBox box = new VBox(label, button);
        box.setAlignment(Pos.CENTER);
        ModalController<VBox> modalController = showModal(I18n.get("modal.info"), box);
        button.setOnAction(e -> modalController.close());
    }

    public NotificationController showNotification(String name, String title, String content) {
        requireActive();
        NotificationLocation location = windowCreator.getNotificationLocation();
        VBox container = getNotificationContainer(location);

        VBox card = buildNotificationCard(name, title, content);

        PauseTransition timer = null;
        int time = windowCreator.getNotificationTime();
        if (time > 0) {
            timer = new PauseTransition(Duration.millis(time));
        }

        NotificationController controller = new NotificationController(this, card, location, timer);
        notifications.add(controller);

        Button closeButton = (Button) card.getProperties().get("closeButton");
        closeButton.setOnAction(e -> controller.close());

        if (timer != null) {
            timer.setOnFinished(e -> controller.close());
        }

        if (isTop(location)) {
            container.getChildren().addFirst(card);
        } else {
            container.getChildren().add(card);
        }

        controller.play(entranceAnimation(card, location));
        if (timer != null) {
            timer.play();
        }
        return controller;
    }

    private VBox getNotificationContainer(NotificationLocation location) {
        if (notificationContainer == null) {
            notificationContainer = new VBox(10);
            notificationContainer.setPadding(new Insets(16));
            notificationContainer.setPickOnBounds(false);
            notificationContainer.setMaxWidth(Region.USE_PREF_SIZE);
            notificationContainer.setMaxHeight(Region.USE_PREF_SIZE);
        }
        notificationContainer.setAlignment(toPos(location));
        StackPane.setAlignment(notificationContainer, toPos(location));
        if (!pane.getChildren().contains(notificationContainer)) {
            pane.getChildren().add(notificationContainer);
        }
        notificationContainer.toFront();
        return notificationContainer;
    }

    void removeNotification(NotificationController controller) {
        Region card = controller.getNode();
        if (notificationContainer == null || !notificationContainer.getChildren().contains(card)) {
            controller.finishClose();
            return;
        }
        AnimationFX exit = exitAnimation(card, controller.getLocation());
        exit.setOnFinished(e -> controller.finishClose());
        controller.play(exit);
    }

    void forgetNotification(NotificationController controller) {
        if (notificationContainer != null) notificationContainer.getChildren().remove(controller.getNode());
        notifications.remove(controller);
    }

    private VBox buildNotificationCard(String name, String title, String content) {
        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("notification-title");

        Button closeButton = new Button("×");
        closeButton.getStyleClass().add("modal-close-button");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox header = new HBox(6);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getChildren().add(new ImageView() {{
            getStyleClass().add("notification-icon-" + name);
        }});
        header.getChildren().addAll(titleLabel, spacer, closeButton);

        Label contentLabel = new Label(content);
        contentLabel.getStyleClass().add("notification-content");
        contentLabel.setWrapText(true);

        VBox card = new VBox(4, header, contentLabel);
        card.getStyleClass().add("modal");
        card.setPadding(new Insets(10));
        card.setPrefWidth(300);
        card.setMaxWidth(Region.USE_PREF_SIZE);
        card.getProperties().put("closeButton", closeButton);
        return card;
    }

    void updateStyle() {
        scene.getStylesheets().setAll(windowCreator.getStyles());
    }

    private static boolean isTop(NotificationLocation location) {
        return location == NotificationLocation.TOP_LEFT
               || location == NotificationLocation.TOP_RIGHT
               || location == NotificationLocation.TOP_CENTER;
    }

    private static Pos toPos(NotificationLocation location) {
        return switch (location) {
            case TOP_LEFT -> Pos.TOP_LEFT;
            case TOP_RIGHT -> Pos.TOP_RIGHT;
            case BOTTOM_LEFT -> Pos.BOTTOM_LEFT;
            case BOTTOM_RIGHT -> Pos.BOTTOM_RIGHT;
            case TOP_CENTER -> Pos.TOP_CENTER;
            case BOTTOM_CENTER -> Pos.BOTTOM_CENTER;
        };
    }

    private static AnimationFX entranceAnimation(Node node, NotificationLocation location) {
        return switch (location) {
            case TOP_LEFT, BOTTOM_LEFT -> new FadeInLeft(node);
            case TOP_RIGHT, BOTTOM_RIGHT -> new FadeInRight(node);
            case TOP_CENTER -> new FadeInDown(node);
            case BOTTOM_CENTER -> new FadeInUp(node);
        };
    }

    private static AnimationFX exitAnimation(Node node, NotificationLocation location) {
        return switch (location) {
            case TOP_LEFT, BOTTOM_LEFT -> new FadeOutLeft(node);
            case TOP_RIGHT, BOTTOM_RIGHT -> new FadeOutRight(node);
            case TOP_CENTER -> new FadeOutUp(node);
            case BOTTOM_CENTER -> new FadeOutDown(node);
        };
    }

    private static void setup(Node node) {
        Function<ObservableList<Node>, Void> setupAndListen = list -> {
            list.forEach(Window::setup);
            list.addListener((ListChangeListener<Node>) change -> {
                while (change.next()) {
                    if (change.wasAdded()) {
                        change.getAddedSubList().forEach(Window::setup);
                    }
                }
            });
            return null;
        };

        Function<TabPane, Void> setupTabPane = pane -> {
            pane.getTabs().forEach(tab -> setup(tab.getContent()));
            pane.getTabs().addListener((ListChangeListener<Tab>) change -> {
                while (change.next()) {
                    if (change.wasAdded()) {
                        change.getAddedSubList().forEach(tab -> setup(tab.getContent()));
                    }
                }
            });
            return null;
        };

        if (node instanceof TabPane pane) {
            setupTabPane.apply(pane);
        } else if (node instanceof SplitPane pane) {
            setupAndListen.apply(pane.getItems());
        } else if (node instanceof Pane pane) {
            setupAndListen.apply(pane.getChildren());
        }

        if (node instanceof Button button) {
            ObservableList<Node> children = ReflectUtil.invoke(button, "getChildren");
            button.setOnMousePressed(event -> {
                Circle ripple = new Circle(event.getX(), event.getY(), 0, Color.WHITE);
                ripple.setOpacity(0.5);
                Rectangle clip = new Rectangle(button.getWidth(), button.getHeight());
                clip.setArcWidth(10);
                clip.setArcHeight(10);
                button.setClip(clip);
                children.add(ripple);
                Timeline timeline = new Timeline(new KeyFrame(Duration.ZERO,
                    new KeyValue(ripple.radiusProperty(), 0),
                    new KeyValue(ripple.opacityProperty(), 0.6)),
                    new KeyFrame(Duration.millis(300), new KeyValue(ripple.radiusProperty(), Math.sqrt(
                        Math.pow(button.getWidth(), 2) + Math.pow(button.getHeight(), 2))),
                        new KeyValue(ripple.opacityProperty(), 0)));
                timeline.setOnFinished(e -> children.remove(ripple));
                timeline.play();
            });
        }
    }
}
