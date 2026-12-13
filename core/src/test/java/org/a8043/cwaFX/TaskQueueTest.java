package org.a8043.cwaFX;

import javafx.concurrent.Task;
import org.a8043.cwaFX.tasks.Tasks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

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
