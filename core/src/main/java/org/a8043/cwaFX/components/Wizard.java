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
import javafx.beans.property.SimpleStringProperty;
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
import org.a8043.cwaFX.i18n.I18n;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;

/**
 * A wizard that asks the application for each next page and restores previous pages from history.
 * The application can switch the forward button to an asynchronous finish action.
 * Keep page nodes under the wizard's ownership while they are current or in its history.
 * Construct and use on the JavaFX application thread.
 */
public class Wizard extends VBox {
    private static final Duration TRANSITION_DURATION = Duration.millis(240);
    private static final double SLIDE_DISTANCE = 16;

    private final StackPane pageHolder = new StackPane();
    private final MaterialButton previousButton = new MaterialButton(I18n.get("wizard.previous"));
    private final MaterialButton nextButton = new MaterialButton();
    private final Deque<Node> previousPages = new ArrayDeque<>();

    private final ObjectProperty<Callback<Node, CompletionStage<? extends Node>>> nextPageProvider =
        new SimpleObjectProperty<>(this, "nextPageProvider");
    private final BooleanProperty finishMode = new SimpleBooleanProperty(this, "finishMode");
    private final ObjectProperty<Callback<Node, CompletionStage<Void>>> finishAction =
        new SimpleObjectProperty<>(this, "finishAction");
    private final ObjectProperty<Runnable> onFinished = new SimpleObjectProperty<>(this, "onFinished");
    private final BooleanProperty nextAllowed = new SimpleBooleanProperty(this, "nextAllowed", true);
    private final StringProperty nextText = new SimpleStringProperty(this, "nextText", I18n.get("wizard.next"));
    private final StringProperty finishText = new SimpleStringProperty(this, "finishText", I18n.get("wizard.finish"));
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
        nextButton.textProperty().bind(Bindings.when(finishMode).then(finishText).otherwise(nextText));
        nextButton.disableProperty().bind(busy.or(nextAllowed.not()).or(
            Bindings.when(finishMode).then(finishAction.isNull()).otherwise(nextPageProvider.isNull())));
        nextButton.setOnAction(event -> activateForwardButton());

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
     * Sets the callback invoked in Next mode with the current page on the JavaFX application thread.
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

    /** {@return whether the forward button is in Finish mode} */
    public final boolean isFinishMode() {
        return finishMode.get();
    }

    /**
     * Selects the text and action of the forward button. The mode can be bound to the current page.
     *
     * @param enabled whether the button shows Finish and invokes the finish action
     */
    public final void setFinishMode(boolean enabled) {
        finishMode.set(enabled);
    }

    /** {@return the bindable finish mode, initially false} */
    public final BooleanProperty finishModeProperty() {
        return finishMode;
    }

    /**
     * Sets the callback invoked in Finish mode with the current page on the JavaFX application thread.
     * The callback returns promptly with a non-null stage, which may complete on any thread.
     * While the stage is pending, the wizard is busy. A failure is reported through {@link #lastErrorProperty()}.
     * Successful completion keeps the current page and history and invokes the handler from
     * {@link #onFinishedProperty()}, if configured.
     *
     * @param action the callback, or {@code null} to disable the forward button in Finish mode
     */
    public final void setFinishAction(Callback<Node, CompletionStage<Void>> action) {
        finishAction.set(action);
    }

    /** {@return the finish action, or null when unset} */
    public final Callback<Node, CompletionStage<Void>> getFinishAction() {
        return finishAction.get();
    }

    /** {@return the bindable property for the finish action} */
    public final ObjectProperty<Callback<Node, CompletionStage<Void>>> finishActionProperty() {
        return finishAction;
    }

    /**
     * Sets an optional handler that runs on the JavaFX application thread after a successful finish action
     * and after the busy state is cleared. The handler can close the window or change the view.
     *
     * @param handler the success handler, or {@code null} to clear it
     */
    public final void setOnFinished(Runnable handler) {
        onFinished.set(handler);
    }

    /** {@return the finish success handler, or null when unset} */
    public final Runnable getOnFinished() {
        return onFinished.get();
    }

    /** {@return the bindable property for the finish success handler} */
    public final ObjectProperty<Runnable> onFinishedProperty() {
        return onFinished;
    }

    /** {@return whether the application allows the forward button to be used} */
    public final boolean isNextAllowed() {
        return nextAllowed.get();
    }

    /**
     * Controls whether the application allows the forward button in both modes.
     *
     * @param allowed whether the button is allowed when the wizard is idle and the selected action is configured
     */
    public final void setNextAllowed(boolean allowed) {
        nextAllowed.set(allowed);
    }

    /** {@return whether the application allows the forward button, as a bindable property initially true} */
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

    /** {@return whether the wizard is waiting for a page or finish action, or animating a page switch} */
    public final boolean isBusy() {
        return busy.get();
    }

    /** {@return the read-only busy state} */
    public final ReadOnlyBooleanProperty busyProperty() {
        return busy.getReadOnlyProperty();
    }

    /** {@return the most recent navigation or finish failure, or null if the latest operation has no failure} */
    public final Throwable getLastError() {
        return lastError.get();
    }

    /** {@return the read-only navigation or finish failure, cleared when a new operation begins} */
    public final ReadOnlyObjectProperty<Throwable> lastErrorProperty() {
        return lastError.getReadOnlyProperty();
    }

    /** {@return the bindable text of the Previous button, initialized from {@code wizard.previous}} */
    public final StringProperty previousTextProperty() {
        return previousButton.textProperty();
    }

    /** {@return the bindable text of the forward button in Next mode, initialized from {@code wizard.next}} */
    public final StringProperty nextTextProperty() {
        return nextText;
    }

    /** {@return the bindable text of the forward button in Finish mode, initialized from {@code wizard.finish}} */
    public final StringProperty finishTextProperty() {
        return finishText;
    }

    private void activateForwardButton() {
        if (isBusy() || nextButton.isDisabled()) return;

        if (isFinishMode()) {
            request(getFinishAction(), ignored -> completeFinish(), "Finish action");
        } else {
            request(getNextPageProvider(), this::completeNextPage, "Next-page provider");
        }
    }

    private <T> void request(Callback<Node, ? extends CompletionStage<? extends T>> action,
                             Consumer<T> onSuccess, String actionName) {
        Node page = getCurrentPage();
        beginOperation();
        try {
            CompletionStage<? extends T> result = Objects.requireNonNull(action.call(page),
                actionName + " must return a CompletionStage");
            result.whenComplete((value, failure) -> Platform.runLater(() -> {
                if (failure != null) failOperation(failure);
                else onSuccess.accept(value);
            }));
        } catch (RuntimeException failure) {
            failOperation(failure);
        }
    }

    private void completeNextPage(Node nextPage) {
        if (nextPage == null) busy.set(false);
        else switchPage(nextPage, true);
    }

    private void completeFinish() {
        Runnable handler = getOnFinished();
        busy.set(false);
        if (handler != null) handler.run();
    }

    private void goBack() {
        if (isBusy() || previousButton.isDisabled()) return;
        beginOperation();
        switchPage(previousPages.getFirst(), false);
    }

    private void beginOperation() {
        busy.set(true);
        lastError.set(null);
    }

    private void switchPage(Node page, boolean forward) {
        try {
            installPage(page);
        } catch (IllegalArgumentException failure) {
            failOperation(failure);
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

    private void failOperation(Throwable failure) {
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
