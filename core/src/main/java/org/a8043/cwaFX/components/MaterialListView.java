package org.a8043.cwaFX.components;

import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyIntegerProperty;
import javafx.beans.property.ReadOnlyIntegerWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.scene.control.ListView;
import javafx.scene.control.Skin;
import javafx.util.Callback;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Objects;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;

/**
 * A Material-styled list with animated insertions, smooth wheel scrolling, edge feedback,
 * and optional asynchronous loading at the end of the list. Construct and use on the
 * JavaFX application thread.
 *
 * @param <T> the item type
 */
public class MaterialListView<T> extends ListView<T> {
    private static final String STYLESHEET = MaterialListView.class
        .getResource("/defaultStyles/material-list-view.css").toExternalForm();
    private final BooleanProperty smoothScrollEnabled = new SimpleBooleanProperty(this, "smoothScrollEnabled", true);
    private final ObjectProperty<Callback<MaterialListView<T>,
        CompletionStage<? extends Collection<? extends T>>>> loadMoreHandler =
        new SimpleObjectProperty<>(this, "loadMoreHandler");
    private final ObjectProperty<Consumer<Throwable>> onLoadFailed =
        new SimpleObjectProperty<>(this, "onLoadFailed");
    private final ReadOnlyBooleanWrapper loading = new ReadOnlyBooleanWrapper(this, "loading");
    private final ReadOnlyIntegerWrapper estimatedViewportItemCount =
        new ReadOnlyIntegerWrapper(this, "estimatedViewportItemCount");
    private Object activeLoad;
    private long sourceRevision;
    private boolean exhausted;
    private boolean checkInitialLoad = true;
    private boolean fillViewport;

    /** Creates an empty list. */
    public MaterialListView() {
        this(FXCollections.observableArrayList());
    }

    /** Creates a list backed by the supplied mutable items list. */
    public MaterialListView(ObservableList<T> items) {
        super(items);
        getStyleClass().add("material-list-view");
        itemsProperty().addListener((InvalidationListener) _ -> {
            getItems();
            resetLoadState();
        });
        loadMoreHandler.addListener((_, _, _) -> resetLoadState());
    }

    /** {@return whether wheel scrolling is interpolated, enabled by default} */
    public final boolean isSmoothScrollEnabled() {
        return smoothScrollEnabled.get();
    }

    /** Enables or disables interpolated wheel scrolling. */
    public final void setSmoothScrollEnabled(boolean value) {
        smoothScrollEnabled.set(value);
    }

    /** {@return the bindable smooth scrolling switch} */
    public final BooleanProperty smoothScrollEnabledProperty() {
        return smoothScrollEnabled;
    }

    /** {@return the asynchronous callback used when the list reaches its end} */
    public final Callback<MaterialListView<T>, CompletionStage<? extends Collection<? extends T>>> getLoadMoreHandler() {
        return loadMoreHandler.get();
    }

    /**
     * Sets the asynchronous callback used to append another batch to the mutable items list.
     * The callback runs on the JavaFX application thread and should return promptly. Complete
     * its stage with an empty collection to signal the end of the data. A null callback disables loading.
     */
    public final void setLoadMoreHandler(
        Callback<MaterialListView<T>, CompletionStage<? extends Collection<? extends T>>> handler) {
        loadMoreHandler.set(handler);
    }

    /** {@return the bindable asynchronous loading callback} */
    public final ObjectProperty<Callback<MaterialListView<T>, CompletionStage<? extends Collection<? extends T>>>>
    loadMoreHandlerProperty() {
        return loadMoreHandler;
    }

    /** {@return whether a load-more request is currently pending} */
    public final boolean isLoading() {
        return loading.get();
    }

    /** {@return the read-only loading state} */
    public final ReadOnlyBooleanProperty loadingProperty() {
        return loading.getReadOnlyProperty();
    }

    /** {@return the callback invoked when a load-more request fails} */
    public final Consumer<Throwable> getOnLoadFailed() {
        return onLoadFailed.get();
    }

    /** Sets the callback invoked after a load-more failure. */
    public final void setOnLoadFailed(Consumer<Throwable> handler) {
        onLoadFailed.set(handler);
    }

    /** {@return the bindable load-more failure callback} */
    public final ObjectProperty<Consumer<Throwable>> onLoadFailedProperty() {
        return onLoadFailed;
    }

    /** {@return the estimated number of items that fit in the current viewport} */
    public final int getEstimatedViewportItemCount() {
        return estimatedViewportItemCount.get();
    }

    /** {@return the read-only viewport capacity estimate} */
    public final ReadOnlyIntegerProperty estimatedViewportItemCountProperty() {
        return estimatedViewportItemCount.getReadOnlyProperty();
    }

    @Override
    protected Skin<?> createDefaultSkin() {
        return new MaterialListViewSkin<>(this);
    }

    @Override
    public String getUserAgentStylesheet() {
        return STYLESHEET;
    }

    void setEstimatedViewportItemCount(int value) {
        estimatedViewportItemCount.set(value);
    }

    private void resetLoadState() {
        sourceRevision++;
        activeLoad = null;
        checkInitialLoad = true;
        fillViewport = false;
        exhausted = false;
        loading.set(false);
        requestLayout();
    }

    boolean needsViewportLoadCheck() {
        return canLoadMore() && (checkInitialLoad || fillViewport);
    }

    void checkViewportLoad(boolean fits) {
        if (!needsViewportLoadCheck()) return;

        boolean empty = getItems() == null || getItems().isEmpty();
        boolean shouldLoad = (checkInitialLoad && empty) || (fillViewport && fits);
        checkInitialLoad = false;
        fillViewport = false;
        if (shouldLoad) requestMore();
    }

    boolean canLoadMore() {
        return !isDisabled() && activeLoad == null && !exhausted && getLoadMoreHandler() != null;
    }

    void requestMore() {
        if (!canLoadMore()) return;

        var handler = getLoadMoreHandler();
        Object request = new Object();
        activeLoad = request;
        checkInitialLoad = false;
        fillViewport = false;
        loading.set(true);
        if (activeLoad != request) return;

        try {
            var stage = Objects.requireNonNull(handler.call(this), "loadMoreHandler must return a CompletionStage");
            var owner = new WeakReference<>(this);
            stage.whenComplete((items, failure) -> Platform.runLater(() -> {
                MaterialListView<T> list = owner.get();
                if (list != null) list.finishLoad(request, items, failure);
            }));
        } catch (RuntimeException failure) {
            finishLoad(request, null, failure);
        }
    }

    private void finishLoad(Object request, Collection<? extends T> items, Throwable failure) {
        if (activeLoad != request) return;

        if (failure == null) {
            try {
                var batch = new ArrayList<>(Objects.requireNonNull(items, "loadMoreHandler returned null items"));
                if (batch.isEmpty()) {
                    exhausted = true;
                } else {
                    var target = Objects.requireNonNull(getItems(), "Lazy loading requires a mutable items list");
                    boolean added = target.addAll(batch);
                    if (activeLoad != request) return;
                    fillViewport = added;
                }
            } catch (RuntimeException appendFailure) {
                failure = appendFailure;
            }
        }

        long revision = sourceRevision;
        activeLoad = null;
        loading.set(false);
        requestLayout();
        if (failure != null && revision == sourceRevision && getOnLoadFailed() != null) {
            getOnLoadFailed().accept(failure);
        }
    }
}
