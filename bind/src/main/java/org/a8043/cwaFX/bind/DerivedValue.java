package org.a8043.cwaFX.bind;

import javafx.beans.InvalidationListener;
import javafx.beans.Observable;
import javafx.beans.WeakInvalidationListener;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValueBase;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import java.util.*;

abstract class DerivedValue<T> extends ObservableValueBase<T> implements SelectionBuilder<T> {
    private final List<InvalidationListener> invalidationListeners = new ArrayList<>();
    private final List<ChangeListener<? super T>> changeListeners = new ArrayList<>();
    private final Set<Observable> dependencies = Collections.newSetFromMap(new IdentityHashMap<>());
    private final InvalidationListener dependencyListener = source -> {
        if (dependencies.contains(source)) dependencyInvalidated(source);
    };
    private final WeakInvalidationListener weakDependencyListener = new WeakInvalidationListener(dependencyListener);

    private T value;
    private long revision;
    private int observationHolds;
    private boolean valid;
    private boolean observing;
    private boolean disposed;

    protected abstract T computeValue();

    protected abstract void startObserving();

    protected void stopObserving() {
    }

    protected void dependencyInvalidated(Observable source) {
        invalidate();
    }

    protected final boolean isObserving() {
        return observing;
    }

    protected final void requireOpen() {
        if (disposed) throw new IllegalStateException("The binding has been disposed");
    }

    protected final void holdObservation() {
        requireOpen();
        observationHolds++;
        try {
            updateObservation();
        } catch (RuntimeException | Error failure) {
            observationHolds--;
            throw failure;
        }
    }

    protected final void releaseObservation() {
        observationHolds--;
        updateObservation();
    }

    protected final void watch(List<? extends Observable> inputs) {
        Set<Observable> current = Collections.newSetFromMap(new IdentityHashMap<>());
        current.addAll(inputs);
        dependencies.removeIf(input -> {
            if (current.contains(input)) return false;
            input.removeListener(weakDependencyListener);
            return true;
        });
        for (Observable input : inputs) {
            if (dependencies.add(input)) {
                try {
                    input.addListener(weakDependencyListener);
                } catch (RuntimeException | Error failure) {
                    dependencies.remove(input);
                    throw failure;
                }
            }
        }
    }

    @Override
    public final T getValue() {
        if (disposed || valid) return value;
        long computingRevision = revision;
        T result = computeValue();
        if (observing && revision == computingRevision) {
            value = result;
            valid = true;
        }
        return result;
    }

    @Override
    public final boolean isValid() {
        return valid;
    }

    @Override
    public final void invalidate() {
        if (disposed) return;
        revision++;
        if (valid) {
            valid = false;
            fireValueChangedEvent();
        }
    }

    @Override
    public final ObservableList<?> getDependencies() {
        return FXCollections.unmodifiableObservableList(FXCollections.observableArrayList(dependencies));
    }

    @Override
    public void dispose() {
        if (disposed) return;
        disposed = true;
        updateObservation();
        for (InvalidationListener listener : invalidationListeners) super.removeListener(listener);
        for (ChangeListener<? super T> listener : changeListeners) super.removeListener(listener);
        invalidationListeners.clear();
        changeListeners.clear();
    }

    @Override
    public final void addListener(InvalidationListener listener) {
        add(listener, invalidationListeners, () -> super.addListener(listener));
    }

    @Override
    public final void addListener(ChangeListener<? super T> listener) {
        add(listener, changeListeners, () -> super.addListener(listener));
    }

    private <L> void add(L listener, List<L> listeners, Runnable register) {
        Objects.requireNonNull(listener, "listener");
        requireOpen();
        listeners.add(listener);
        try {
            updateObservation();
            register.run();
        } catch (RuntimeException | Error failure) {
            listeners.remove(listener);
            updateObservation();
            throw failure;
        }
    }

    @Override
    public final void removeListener(InvalidationListener listener) {
        super.removeListener(listener);
        invalidationListeners.remove(listener);
        updateObservation();
    }

    @Override
    public final void removeListener(ChangeListener<? super T> listener) {
        super.removeListener(listener);
        changeListeners.remove(listener);
        updateObservation();
    }

    private void updateObservation() {
        boolean shouldObserve = !disposed && (observationHolds > 0
                                              || !invalidationListeners.isEmpty() || !changeListeners.isEmpty());
        if (observing == shouldObserve) return;

        observing = shouldObserve;
        valid = false;
        revision++;
        if (shouldObserve) {
            try {
                startObserving();
            } catch (RuntimeException | Error failure) {
                observing = false;
                watch(List.of());
                stopObserving();
                throw failure;
            }
        } else {
            watch(List.of());
            stopObserving();
            if (!disposed) value = null;
        }
    }
}
