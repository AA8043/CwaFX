package org.a8043.cwaFX.bind;

import javafx.beans.InvalidationListener;
import javafx.beans.Observable;
import javafx.beans.WeakInvalidationListener;
import javafx.beans.value.ChangeListener;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import java.util.*;

abstract class DerivedValue<T> implements SelectionBuilder<T> {
    private final List<InvalidationListener> invalidationListeners = new ArrayList<>();
    private final List<ChangeListener<? super T>> changeListeners = new ArrayList<>();
    private final Deque<Change<T>> pendingChanges = new ArrayDeque<>();
    private final Set<Observable> dependencies = Collections.newSetFromMap(new IdentityHashMap<>());
    private final InvalidationListener dependencyListener = source -> {
        if (dependencies.contains(source)) dependencyInvalidated(source);
    };
    private final WeakInvalidationListener weakDependencyListener = new WeakInvalidationListener(dependencyListener);

    private List<? extends Observable> pendingInputs;
    private T value;
    private T lastChangeValue;
    private long revision;
    private int observationHolds;
    private int notificationDepth;
    private boolean valid;
    private boolean observing;
    private boolean disposed;
    private boolean drainingChanges;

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

    protected final boolean isDisposed() {
        return disposed;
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
        Set<Observable> requested = Collections.newSetFromMap(new IdentityHashMap<>());
        List<Observable> added = new ArrayList<>();
        pendingInputs = null;
        try {
            for (Observable input : inputs) {
                if (requested.add(input) && !dependencies.contains(input)) {
                    added.add(input);
                    input.addListener(weakDependencyListener);
                }
            }
        } catch (RuntimeException | Error failure) {
            for (Observable input : added.reversed()) {
                try {
                    input.removeListener(weakDependencyListener);
                } catch (RuntimeException | Error rollback) {
                    if (rollback != failure) failure.addSuppressed(rollback);
                }
            }
            pendingInputs = List.copyOf(inputs);
            throw failure;
        }

        dependencies.addAll(added);
        dependencies.removeIf(input -> {
            if (requested.contains(input)) return false;
            input.removeListener(weakDependencyListener);
            return true;
        });
    }

    @Override
    public final T getValue() {
        if (disposed) return value;
        if (pendingInputs != null) watch(pendingInputs);
        if (valid) return value;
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
        return valid && pendingInputs == null;
    }

    @Override
    public final void invalidate() {
        if (disposed) return;
        revision++;
        if (!valid && changeListeners.isEmpty()) return;
        boolean notifyInvalidation = valid;
        valid = false;
        List<InvalidationListener> invalidations = notifyInvalidation ? List.copyOf(invalidationListeners) : List.of();
        List<ChangeListener<? super T>> changes = List.copyOf(changeListeners);

        notificationDepth++;
        try {
            try {
                if (!changes.isEmpty()) {
                    T before = lastChangeValue;
                    T after = getValue();
                    lastChangeValue = after;
                    if (!Objects.equals(before, after)) pendingChanges.add(new Change<>(before, after, changes));
                }
            } finally {
                for (InvalidationListener listener : invalidations) {
                    if (disposed) break;
                    try {
                        listener.invalidated(this);
                    } catch (Exception failure) {
                        reportListenerFailure(failure);
                    }
                }
            }
        } finally {
            notificationDepth--;
            if (notificationDepth == 0 && !drainingChanges) drainChanges();
        }
    }

    private void drainChanges() {
        drainingChanges = true;
        try {
            while (!pendingChanges.isEmpty()) {
                Change<T> change = pendingChanges.remove();
                for (ChangeListener<? super T> listener : change.listeners()) {
                    if (disposed) return;
                    try {
                        listener.changed(this, change.before(), change.after());
                    } catch (Exception failure) {
                        reportListenerFailure(failure);
                    }
                }
            }
        } finally {
            drainingChanges = false;
            pendingChanges.clear();
        }
    }

    private static void reportListenerFailure(Exception failure) {
        Thread thread = Thread.currentThread();
        thread.getUncaughtExceptionHandler().uncaughtException(thread, failure);
    }

    @Override
    public final ObservableList<?> getDependencies() {
        return FXCollections.unmodifiableObservableList(FXCollections.observableArrayList(dependencies));
    }

    @Override
    public void dispose() {
        if (disposed) return;
        disposed = true;
        try {
            updateObservation();
        } finally {
            invalidationListeners.clear();
            changeListeners.clear();
            pendingChanges.clear();
            lastChangeValue = null;
        }
    }

    @Override
    public final void addListener(InvalidationListener listener) {
        Objects.requireNonNull(listener, "listener");
        holdObservation();
        try {
            getValue();
            requireOpen();
            invalidationListeners.add(listener);
        } finally {
            releaseObservation();
        }
    }

    @Override
    public final void addListener(ChangeListener<? super T> listener) {
        Objects.requireNonNull(listener, "listener");
        holdObservation();
        try {
            if (changeListeners.isEmpty()) lastChangeValue = getValue();
            requireOpen();
            changeListeners.add(listener);
        } finally {
            releaseObservation();
        }
    }

    @Override
    public final void removeListener(InvalidationListener listener) {
        invalidationListeners.remove(Objects.requireNonNull(listener, "listener"));
        updateObservation();
    }

    @Override
    public final void removeListener(ChangeListener<? super T> listener) {
        changeListeners.remove(Objects.requireNonNull(listener, "listener"));
        if (changeListeners.isEmpty()) lastChangeValue = null;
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
                try {
                    stopWatching();
                } catch (RuntimeException | Error rollback) {
                    if (rollback != failure) failure.addSuppressed(rollback);
                }
                throw failure;
            }
        } else {
            stopWatching();
        }
    }

    private void stopWatching() {
        try {
            watch(List.of());
        } finally {
            stopObserving();
            if (!disposed) value = null;
        }
    }

    private record Change<T>(T before, T after, List<ChangeListener<? super T>> listeners) {
    }
}
