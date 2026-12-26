package org.a8043.cwaFX.userEvent;

import javafx.beans.value.ObservableValue;
import javafx.util.Pair;
import org.a8043.cwaFX.annotations.bean.OnEventStream;
import org.a8043.cwaFX.internal.stream.Streams;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.function.*;

/**
 * A stream of values with optional error and completion signals.
 *
 * <p>Operators are lazy and maintain their own state for each subscription. The framework
 * can inject a live user event source with {@link OnEventStream}. An injected source
 * delivers future events whose concrete class matches the annotation.
 *
 * <p>A subscription receives at most one terminal signal. Closing it suppresses further
 * delivery and releases its active inputs and timers. Removal of the owning bean and
 * application shutdown also cancel subscriptions to injected sources. Stream values may
 * be {@code null}, including values produced by a mapper or read from a JavaFX property.
 *
 * @param <T> the value type
 */
public interface EventStream<T> {
    /**
     * Selects the thread used for delivery.
     */
    enum DeliveryThread {
        /**
         * Runs on the source's emitting thread. Concurrent signals in one pipeline are serialized.
         */
        PUBLISHER,
        /**
         * Delivers on the JavaFX application thread. CwaFX publication waits for delivery.
         * A source used with a standalone FX toolkit queues delivery when it emits off FX.
         */
        FX
    }

    /**
     * Subscribes on the emitting thread, using the default error handling.
     *
     * @param onNext the callback invoked for each value
     * @return the handle used to cancel delivery
     */
    default Subscription subscribe(Consumer<? super T> onNext) {
        return subscribe(DeliveryThread.PUBLISHER, onNext);
    }

    /**
     * Subscribes on the emitting thread with an error callback.
     *
     * @param onNext  the callback invoked for each value
     * @param onError the callback invoked once if the subscription fails
     * @return the handle used to cancel delivery
     */
    default Subscription subscribe(Consumer<? super T> onNext, Consumer<? super Throwable> onError) {
        return subscribe(onNext, onError, () -> {
        });
    }

    /**
     * Subscribes on the emitting thread with both terminal callbacks.
     *
     * @param onNext     the callback invoked for each value
     * @param onError    the callback invoked once on failure
     * @param onComplete the callback invoked once on normal completion
     * @return the handle used to cancel delivery
     */
    default Subscription subscribe(Consumer<? super T> onNext, Consumer<? super Throwable> onError, Runnable onComplete) {
        return subscribe(DeliveryThread.PUBLISHER, onNext, onError, onComplete);
    }

    /**
     * Subscribes with the selected delivery thread. Unhandled synchronous failures are
     * thrown back through dispatch. Unhandled asynchronous failures are logged.
     *
     * @param thread the delivery thread
     * @param onNext the callback invoked for each value
     * @return the handle used to cancel delivery
     */
    default Subscription subscribe(DeliveryThread thread, Consumer<? super T> onNext) {
        return subscribe(thread, onNext, Streams::throwFailure, () -> {
        });
    }

    /**
     * Subscribes with the selected delivery thread and an error callback.
     *
     * @param thread  the delivery thread
     * @param onNext  the callback invoked for each value
     * @param onError the callback invoked once on failure
     * @return the handle used to cancel delivery
     */
    default Subscription subscribe(DeliveryThread thread, Consumer<? super T> onNext, Consumer<? super Throwable> onError) {
        return subscribe(thread, onNext, onError, () -> {
        });
    }

    /**
     * Subscribes to values and terminal signals. A source can invoke callbacks before this
     * method returns. If {@code onNext} throws, the subscription closes and passes the
     * exception to {@code onError}. An exception thrown by a terminal callback propagates
     * through synchronous dispatch or is logged for asynchronous dispatch.
     *
     * <p>Closing the handle or disposing its bean silently cancels the subscription.
     * Cancellation does not invoke either terminal callback.
     *
     * @param thread     the delivery thread
     * @param onNext     the callback invoked for each value
     * @param onError    the callback invoked once on failure
     * @param onComplete the callback invoked once on normal completion
     * @return the handle used to cancel delivery
     * @throws NullPointerException  if an argument is null
     * @throws IllegalStateException if a managed source has been closed
     */
    Subscription subscribe(DeliveryThread thread, Consumer<? super T> onNext,
                           Consumer<? super Throwable> onError, Runnable onComplete);

    /**
     * Applies a function to every value. A mapper failure terminates the derived stream.
     *
     * @param mapper the function that produces the output value
     * @param <R>    the output type
     * @return the mapped stream
     */
    default <R> EventStream<R> map(Function<? super T, ? extends R> mapper) {
        return Streams.map(this, mapper);
    }

    /**
     * Emits each value that satisfies the predicate. A predicate failure terminates the derived stream.
     *
     * @param predicate the test applied to each input value
     * @return the filtered stream
     */
    default EventStream<T> filter(Predicate<? super T> predicate) {
        return Streams.filter(this, predicate);
    }

    /**
     * Emits the first value and values that differ from the last emitted value according to
     * {@link java.util.Objects#equals(Object, Object)}.
     *
     * @return the stream with consecutive duplicates suppressed
     */
    default EventStream<T> distinctUntilChanged() {
        return Streams.distinctUntilChanged(this);
    }

    /**
     * Subscribes immediately to the stream produced for each input value. Inner subscriptions
     * can overlap and results are delivered as they arrive. Completion waits for the outer
     * stream and all active inner streams. An error cancels the remaining subscriptions.
     *
     * @param mapper the function that supplies a stream for each input value
     * @param <R>    the inner value type
     * @return the merged stream of inner values
     */
    default <R> EventStream<R> flatMap(Function<? super T, ? extends EventStream<? extends R>> mapper) {
        return Streams.flatten(this, mapper, false);
    }

    /**
     * Cancels the current inner stream when a new input arrives and emits values only
     * from the latest inner stream. Outer completion waits for that inner stream.
     *
     * @param mapper the function that supplies the next inner stream
     * @param <R>    the inner value type
     * @return the stream of values emitted by successive current inner streams
     */
    default <R> EventStream<R> switchMap(Function<? super T, ? extends EventStream<? extends R>> mapper) {
        return Streams.flatten(this, mapper, true);
    }

    /**
     * Combines the latest values after both streams have emitted. Every subsequent value
     * triggers a new result. An input that completes after emitting contributes its last
     * value until the other input completes. An input that completes without a value ends
     * the result immediately.
     *
     * @param other    the second input
     * @param combiner the function applied to the latest values
     * @param <U>      the second input type
     * @param <R>      the result type
     * @return the combined stream
     */
    default <U, R> EventStream<R> combineLatest(EventStream<U> other,
                                                BiFunction<? super T, ? super U, ? extends R> combiner) {
        return Streams.combineLatest(this, other, combiner);
    }

    /**
     * Pairs corresponding values in order. Values are buffered while waiting for their
     * partners. Pairing ends when a completed input has no buffered value left.
     *
     * @param other the second input
     * @param <U>   the second input type
     * @return a stream whose pairs contain a value from each input in argument order
     */
    default <U> EventStream<Pair<T, U>> zip(EventStream<U> other) {
        return Streams.zip(this, other);
    }

    /**
     * Emits values from either stream. Completes after both inputs complete.
     * An error from either stream cancels the other input.
     *
     * @param other the second input
     * @return the merged stream
     */
    default EventStream<T> mergeWith(EventStream<? extends T> other) {
        return Streams.merge(this, other);
    }

    /**
     * Emits the latest value after a quiet period using the shared background timer.
     * On normal completion it emits any pending value immediately before completing.
     *
     * @param duration the length of the quiet period
     * @return the debounced stream
     * @throws IllegalArgumentException if the duration is negative or too large to represent in nanoseconds
     */
    default EventStream<T> debounce(Duration duration) {
        return debounce(duration, Streams.timer());
    }

    /**
     * Emits the latest value after a quiet period using the supplied scheduler.
     * Each new value cancels and replaces the pending timer. Completion flushes the
     * pending value. Failure and cancellation discard it. A zero duration passes values through.
     *
     * @param duration  the length of the quiet period
     * @param scheduler the scheduler used for the delay
     * @return the debounced stream
     * @throws IllegalArgumentException if the duration is negative or too large to represent in nanoseconds
     */
    default EventStream<T> debounce(Duration duration, Scheduler scheduler) {
        return Streams.debounce(this, duration, scheduler);
    }

    /**
     * Emits the first value immediately and suppresses subsequent values until the window
     * expires. The next input opens a new window. A zero duration passes values through.
     *
     * @param duration the window length
     * @return the stream of leading values
     * @throws IllegalArgumentException if the duration is negative or too large to represent in nanoseconds
     */
    default EventStream<T> throttle(Duration duration) {
        return Streams.throttle(this, duration, false);
    }

    /**
     * Opens a fixed-length window on the first input and emits the last value at the end
     * of each window. Normal completion flushes a pending value immediately. Failure
     * and cancellation discard it. A zero duration passes values through.
     *
     * @param duration the window length
     * @return the stream of trailing values
     * @throws IllegalArgumentException if the duration is negative or too large to represent in nanoseconds
     */
    default EventStream<T> throttleTrailing(Duration duration) {
        return Streams.throttle(this, duration, true);
    }

    /**
     * Emits up to the requested number of values, then completes and cancels the input.
     * A count of zero completes without subscribing to the input.
     *
     * @param n the maximum number of values
     * @return the limited stream
     * @throws IllegalArgumentException if the count is negative
     */
    default EventStream<T> take(int n) {
        return Streams.take(this, n);
    }

    /**
     * Emits input values until the trigger emits any value, then completes. The trigger
     * is subscribed first. Empty trigger completion has no effect, while trigger failure
     * terminates the result with an error.
     *
     * @param trigger the stream whose first value ends delivery
     * @return the limited stream
     */
    default EventStream<T> takeUntil(EventStream<?> trigger) {
        return Streams.takeUntil(this, trigger);
    }

    /**
     * Resubscribes to the input after an upstream error. Values already delivered remain
     * delivered. A source that creates work per subscription starts new work on retry.
     * Errors thrown by the terminal subscriber end that subscription directly.
     *
     * @param maxRetries the maximum additional subscriptions after the initial attempt
     * @return the stream with retry applied
     * @throws IllegalArgumentException if the retry count is negative
     */
    default EventStream<T> retry(int maxRetries) {
        return Streams.retry(this, maxRetries);
    }

    /**
     * On upstream failure, calls the fallback function once and continues with the
     * returned stream. A failure from the fallback function or stream is passed downstream.
     *
     * @param fallback the function that supplies a replacement stream for a failure
     * @return the stream with recovery applied
     */
    default EventStream<T> onErrorResume(Function<Throwable, EventStream<T>> fallback) {
        return Streams.onErrorResume(this, fallback);
    }

    /**
     * Creates a read-only JavaFX value and updates it on the JavaFX application thread.
     * Its first listener starts a subscription and removing its last listener cancels it.
     * Subsequent observation keeps the last value until the next emission. After normal
     * completion or failure the bridge retains the last value. A failure is logged.
     *
     * <p>Register and remove listeners on the JavaFX application thread.
     *
     * @param initialValue the value returned before the first emission
     * @return the read-only JavaFX value
     */
    default ObservableValue<T> toObservableValue(T initialValue) {
        return Streams.toObservableValue(this, initialValue);
    }

    /**
     * Creates a stream that emits one value and completes on every subscription.
     *
     * @param value the value to emit, which may be null
     * @param <T>   the value type
     * @return the finite stream
     */
    static <T> EventStream<T> just(T value) {
        return Streams.just(value);
    }

    /**
     * Creates a stream that completes immediately without emitting a value.
     *
     * @param <T> the value type
     * @return the empty stream
     */
    static <T> EventStream<T> empty() {
        return Streams.empty();
    }

    /**
     * Creates a stream that fails immediately on every subscription.
     *
     * @param cause the non-null failure to report
     * @param <T>   the value type
     * @return the failed stream
     */
    static <T> EventStream<T> error(Throwable cause) {
        return Streams.error(cause);
    }

    /**
     * Emits the Future result once and completes, or reports its failure. Cancelling any
     * subscription requests cancellation of the shared Future with {@code cancel(true)}.
     * Resubscribing observes the same Future.
     *
     * @param future the shared non-null Future
     * @param <T>    the result type
     * @return the stream of the shared result
     */
    static <T> EventStream<T> fromCompletableFuture(CompletableFuture<? extends T> future) {
        return Streams.fromFuture(future);
    }

    /**
     * Calls the factory once per subscription, including each retry. Emits the resulting
     * Future's value and completes on success, or reports failure. Closing a subscription
     * requests cancellation of its unfinished Future with {@code cancel(true)}.
     *
     * @param factory the factory returning a non-null Future
     * @param <T>     the result type
     * @return the stream of results created on subscription
     */
    static <T> EventStream<T> fromCompletableFuture(Supplier<? extends CompletableFuture<? extends T>> factory) {
        return Streams.fromFuture(factory);
    }

    /**
     * Observes a JavaFX value. On subscription, attaches a listener on the JavaFX
     * application thread and emits the current value, then emits subsequent changes.
     * Closing the subscription removes the listener and prevents further delivery.
     *
     * @param source the non-null JavaFX value
     * @param <T>    the value type
     * @return the stream of the current value and its changes
     */
    static <T> EventStream<T> fromObservableValue(ObservableValue<? extends T> source) {
        return Streams.fromObservableValue(source);
    }
}
