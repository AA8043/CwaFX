package org.a8043.cwaFX;

import javafx.application.Platform;
import javafx.collections.ListChangeListener;
import javafx.concurrent.Task;
import org.a8043.cwaFX.events.Event;
import org.a8043.cwaFX.events.InitEvent;
import org.a8043.cwaFX.tasks.Tasks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

class TaskQueueTest {
    @BeforeAll
    static void startToolkit() throws Exception {
        CommandTestSupport.startToolkit();
    }

    @Test
    void rejectsOverflowAndReusesTheCapacityOfACancelledQueuedTask() throws Exception {
        CommandTestSupport.onFx(() -> {
            CwaFX app = new CwaFX(TaskQueueTest.class, new String[0]);
            configure(app, "taskThreadPoolSize", 1);
            configure(app, "taskQueueCapacity", 1);
            CountDownLatch release = new CountDownLatch(1);
            CountDownLatch running = new CountDownLatch(1);
            AtomicInteger cancellations = new AtomicInteger();
            Task<Void> worker = task(() -> {
                running.countDown();
                assertTrue(release.await(5, TimeUnit.SECONDS));
            });
            Task<Void> queued = task(() -> fail("The cancelled task was executed"));
            Task<Void> overflow = task(() -> {});
            queued.setOnCancelled(event -> cancellations.incrementAndGet());
            try (Tasks tasks = new Tasks(app)) {
                tasks.executeTask(worker);
                assertTrue(running.await(5, TimeUnit.SECONDS));
                tasks.executeTask(queued);
                assertThrows(RejectedExecutionException.class, () -> tasks.executeTask(overflow));
                assertEquals(List.of(worker, queued), tasks.getTasks());

                assertTrue(queued.cancel());
                assertEquals(1, cancellations.get());
                tasks.executeTask(overflow);
                assertEquals(List.of(worker, overflow), tasks.getTasks());
            } finally {
                release.countDown();
            }
            return null;
        });
    }

    @Test
    void backgroundCloseCancelsQueuedWorkAndClearsTheListOnFx() throws Exception {
        CwaFX app = new CwaFX(TaskQueueTest.class, new String[0]);
        configure(app, "taskThreadPoolSize", 1);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicBoolean changedOffFx = new AtomicBoolean();
        try (Tasks tasks = new Tasks(app)) {
            CommandTestSupport.onFx(() -> {
                tasks.getTasks().addListener((ListChangeListener<Task<?>>) _ -> {
                    if (!Platform.isFxApplicationThread()) changedOffFx.set(true);
                });
                return null;
            });
            Task<Void> active = task(() -> {
                started.countDown();
                assertTrue(release.await(5, TimeUnit.SECONDS));
            });
            Task<Void> queued = task(() -> fail("Cancelled work ran"));
            tasks.executeTask(active);
            assertTrue(started.await(5, TimeUnit.SECONDS));
            tasks.executeTask(queued);
            tasks.close();
            assertThrows(CancellationException.class, () -> queued.get(5, TimeUnit.SECONDS));
            assertThrows(CancellationException.class, () -> active.get(5, TimeUnit.SECONDS));
            assertThrows(RejectedExecutionException.class, () -> tasks.executeTask(task(() -> {})));
            assertTrue(CommandTestSupport.onFx(() -> tasks.getTasks().isEmpty()));
            assertFalse(changedOffFx.get());
        } finally {
            release.countDown();
        }
    }

    @Test
    void gracefulCloseLetsTheQueueDrain() throws Exception {
        CwaFX app = new CwaFX(TaskQueueTest.class, new String[0]);
        configure(app, "taskThreadPoolSize", 1);
        Field cancel = AppConfig.class.getDeclaredField("cancelTasksOnShutdown");
        cancel.setAccessible(true);
        cancel.setBoolean(app.getConfig(), false);
        CountDownLatch release = new CountDownLatch(1);
        try (Tasks tasks = new Tasks(app)) {
            Task<Void> active = task(() -> assertTrue(release.await(5, TimeUnit.SECONDS)));
            Task<Void> queued = task(() -> {});
            tasks.executeTask(active);
            tasks.executeTask(queued);
            tasks.close();
            release.countDown();
            active.get(5, TimeUnit.SECONDS);
            queued.get(5, TimeUnit.SECONDS);
            assertTrue(CommandTestSupport.onFx(() -> tasks.getTasks().isEmpty()));
        } finally {
            release.countDown();
        }
    }

    @Test
    void taskStreamsUseQueueLimitsAndDetachOnGracefulClose() throws Exception {
        CwaFX app = new CwaFX(TaskQueueTest.class, new String[0]);
        configure(app, "taskThreadPoolSize", 1);
        configure(app, "taskQueueCapacity", 1);
        Field cancel = AppConfig.class.getDeclaredField("cancelTasksOnShutdown");
        cancel.setAccessible(true);
        cancel.setBoolean(app.getConfig(), false);
        CountDownLatch running = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger notifications = new AtomicInteger();
        AtomicReference<Throwable> rejected = new AtomicReference<>();
        Task<Void> active = task(() -> {
            running.countDown();
            assertTrue(release.await(5, TimeUnit.SECONDS));
        });
        Task<Void> queued = task(() -> {
        });
        try (Tasks tasks = new Tasks(app)) {
            var activeStream = tasks.asEventStream(() -> active);
            activeStream.subscribe(ignored -> notifications.incrementAndGet(),
                ignored -> notifications.incrementAndGet(), notifications::incrementAndGet);
            assertTrue(running.await(5, TimeUnit.SECONDS));
            activeStream.subscribe(value -> fail("Already tracked"), rejected::set);
            assertInstanceOf(IllegalArgumentException.class, rejected.get());
            assertFalse(active.isCancelled());
            tasks.asEventStream(() -> queued).subscribe(ignored -> notifications.incrementAndGet(),
                ignored -> notifications.incrementAndGet(), notifications::incrementAndGet);
            tasks.asEventStream(() -> task(() -> fail("Rejected task ran")))
                .subscribe(value -> fail("Rejected task emitted"), rejected::set);
            assertInstanceOf(RejectedExecutionException.class, rejected.get());

            tasks.close();
            release.countDown();
            active.get(5, TimeUnit.SECONDS);
            queued.get(5, TimeUnit.SECONDS);
            assertTrue(CommandTestSupport.onFx(() -> tasks.getTasks().isEmpty()));
            assertEquals(0, notifications.get());
        } finally {
            release.countDown();
        }
    }

    @Test
    void closingASubscriptionRemovesOnlyItsRegistration() {
        CwaFX app = new CwaFX(TaskQueueTest.class, new String[0]);
        AtomicInteger calls = new AtomicInteger();
        Consumer<Event> listener = _ -> calls.incrementAndGet();
        CwaFX.EventSubscription removed = app.subscribeOnEvent(listener);
        try (var retained = app.subscribeOnEvent(listener)) {
            removed.close();
            removed.close();
            app.notifyEvent(new InitEvent(0));
        }
        app.notifyEvent(new InitEvent(0));
        assertEquals(1, calls.get());
    }

    private static void configure(CwaFX app, String name, int value) throws ReflectiveOperationException {
        Field field = AppConfig.class.getDeclaredField(name);
        field.setAccessible(true);
        field.setInt(app.getConfig(), value);
    }

    private static Task<Void> task(InterruptibleAction action) {
        return new Task<>() {
            @Override
            protected Void call() throws InterruptedException {
                action.run();
                return null;
            }
        };
    }

    private interface InterruptibleAction {
        void run() throws InterruptedException;
    }
}
