package org.a8043.cwaFX.internal.stream;

import javafx.beans.value.ObservableValue;
import javafx.util.Pair;
import org.a8043.cwaFX.internal.stream.Stream.Link;
import org.a8043.cwaFX.internal.stream.Stream.Scope;
import org.a8043.cwaFX.userEvent.EventStream;
import org.a8043.cwaFX.userEvent.Scheduler;

import java.time.Duration;
import java.util.LinkedList;
import java.util.Objects;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.*;

/**
 * Implements the public EventStream operations.
 *
 * @hidden
 */
public final class Streams {
    private Streams() {
    }

    public static void throwFailure(Throwable failure) {
        if (failure instanceof RuntimeException exception) throw exception;
        if (failure instanceof Error error) throw error;
        throw new CompletionException(failure);
    }

    @SuppressWarnings("unchecked")
    static <T> Stream<T> stream(EventStream<T> stream) {
        Objects.requireNonNull(stream, "stream");
        if (stream instanceof Stream<?> internal) return (Stream<T>) internal;
        return new Stream<>(link -> {
            try {
                link.onClose(stream.subscribe(EventStream.DeliveryThread.PUBLISHER,
                    value -> link.dispatch(() -> link.next(value), false),
                    failure -> link.dispatch(() -> link.fail(failure), false),
                    () -> link.dispatch(link::complete, false))::close);
            } catch (RuntimeException | Error failure) {
                if (link.isClosed()) throw failure;
                link.dispatch(() -> link.fail(failure), false);
            }
        });
    }

    static <R> void evaluate(Link<?> link, Supplier<? extends R> operation, Consumer<? super R> result) {
        R value;
        try {
            value = operation.get();
        } catch (Throwable failure) {
            link.fail(failure);
            return;
        }
        result.accept(value);
    }

    public static <T> EventStream<T> just(T value) {
        return new Stream<>(link -> link.dispatch(() -> {
            link.next(value);
            link.complete();
        }, false));
    }

    public static <T> EventStream<T> empty() {
        return new Stream<>(link -> link.dispatch(link::complete, false));
    }

    public static <T> EventStream<T> error(Throwable cause) {
        Objects.requireNonNull(cause, "cause");
        return new Stream<>(link -> link.dispatch(() -> link.fail(cause), false));
    }

    public static <T, R> EventStream<R> map(EventStream<T> source, Function<? super T, ? extends R> mapper) {
        Objects.requireNonNull(mapper, "mapper");
        Stream<T> upstream = stream(source);
        return upstream.derive(link -> link.listen(upstream, value -> evaluate(link, () -> mapper.apply(value), link::next),
            link::fail, link::complete));
    }

    public static <T> EventStream<T> filter(EventStream<T> source, Predicate<? super T> predicate) {
        Objects.requireNonNull(predicate, "predicate");
        Stream<T> upstream = stream(source);
        return upstream.derive(link -> link.listen(upstream, value ->
            evaluate(link, () -> predicate.test(value), accepted -> {
                if (accepted) link.next(value);
            }), link::fail, link::complete));
    }

    public static <T> EventStream<T> distinctUntilChanged(EventStream<T> source) {
        Stream<T> upstream = stream(source);
        return upstream.derive(link -> link.listen(upstream, new Consumer<T>() {
            private boolean hasValue;
            private T last;

            @Override
            public void accept(T value) {
                evaluate(link, () -> !hasValue || !Objects.equals(last, value), changed -> {
                    if (changed) {
                        last = value;
                        hasValue = true;
                        link.next(value);
                    }
                });
            }
        }, link::fail, link::complete));
    }

    public static <T, R> EventStream<R> flatten(EventStream<T> source,
                                                Function<? super T, ? extends EventStream<? extends R>> mapper, boolean switchLatest) {
        Objects.requireNonNull(mapper, "mapper");
        Stream<T> upstream = stream(source);
        return upstream.derive(link -> new Flatten<T, R>(link, mapper, switchLatest).start(upstream));
    }

    private static final class Flatten<T, R> {
        private final Link<R> output;
        private final Function<? super T, ? extends EventStream<? extends R>> mapper;
        private final boolean switchLatest;
        private Scope latest;
        private int active = 1;
        private long sequence;

        private Flatten(Link<R> output, Function<? super T, ? extends EventStream<? extends R>> mapper, boolean switchLatest) {
            this.output = output;
            this.mapper = mapper;
            this.switchLatest = switchLatest;
        }

        void start(Stream<T> source) {
            output.listen(source, this::next, output::fail, this::finished);
        }

        private void next(T value) {
            long current = ++sequence;
            if (switchLatest && latest != null) {
                Scope previous = latest;
                latest = null;
                active--;
                previous.close();
            }
            if (output.isClosed() || switchLatest && current != sequence) return;
            active++;
            evaluate(output, () -> stream(mapper.apply(value)), inner -> {
                if (output.isClosed()) return;
                if (switchLatest && current != sequence) {
                    finished();
                    return;
                }
                Scope child = output.child();
                if (switchLatest) latest = child;
                output.<R>input(child, output::next, output::fail, () -> {
                    if (latest == child) latest = null;
                    finished();
                }).connectOwned(inner);
            });
        }

        private void finished() {
            if (--active == 0) output.complete();
        }
    }

    public static <T, U, R> EventStream<R> combineLatest(EventStream<T> source, EventStream<U> other,
                                                         BiFunction<? super T, ? super U, ? extends R> combiner) {
        Objects.requireNonNull(combiner, "combiner");
        Stream<T> left = stream(source);
        Stream<U> right = stream(other);
        return left.combine(right, link -> new Latest<T, U, R>(link, combiner).start(left, right));
    }

    private static final class Latest<T, U, R> {
        private final Link<R> output;
        private final BiFunction<? super T, ? super U, ? extends R> combine;
        private T left;
        private U right;
        private boolean hasLeft;
        private boolean hasRight;
        private int remaining = 2;

        private Latest(Link<R> output, BiFunction<? super T, ? super U, ? extends R> combine) {
            this.output = output;
            this.combine = combine;
        }

        void start(Stream<T> leftSource, Stream<U> rightSource) {
            output.listen(leftSource, value -> {
                left = value;
                hasLeft = true;
                emit();
            }, output::fail, () -> complete(hasLeft));
            output.listen(rightSource, value -> {
                right = value;
                hasRight = true;
                emit();
            }, output::fail, () -> complete(hasRight));
        }

        private void emit() {
            if (hasLeft && hasRight) evaluate(output, () -> combine.apply(left, right), output::next);
        }

        private void complete(boolean hasValue) {
            if (!hasValue || --remaining == 0) output.complete();
        }
    }

    public static <T, U> EventStream<Pair<T, U>> zip(EventStream<T> source, EventStream<U> other) {
        Stream<T> left = stream(source);
        Stream<U> right = stream(other);
        return left.combine(right, link -> new Zip<>(link).start(left, right));
    }

    private static final class Zip<T, U> {
        private final Link<Pair<T, U>> output;
        private final Queue<T> left = new LinkedList<>();
        private final Queue<U> right = new LinkedList<>();
        private boolean leftDone;
        private boolean rightDone;

        private Zip(Link<Pair<T, U>> output) {
            this.output = output;
        }

        void start(Stream<T> leftSource, Stream<U> rightSource) {
            output.listen(leftSource, value -> {
                left.add(value);
                emit();
            }, output::fail, () -> {
                leftDone = true;
                emit();
            });
            output.listen(rightSource, value -> {
                right.add(value);
                emit();
            }, output::fail, () -> {
                rightDone = true;
                emit();
            });
        }

        private void emit() {
            while (!output.isClosed() && !left.isEmpty() && !right.isEmpty()) {
                output.next(new Pair<>(left.remove(), right.remove()));
            }
            if (leftDone && left.isEmpty() || rightDone && right.isEmpty()) output.complete();
        }
    }

    public static <T> EventStream<T> merge(EventStream<T> source, EventStream<? extends T> other) {
        Stream<T> left = stream(source);
        Stream<? extends T> right = stream(other);
        return left.combine(right, link -> {
            int[] remaining = {2};
            Runnable complete = () -> {
                if (--remaining[0] == 0) link.complete();
            };
            link.listen(left, link::next, link::fail, complete);
            link.listen(right, link::next, link::fail, complete);
        });
    }

    public static <T> EventStream<T> take(EventStream<T> source, int count) {
        if (count < 0) throw new IllegalArgumentException("take count must not be negative.");
        Stream<T> upstream = stream(source);
        return upstream.derive(link -> {
            if (count == 0) {
                link.dispatch(link::complete, false);
                return;
            }
            link.listen(upstream, new Consumer<T>() {
                private int remaining = count;

                @Override
                public void accept(T value) {
                    if (remaining == 0) return;
                    boolean last = --remaining == 0;
                    link.next(value);
                    if (last) link.complete();
                }
            }, link::fail, link::complete);
        });
    }

    public static <T> EventStream<T> takeUntil(EventStream<T> source, EventStream<?> trigger) {
        Stream<T> upstream = stream(source);
        Stream<?> stop = stream(trigger);
        return upstream.combine(stop, link -> {
            link.listen(stop, ignored -> link.complete(), link::fail, () -> {
            });
            link.listen(upstream, link::next, link::fail, link::complete);
        });
    }

    public static <T> EventStream<T> retry(EventStream<T> source, int maxRetries) {
        if (maxRetries < 0) throw new IllegalArgumentException("Retry count must not be negative.");
        Stream<T> upstream = stream(source);
        return upstream.derive(link -> new Retry<>(link, upstream, maxRetries).subscribe());
    }

    private static final class Retry<T> {
        private final Link<T> output;
        private final Stream<T> source;
        private final AtomicInteger pending = new AtomicInteger();
        private int retries;

        private Retry(Link<T> output, Stream<T> source, int retries) {
            this.output = output;
            this.source = source;
            this.retries = retries;
        }

        void subscribe() {
            if (pending.getAndIncrement() != 0) return;
            do {
                if (!output.isClosed()) output.listen(source, output::next, this::failed, output::complete);
            } while (pending.decrementAndGet() != 0);
        }

        private void failed(Throwable error) {
            if (retries == 0) output.fail(error);
            else {
                retries--;
                subscribe();
            }
        }
    }

    public static <T> EventStream<T> onErrorResume(EventStream<T> source, Function<Throwable, EventStream<T>> fallback) {
        Objects.requireNonNull(fallback, "fallback");
        Stream<T> upstream = stream(source);
        return upstream.derive(link -> link.listen(upstream, link::next,
            failure -> evaluate(link, () -> stream(fallback.apply(failure)),
                alternate -> link.<T>input(link.child(), link::next, link::fail, link::complete).connectOwned(alternate)),
            link::complete));
    }

    public static Scheduler timer() {
        return StreamTimers.DEFAULT;
    }

    public static <T> EventStream<T> debounce(EventStream<T> source, Duration duration, Scheduler scheduler) {
        return StreamTimers.window(source, duration, scheduler, StreamTimers.Mode.DEBOUNCE);
    }

    public static <T> EventStream<T> throttle(EventStream<T> source, Duration duration, boolean trailing) {
        return StreamTimers.window(source, duration, timer(), trailing ? StreamTimers.Mode.TRAILING : StreamTimers.Mode.LEADING);
    }

    public static <T> EventStream<T> fromFuture(CompletableFuture<? extends T> future) {
        Objects.requireNonNull(future, "future");
        return fromFuture(() -> future);
    }

    public static <T> EventStream<T> fromFuture(Supplier<? extends CompletableFuture<? extends T>> factory) {
        return StreamBridges.fromFuture(factory);
    }

    public static <T> EventStream<T> fromObservableValue(ObservableValue<? extends T> source) {
        return StreamBridges.fromObservableValue(source);
    }

    public static <T> ObservableValue<T> toObservableValue(EventStream<T> source, T initialValue) {
        return StreamBridges.toObservableValue(source, initialValue);
    }
}
