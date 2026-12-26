package org.a8043.cwaFX;

import javafx.application.Platform;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.value.ChangeListener;
import javafx.concurrent.Task;
import javafx.util.Pair;
import org.a8043.cwaFX.tasks.Tasks;
import org.a8043.cwaFX.userEvent.EventStream;
import org.a8043.cwaFX.userEvent.Scheduler;
import org.a8043.cwaFX.userEvent.Subscription;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(30)
class EventStreamOperatorsTest {
    private static final Duration WINDOW = Duration.ofSeconds(1);

    @BeforeAll
    static void startToolkit() throws Exception {
        CommandTestSupport.startToolkit();
    }

    @Test
    void transformationsAreIndependentAndTerminalFailuresCloseTheSubscription() {
        TestSource<Integer> input = new TestSource<>();
        List<String> values = new ArrayList<>();
        AtomicInteger completions = new AtomicInteger();
        var stream = input.filter(i -> i > 0).map(i -> i == 1 ? null : String.valueOf(i)).distinctUntilChanged().take(2);
        stream.subscribe(values::add, EventStreamOperatorsTest::unexpected, completions::incrementAndGet);
        input.emit(-1);
        input.emit(1);
        input.emit(1);
        input.emit(2);
        input.emit(3);
        assertEquals(Arrays.asList(null, "2"), values);
        assertEquals(1, completions.get());
        assertEquals(0, input.subscribers.size());
        stream.subscribe(values::add);
        input.emit(1);
        assertNull(values.getLast());

        IllegalStateException failure = new IllegalStateException("consumer");
        AtomicReference<Throwable> error = new AtomicReference<>();
        input.map(i -> i).subscribe(value -> {
            throw failure;
        }, error::set);
        input.emit(2);
        assertSame(failure, error.get());
        assertEquals(0, input.subscribers.size());
        assertSame(failure, assertThrows(IllegalStateException.class, () ->
            EventStream.just(1).subscribe(value -> {
                throw failure;
            })));
    }

    @Test
    void flatteningCancelsOldFuturesAndWaitsForTheRemainingInners() {
        TestSource<CompletableFuture<Integer>> source = new TestSource<>();
        List<Integer> values = new ArrayList<>();
        AtomicInteger completed = new AtomicInteger();
        source.switchMap(EventStream::fromCompletableFuture)
            .subscribe(values::add, EventStreamOperatorsTest::unexpected, completed::incrementAndGet);
        CompletableFuture<Integer> first = new CompletableFuture<>();
        CompletableFuture<Integer> second = new CompletableFuture<>();
        source.emit(first);
        source.emit(second);
        assertTrue(first.isCancelled());
        source.end();
        assertEquals(0, completed.get());
        second.complete(2);
        assertEquals(List.of(2), values);
        assertEquals(1, completed.get());

        source.flatMap(EventStream::fromCompletableFuture)
            .subscribe(values::add, EventStreamOperatorsTest::unexpected, completed::incrementAndGet);
        var slow = new CompletableFuture<Integer>();
        var fast = new CompletableFuture<Integer>();
        source.emit(slow);
        source.emit(fast);
        source.end();
        fast.complete(4);
        slow.complete(3);
        assertEquals(List.of(2, 4, 3), values);
        assertEquals(2, completed.get());
    }

    @Test
    void combinesLatestValuesPairsAndMergedCompletion() {
        TestSource<Integer> left = new TestSource<>();
        TestSource<String> right = new TestSource<>();
        List<String> combined = new ArrayList<>();
        List<Pair<Integer, String>> zipped = new ArrayList<>();
        AtomicInteger completed = new AtomicInteger();
        left.combineLatest(right, (i, label) -> i + label)
            .subscribe(combined::add, EventStreamOperatorsTest::unexpected, completed::incrementAndGet);
        left.zip(right).subscribe(zipped::add, EventStreamOperatorsTest::unexpected, completed::incrementAndGet);
        left.emit(1);
        left.emit(2);
        right.emit("a");
        left.end();
        right.emit("b");
        right.emit("c");
        assertEquals(List.of("2a", "2b", "2c"), combined);
        assertEquals(List.of(new Pair<>(1, "a"), new Pair<>(2, "b")), zipped);
        assertEquals(1, completed.get());
        right.end();
        assertEquals(2, completed.get());
        List<Integer> merged = new ArrayList<>();
        EventStream.just(1).mergeWith(EventStream.just(2))
            .subscribe(merged::add, EventStreamOperatorsTest::unexpected, completed::incrementAndGet);
        assertEquals(List.of(1, 2), merged);
        assertEquals(3, completed.get());
        EventStream.<Integer>empty().combineLatest(right, (i, label) -> i + label)
            .subscribe(value -> fail("Unexpected value"), EventStreamOperatorsTest::unexpected, completed::incrementAndGet);
        assertTrue(right.subscribers.isEmpty());
        assertEquals(4, completed.get());
    }

    @Test
    void concurrentInputsAreDeliveredSerially() throws Exception {
        var first = new CompletableFuture<Integer>();
        var second = new CompletableFuture<Integer>();
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var done = new CountDownLatch(1);
        List<Integer> values = new ArrayList<>();
        EventStream.fromCompletableFuture(first).mergeWith(EventStream.fromCompletableFuture(second))
            .subscribe(value -> {
                if (value == 1) {
                    entered.countDown();
                    try {
                        assertTrue(release.await(5, TimeUnit.SECONDS));
                    } catch (InterruptedException failure) {
                        Thread.currentThread().interrupt();
                        fail(failure);
                    }
                }
                values.add(value);
            }, EventStreamOperatorsTest::unexpected, done::countDown);

        try (var worker = Executors.newSingleThreadExecutor()) {
            worker.submit(() -> first.complete(1));
            try {
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                second.complete(2);
                assertEquals(1, done.getCount());
            } finally {
                release.countDown();
            }
            assertTrue(done.await(5, TimeUnit.SECONDS));
        }
        assertEquals(List.of(1, 2), values);
    }

    @Test
    void stopsAtTriggerAndRetriesSynchronousErrorsWithoutRecursion() {
        AtomicInteger attempts = new AtomicInteger();
        AtomicInteger completed = new AtomicInteger();
        List<Integer> values = new ArrayList<>();
        RuntimeException error = new IllegalArgumentException("failed");
        EventStream.<Integer>fromCompletableFuture(() -> {
            attempts.incrementAndGet();
            return CompletableFuture.failedFuture(error);
        }).retry(10_000).onErrorResume(failure -> {
            assertSame(error, failure);
            return EventStream.just(8);
        }).subscribe(values::add, EventStreamOperatorsTest::unexpected, completed::incrementAndGet);
        assertEquals(10_001, attempts.get());
        assertEquals(List.of(8), values);
        assertEquals(1, completed.get());

        TestSource<Integer> input = new TestSource<>();
        input.takeUntil(EventStream.just(true)).subscribe(values::add,
            EventStreamOperatorsTest::unexpected, completed::incrementAndGet);
        assertTrue(input.subscribers.isEmpty());
        input.takeUntil(EventStream.empty()).subscribe(values::add);
        input.emit(9);
        assertEquals(List.of(8, 9), values);
        assertEquals(2, completed.get());
        EventStream.fromCompletableFuture(() -> {
            fail("take(0) should not subscribe");
            return CompletableFuture.completedFuture(0);
        }).take(0).subscribe(values::add);
    }

    @Test
    void debounceReplacesTimersFlushesOnCompletionAndCancelsSilently() {
        TestSource<Integer> input = new TestSource<>();
        ManualScheduler timer = new ManualScheduler();
        List<Integer> values = new ArrayList<>();
        AtomicInteger completed = new AtomicInteger();
        var subscription = input.debounce(WINDOW, timer).subscribe(values::add,
            EventStreamOperatorsTest::unexpected, completed::incrementAndGet);
        input.emit(1);
        var obsolete = timer.jobs.getLast();
        input.emit(2);
        assertTrue(obsolete.cancelled);
        obsolete.action.run();
        timer.jobs.getLast().action.run();
        input.emit(3);
        input.end();
        assertEquals(List.of(2, 3), values);
        assertEquals(1, completed.get());
        assertTrue(timer.jobs.getLast().cancelled);
        subscription.close();

        try (var pending = input.debounce(WINDOW, timer).subscribe(values::add)) {
            input.emit(4);
        }
        timer.jobs.getLast().action.run();
        assertEquals(List.of(2, 3), values);

        Duration longWindow = Duration.ofMinutes(1);
        input.throttle(longWindow).subscribe(values::add);
        input.throttleTrailing(longWindow).subscribe(values::add);
        input.emit(5);
        input.emit(6);
        assertEquals(List.of(2, 3, 5), values);
        input.end();
        assertEquals(List.of(2, 3, 5, 6), values);
    }

    @Test
    void bridgesFxPropertyWhileObservedAndEmitsFutureCompletionsOnFx() throws Exception {
        CompletableFuture<Integer> future = new CompletableFuture<>();
        CountDownLatch delivered = new CountDownLatch(1);
        List<Integer> changes = new ArrayList<>();
        CommandTestSupport.onFx(() -> {
            var source = new SimpleObjectProperty<>(2);
            var value = EventStream.fromObservableValue(source).map(i -> i * 2).toObservableValue(0);
            ChangeListener<Integer> listener = (observable, previous, next) -> changes.add(next);
            assertEquals(0, value.getValue());
            value.addListener(listener);
            source.set(3);
            value.removeListener(listener);
            source.set(4);
            assertEquals(6, value.getValue());
            value.addListener(listener);
            value.removeListener(listener);
            assertEquals(List.of(4, 6, 8), changes);

            var futureValue = EventStream.fromCompletableFuture(future).toObservableValue(-1);
            futureValue.addListener((observable, previous, next) -> {
                assertTrue(Platform.isFxApplicationThread());
                if (next == 11) delivered.countDown();
            });
            return null;
        });
        future.complete(11);
        assertTrue(delivered.await(5, TimeUnit.SECONDS));
        CompletableFuture<Integer> standalone = new CompletableFuture<>();
        EventStream.just(14).subscribe(EventStream.DeliveryThread.FX, value -> {
            assertTrue(Platform.isFxApplicationThread());
            standalone.complete(value);
        }, standalone::completeExceptionally);
        assertEquals(14, standalone.get(5, TimeUnit.SECONDS));
    }

    @Test
    void tasksRetryAfterUntrackingAndCancellationReachesTheRunningTask() throws Exception {
        CwaFX app = new CwaFX(EventStreamOperatorsTest.class, new String[0]);
        try (Tasks tasks = new Tasks(app)) {
            AtomicInteger attempts = new AtomicInteger();
            CompletableFuture<Integer> result = new CompletableFuture<>();
            tasks.asEventStream(() -> new Task<Integer>() {
                @Override
                protected Integer call() {
                    if (attempts.incrementAndGet() == 1) throw new IllegalStateException("first attempt");
                    return 12;
                }
            }).retry(1).subscribe(result::complete, result::completeExceptionally);
            assertEquals(12, result.get(5, TimeUnit.SECONDS));
            assertEquals(2, attempts.get());

            CountDownLatch running = new CountDownLatch(1);
            CountDownLatch interrupted = new CountDownLatch(1);
            Task<Integer> task = new Task<>() {
                @Override
                protected Integer call() throws InterruptedException {
                    running.countDown();
                    try {
                        new CountDownLatch(1).await();
                    } finally {
                        interrupted.countDown();
                    }
                    return 0;
                }
            };
            try (var subscription = tasks.asEventStream(() -> task).subscribe(value -> fail("Cancelled task emitted"))) {
                assertTrue(running.await(5, TimeUnit.SECONDS));
            }
            assertTrue(interrupted.await(5, TimeUnit.SECONDS));
            assertTrue(task.isCancelled());
        }
    }

    private static void unexpected(Throwable failure) {
        fail(failure);
    }

    private static final class TestSource<T> implements EventStream<T> {
        private record Observer<T>(Consumer<? super T> next, Runnable complete) {
        }

        private final List<Observer<T>> subscribers = new ArrayList<>();

        @Override
        public Subscription subscribe(DeliveryThread thread, Consumer<? super T> next,
                                      Consumer<? super Throwable> error, Runnable complete) {
            Observer<T> observer = new Observer<>(next, complete);
            subscribers.add(observer);
            return () -> subscribers.remove(observer);
        }

        void emit(T value) {
            List.copyOf(subscribers).forEach(observer -> observer.next().accept(value));
        }

        void end() {
            List.copyOf(subscribers).forEach(observer -> observer.complete().run());
        }
    }

    private static final class ManualScheduler implements Scheduler {
        private final List<Job> jobs = new ArrayList<>();

        @Override
        public Subscription schedule(Duration delay, Runnable action) {
            assertEquals(WINDOW, delay);
            Job job = new Job(action);
            jobs.add(job);
            return () -> job.cancelled = true;
        }

        private static final class Job {
            private final Runnable action;
            private boolean cancelled;

            private Job(Runnable action) {
                this.action = action;
            }
        }
    }
}
