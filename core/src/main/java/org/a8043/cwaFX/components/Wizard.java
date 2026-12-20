package org.a8043.cwaFX.components;

import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.StringProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;
import javafx.util.Callback;
import javafx.util.Duration;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;

/**
 * A wizard that asks the application for each next page and restores previous pages from history.
 * Keep page nodes under the wizard's ownership while they are current or in its history.
 * Construct and use on the JavaFX application thread.
 */
public class Wizard extends VBox {
    private static final Duration TRANSITION_DURATION = Duration.millis(240);
    private static final double SLIDE_DISTANCE = 16;

    private final StackPane pageHolder = new StackPane();
    private final MaterialButton previousButton = new MaterialButton("Previous");
    private final MaterialButton nextButton = new MaterialButton("Next");
    private final Deque<Node> previousPages = new ArrayDeque<>();

    private final ObjectProperty<Callback<Node, CompletionStage<? extends Node>>> nextPageProvider =
        new SimpleObjectProperty<>(this, "nextPageProvider");
    private final BooleanProperty nextAllowed = new SimpleBooleanProperty(this, "nextAllowed", true);
    private final ReadOnlyObjectWrapper<Node> currentPage = new ReadOnlyObjectWrapper<>(this, "currentPage");
    private final ReadOnlyBooleanWrapper busy = new ReadOnlyBooleanWrapper(this, "busy");
    private final ReadOnlyObjectWrapper<Throwable> lastError = new ReadOnlyObjectWrapper<>(this, "lastError");
    private Timeline transition;

    /**
     * Creates a wizard showing the initial page.
     *
     * @param initialPage a non-null page that is detached from any scene and parent
     */
    public Wizard(Node initialPage) {
        installPage(Objects.requireNonNull(initialPage, "initialPage"));
        currentPage.set(initialPage);
        getStyleClass().add("wizard");

        StackPane viewport = new StackPane(pageHolder);
        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(viewport.widthProperty());
        clip.heightProperty().bind(viewport.heightProperty());
        viewport.setClip(clip);
        BusyPane busyPane = new BusyPane(viewport);
        busyPane.busyProperty().bind(busy);
        setVgrow(busyPane, Priority.ALWAYS);

        previousButton.getStyleClass().add("wizard-previous");
        previousButton.setVariant(MaterialButton.Variant.TEXT);
        previousButton.disableProperty().bind(Bindings.createBooleanBinding(
            () -> isBusy() || previousPages.isEmpty(), busy, currentPage));
        previousButton.setOnAction(event -> goBack());
        nextButton.getStyleClass().add("wizard-next");
        nextButton.setVariant(MaterialButton.Variant.FILLED);
        nextButton.disableProperty().bind(busy.or(nextAllowed.not()).or(nextPageProvider.isNull()));
        nextButton.setOnAction(event -> requestNextPage());

        HBox navigation = new HBox(8, previousButton, nextButton);
        navigation.getStyleClass().add("wizard-navigation");
        navigation.setAlignment(Pos.CENTER_RIGHT);
        navigation.setPadding(new Insets(12));
        getChildren().addAll(busyPane, navigation);

        sceneProperty().addListener((observable, oldScene, newScene) -> {
            if (newScene == null && transition != null) finishTransition();
        });
    }

    /**
     * Sets the callback invoked with the current page on the JavaFX application thread.
     * The callback returns promptly with a stage for a detached page, or with a stage that
     * completes with {@code null} to stay on the current page. The stage may complete on any thread.
     *
     * @param provider the callback, or {@code null} to disable forward navigation
     */
    public final void setNextPageProvider(Callback<Node, CompletionStage<? extends Node>> provider) {
        nextPageProvider.set(provider);
    }

    /** {@return the callback used to compute the next page, or null when unset} */
    public final Callback<Node, CompletionStage<? extends Node>> getNextPageProvider() {
        return nextPageProvider.get();
    }

    /** {@return the bindable property for the next-page callback} */
    public final ObjectProperty<Callback<Node, CompletionStage<? extends Node>>> nextPageProviderProperty() {
        return nextPageProvider;
    }

    /** {@return whether the application allows forward navigation} */
    public final boolean isNextAllowed() {
        return nextAllowed.get();
    }

    /**
     * Controls whether the application allows forward navigation.
     *
     * @param allowed whether forward navigation is allowed when the wizard is idle and has a provider
     */
    public final void setNextAllowed(boolean allowed) {
        nextAllowed.set(allowed);
    }

    /** {@return the bindable property for whether the application allows forward navigation, initially true} */
    public final BooleanProperty nextAllowedProperty() {
        return nextAllowed;
    }

    /** {@return the current page} */
    public final Node getCurrentPage() {
        return currentPage.get();
    }

    /** {@return the read-only property updated when a page is installed} */
    public final ReadOnlyObjectProperty<Node> currentPageProperty() {
        return currentPage.getReadOnlyProperty();
    }

    /** {@return whether the wizard is waiting for a page or animating a switch} */
    public final boolean isBusy() {
        return busy.get();
    }

    /** {@return the read-only busy state} */
    public final ReadOnlyBooleanProperty busyProperty() {
        return busy.getReadOnlyProperty();
    }

    /** {@return the most recent navigation failure, or null if none occurred since navigation began} */
    public final Throwable getLastError() {
        return lastError.get();
    }

    /** {@return the read-only navigation failure, cleared when a new navigation begins} */
    public final ReadOnlyObjectProperty<Throwable> lastErrorProperty() {
        return lastError.getReadOnlyProperty();
    }

    /** {@return the bindable text of the Previous button} */
    public final StringProperty previousTextProperty() {
        return previousButton.textProperty();
    }

    /** {@return the bindable text of the Next button} */
    public final StringProperty nextTextProperty() {
        return nextButton.textProperty();
    }

    private void requestNextPage() {
        if (isBusy() || nextButton.isDisabled()) return;
        Callback<Node, CompletionStage<? extends Node>> provider = getNextPageProvider();
        Node page = getCurrentPage();
        beginNavigation();
        try {
            CompletionStage<? extends Node> result = Objects.requireNonNull(provider.call(page),
                "Next-page provider must return a CompletionStage");
            result.whenComplete((nextPage, failure) -> Platform.runLater(() -> {
                if (failure != null) failNavigation(failure);
                else if (nextPage == null) busy.set(false);
                else switchPage(nextPage, true);
            }));
        } catch (RuntimeException failure) {
            failNavigation(failure);
        }
    }

    private void goBack() {
        if (isBusy() || previousButton.isDisabled()) return;
        beginNavigation();
        switchPage(previousPages.getFirst(), false);
    }

    private void beginNavigation() {
        busy.set(true);
        lastError.set(null);
    }

    private void switchPage(Node page, boolean forward) {
        try {
            installPage(page);
        } catch (IllegalArgumentException failure) {
            failNavigation(failure);
            return;
        }
        if (forward) previousPages.push(getCurrentPage());
        else previousPages.pop();

        boolean animate = getScene() != null;
        if (animate) startTransition(forward);
        currentPage.set(page);
        if (!animate) busy.set(false);
    }

    private void installPage(Node page) {
        if (page.getParent() != null || page.getScene() != null) {
            throw new IllegalArgumentException("Wizard page must be detached from its scene and parent");
        }
        for (Node ancestor = this; ancestor != null; ancestor = ancestor.getParent()) {
            if (page == ancestor) throw new IllegalArgumentException("Wizard page cannot contain the wizard");
        }
        pageHolder.getChildren().setAll(page);
    }

    private void failNavigation(Throwable failure) {
        Throwable cause = failure instanceof CompletionException && failure.getCause() != null
            ? failure.getCause() : failure;
        lastError.set(cause);
        busy.set(false);
    }

    private void startTransition(boolean forward) {
        pageHolder.setOpacity(0);
        pageHolder.setTranslateX(forward ? SLIDE_DISTANCE : -SLIDE_DISTANCE);
        transition = new Timeline(new KeyFrame(TRANSITION_DURATION,
            new KeyValue(pageHolder.opacityProperty(), 1, MaterialEasing.STANDARD),
            new KeyValue(pageHolder.translateXProperty(), 0, MaterialEasing.STANDARD)));
        transition.setOnFinished(event -> finishTransition());
        transition.play();
    }

    private void finishTransition() {
        transition.stop();
        transition = null;
        pageHolder.setOpacity(1);
        pageHolder.setTranslateX(0);
        busy.set(false);
    }
}
