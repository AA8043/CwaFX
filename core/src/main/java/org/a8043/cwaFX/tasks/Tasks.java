package org.a8043.cwaFX.tasks;

import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.concurrent.Task;
import javafx.concurrent.WorkerStateEvent;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.a8043.cwaFX.CwaFX;
import org.a8043.cwaFX.CwaPlatform;
import org.a8043.cwaFX.events.DestroyEvent;

import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Executes JavaFX tasks in an application-owned thread pool and tracks them on the FX thread.
 * The application closes this service on {@link DestroyEvent}; callers creating a service
 * manually are responsible for closing it. Observe {@link #getTasks()} on the FX thread
 * and do not modify that list directly.
 */
@Slf4j
public class Tasks implements AutoCloseable {
    private final ThreadPoolExecutor executor;
    private final boolean cancelOnShutdown;
    private final AtomicBoolean closed = new AtomicBoolean();
    @Getter
    private final ObservableList<Task<?>> tasks = FXCollections.observableArrayList();

    public Tasks(CwaFX cwaFX) {
        int threadCount = cwaFX.getConfig().getTaskThreadPoolSize();
        executor = new ThreadPoolExecutor(threadCount, threadCount,
            60, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
        cancelOnShutdown = cwaFX.getConfig().isCancelTasksOnShutdown();
        cwaFX.addOnEvent(event -> {
            if (event instanceof DestroyEvent) close();
        });
    }

    /**
     * Tracks a task on the FX thread, then submits it to the background thread pool.
     * May be called on the FX thread or a background thread while JavaFX is running.
     * Background callers wait for tracking to complete, but not for task execution.
     * Submit each task only once. Existing success, failure and cancellation handlers
     * are preserved; completion events remove the task from the list.
     *
     * <p>Execution failures are logged and reported by the task's failed state,
     * {@link Task#getException()} and failure event, not thrown by this submission method.
     *
     * @param task a non-null, not previously submitted task
     * @throws RejectedExecutionException if this service is closed or the executor rejects submission
     * @throws IllegalStateException if JavaFX is unavailable
     * @throws RuntimeException if waiting for the FX thread is interrupted; the interrupt flag is restored
     */
    public void executeTask(Task<?> task) {
        if (closed.get()) throw new RejectedExecutionException("The task manager is closed.");
        task.addEventHandler(WorkerStateEvent.WORKER_STATE_CANCELLED, _ -> removeTask(task));
        task.addEventHandler(WorkerStateEvent.WORKER_STATE_FAILED, _ -> {
            log.error("Task failed: {}", task.getTitle(), task.getException());
            removeTask(task);
        });
        task.addEventHandler(WorkerStateEvent.WORKER_STATE_SUCCEEDED, _ -> removeTask(task));
        boolean tracked = CwaPlatform.runOnFxThread(() -> {
            if (closed.get()) return false;
            tasks.add(task);
            return true;
        });
        if (!tracked) throw new RejectedExecutionException("The task manager is closed.");
        try {
            executor.execute(task);
        } catch (RejectedExecutionException exception) {
            removeTask(task);
            throw exception;
        }
    }

    private void removeTask(Task<?> task) {
        if (Platform.isFxApplicationThread()) {
            tasks.remove(task);
        } else if (!closed.get()) {
            CwaPlatform.runOnFxThread(() -> {
                tasks.remove(task);
                return null;
            });
        }
    }

    /**
     * Stops accepting tasks and clears the tracked list. Repeated calls have no effect.
     * With {@code cancelTasksOnShutdown=true} (the default), interrupts the executor and
     * requests cancellation of tracked tasks. Otherwise, submitted tasks finish normally.
     * Does not wait for executor termination; tasks must cooperate with cancellation,
     * and running executor threads may keep the JVM alive until they finish.
     */
    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) return;

        Runnable clearTasks = () -> {
            // Cancellation handlers synchronously remove tasks from the observed list on FX.
            if (cancelOnShutdown) List.copyOf(tasks).forEach(Task::cancel);
            tasks.clear();
        };
        try {
            if (Platform.isFxApplicationThread()) {
                clearTasks.run();
            } else if (CwaFX.getInstance() != null) {
                try {
                    CwaPlatform.runOnFxThread(() -> {
                        clearTasks.run();
                        return null;
                    });
                } catch (IllegalStateException ignored) {
                    tasks.clear();
                }
            } else {
                tasks.clear();
            }
        } finally {
            // Mark tasks cancelled before interrupting the pool, so interruption is not
            // misreported as task failure during an application-initiated cancellation.
            if (cancelOnShutdown) executor.shutdownNow();
            else executor.shutdown();
        }
    }

    boolean isClosed() {
        return closed.get();
    }

    /**
     * Creates a view backed by the tracked task list. Call on the FX thread.
     * @return a TasksView that displays the list of tasks
     */
    public TasksView createView() {
        return new TasksView(tasks);
    }
}
