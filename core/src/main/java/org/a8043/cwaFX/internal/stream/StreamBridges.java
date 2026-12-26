package org.a8043.cwaFX.internal.stream;

import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.beans.value.ObservableValueBase;
import org.a8043.cwaFX.AppContext;
import org.a8043.cwaFX.internal.stream.Stream.Link;
import org.a8043.cwaFX.userEvent.EventStream;
import org.a8043.cwaFX.userEvent.Subscription;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

final class StreamBridges {
    private static final Logger LOG = LoggerFactory.getLogger(StreamBridges.class);

    private StreamBridges() {
    }

    static <T> EventStream<T> fromFuture(Supplier<? extends CompletableFuture<? extends T>> factory) {
        Objects.requireNonNull(factory, "factory");
        return new Stream<>(link -> {
            CompletableFuture<? extends T> future;
            try {
                future = Objects.requireNonNull(factory.get(), "Future factory returned null");
            } catch (Throwable failure) {
                link.dispatch(() -> link.fail(failure), false);
                return;
            }
            observeFuture(link, future);
        });
    }

    private record Outcome<T>(T value, Throwable error) {
    }

    private static <T> void observeFuture(Link<T> link, CompletableFuture<? extends T> future) {
        AtomicReference<Link<T>> subscriber = new AtomicReference<>(link);
        link.onClose(() -> {
            subscriber.set(null);
            if (!future.isDone()) future.cancel(true);
        });
        AtomicReference<Thread> subscribing = new AtomicReference<>(Thread.currentThread());
        AtomicReference<Outcome<T>> inline = new AtomicReference<>();
        future.whenComplete((value, failure) -> {
            Link<T> target = subscriber.getAndSet(null);
            if (target == null) return;
            if (Thread.currentThread() == subscribing.get()) inline.set(new Outcome<>(value, failure));
            else deliverFuture(target, new Outcome<>(value, failure), true);
        });
        subscribing.set(null);
        Outcome<T> result = inline.get();
        if (result != null) deliverFuture(link, result, false);
    }

    private static <T> void deliverFuture(Link<T> link, Outcome<T> result, boolean async) {
        link.dispatch(() -> {
            if (result.error() != null) {
                Throwable failure = result.error();
                if (failure instanceof CompletionException && failure.getCause() != null) failure = failure.getCause();
                link.fail(failure);
            } else {
                link.next(result.value());
                link.complete();
            }
        }, async);
    }

    static <T> EventStream<T> fromObservableValue(ObservableValue<? extends T> source) {
        Objects.requireNonNull(source, "source");
        return new Stream<>(link -> {
            if (Platform.isFxApplicationThread()) observeValue(link, source, false);
            else if (link.context() != null) {
                link.context().dispatchOnFxThread(() -> observeValue(link, source, true))
                    .whenComplete((ignored, failure) -> {
                        if (failure != null) link.dispatch(() -> link.fail(failure), true);
                    });
            } else {
                try {
                    Platform.runLater(() -> observeValue(link, source, true));
                } catch (IllegalStateException unavailable) {
                    link.dispatch(() -> link.fail(unavailable), false);
                }
            }
        });
    }

    private static <T> void observeValue(Link<T> link, ObservableValue<? extends T> source, boolean async) {
        if (link.isClosed()) return;
        ChangeListener<T> listener = (observable, previous, value) -> link.dispatch(() -> link.next(value), true);
        T initial;
        try {
            source.addListener(listener);
            link.onClose(() -> removeListener(link.context(), source, listener));
            initial = source.getValue();
        } catch (RuntimeException failure) {
            link.dispatch(() -> link.fail(failure), async);
            return;
        }
        link.dispatch(() -> link.next(initial), async);
    }

    private static <T> void removeListener(AppContext context, ObservableValue<? extends T> source, ChangeListener<T> listener) {
        if (Platform.isFxApplicationThread()) source.removeListener(listener);
        else if (context != null) context.cleanUpOnFxThread(() -> source.removeListener(listener));
        else Platform.runLater(() -> source.removeListener(listener));
    }

    static <T> ObservableValue<T> toObservableValue(EventStream<T> source, T initialValue) {
        return new StreamValue<>(source, initialValue);
    }

    private static final class StreamValue<T> extends ObservableValueBase<T> {
        private final EventStream<T> source;
        private final List<InvalidationListener> invalidations = new ArrayList<>();
        private final List<ChangeListener<? super T>> changes = new ArrayList<>();
        private volatile T value;
        private Subscription subscription;
        private boolean connecting;
        private boolean finished;

        private StreamValue(EventStream<T> source, T value) {
            this.source = source;
            this.value = value;
        }

        @Override
        public T getValue() {
            return value;
        }

        @Override
        public void addListener(InvalidationListener listener) {
            requireFx();
            super.addListener(listener);
            invalidations.add(listener);
            connect();
        }

        @Override
        public void removeListener(InvalidationListener listener) {
            requireFx();
            super.removeListener(listener);
            invalidations.remove(listener);
            disconnectIfIdle();
        }

        @Override
        public void addListener(ChangeListener<? super T> listener) {
            requireFx();
            super.addListener(listener);
            changes.add(listener);
            connect();
        }

        @Override
        public void removeListener(ChangeListener<? super T> listener) {
            requireFx();
            super.removeListener(listener);
            changes.remove(listener);
            disconnectIfIdle();
        }

        private boolean hasListeners() {
            return !invalidations.isEmpty() || !changes.isEmpty();
        }

        private void connect() {
            if (subscription != null || connecting || finished) return;
            connecting = true;
            try {
                subscription = source.subscribe(EventStream.DeliveryThread.FX, next -> {
                    if (!hasListeners()) return;
                    value = next;
                    fireValueChangedEvent();
                }, failure -> {
                    LOG.error("Observable event stream failed", failure);
                    finish();
                }, this::finish);
            } catch (RuntimeException failure) {
                finished = true;
                throw failure;
            } finally {
                connecting = false;
                disconnectIfIdle();
            }
        }

        private void finish() {
            finished = true;
            disconnectIfIdle();
        }

        private void disconnectIfIdle() {
            if ((finished || !hasListeners()) && subscription != null) {
                Subscription previous = subscription;
                subscription = null;
                previous.close();
            }
        }

        private static void requireFx() {
            if (!Platform.isFxApplicationThread()) {
                throw new IllegalStateException("Manage observable event stream listeners on the JavaFX application thread.");
            }
        }
    }
}
