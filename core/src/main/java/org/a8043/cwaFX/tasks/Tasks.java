package org.a8043.cwaFX.tasks;

import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.concurrent.Task;
import javafx.concurrent.WorkerStateEvent;
import javafx.event.EventHandler;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.a8043.cwaFX.CwaFX;
import org.a8043.cwaFX.events.DestroyEvent;
import org.a8043.cwaFX.internal.stream.TaskStreams;
import org.a8043.cwaFX.userEvent.EventStream;

import java.lang.ref.WeakReference;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Executes JavaFX tasks in an application-owned thread pool and tracks them on the FX thread.
 * The application closes this service on {@link DestroyEvent}; callers creating a service
 * manually are responsible for closing it. Observe {@link #getTasks()} on the FX thread
 * and do not modify that list directly.
 */
@Slf4j
public class Tasks implements AutoCloseable {
    private final ThreadPoolExecutor executor;
    private final CwaFX application;
    private final long trackingCapacity;
    private final boolean cancelOnShutdown;
    private final CwaFX.EventSubscription destroySubscription;
    private final Map<Task<?>, TaskCompletion> tracked = new LinkedHashMap<>();
    private List<TaskCompletion> closingTasks = List.of();
    private volatile boolean closed;
    @Getter
    private final ObservableList<Task<?>> tasks = FXCollections.observableArrayList();

    public Tasks(CwaFX cwaFX) {
        application = cwaFX;
        int threadCount = cwaFX.getConfig().getTaskThreadPoolSize();
        int queueCapacity = cwaFX.getConfig().getTaskQueueCapacity();
        if (queueCapacity <= 0) throw new IllegalArgumentException("taskQueueCapacity must be positive.");
        trackingCapacity = (long) threadCount + queueCapacity;
        executor = new ThreadPoolExecutor(threadCount, threadCount,
            60, TimeUnit.SECONDS, new LinkedBlockingQueue<>(queueCapacity));
        cancelOnShutdown = cwaFX.getConfig().isCancelTasksOnShutdown();
        synchronized (tracked) {
            destroySubscription = cwaFX.subscribeOnEvent(event -> {
                if (event instanceof DestroyEvent) close();
            });
        }
    }

    /**
     * Submits a task to the bounded pool and tracks accepted tasks on the FX thread.
     * May be called on the FX thread or a background thread while JavaFX is running.
     * Background callers wait for tracking to complete, but not for task execution.
     * Submit each task only once. Existing success, failure and cancellation handlers
     * are preserved; completion events remove the task from the list.
     *
     * <p>Execution failures are logged and reported by the task's failed state,
     * {@link Task#getException()} and failure event, not thrown by this submission method.
     *
     * @param task a non-null, not previously submitted task
     * @return the submitted task
     * @throws RejectedExecutionException if this service is closed or the executor rejects submission
     * @throws IllegalStateException if JavaFX is unavailable
     * @throws RuntimeException if waiting for the FX thread is interrupted; the interrupt flag is restored
     */
    public <T> Task<T> executeTask(Task<T> task) {
        if (closed) throw new RejectedExecutionException("The task manager is closed.");
        Objects.requireNonNull(task, "Task");
        application.getContext().callOnFxThread(() -> {
            submit(task, null);
            return null;
        });
        return task;
    }

    /**
     * Starts a fresh task on each subscription, including each retry, using this service's
     * executor and queue limits. The task appears in {@link #getTasks()} until it finishes.
     * After it is untracked, the stream emits its result and completes on success, or
     * reports its failure or external cancellation. Completion originates on the FX thread.
     *
     * <p>Closing a subscription calls {@link Task#cancel()} when the task is still unfinished.
     * Closing this service silently detaches active task streams and applies its configured
     * shutdown policy. Task creation and submission failures are reported to the stream's
     * error callback.
     *
     * @param taskFactory the factory supplying a new, unsubmitted task per subscription
     * @param <T>         the task result type
     * @return a stream that submits its task when subscribed to
     */
    public <T> EventStream<T> asEventStream(Supplier<? extends Task<T>> taskFactory) {
        return TaskStreams.adapt(application.getContext(), taskFactory, (task, completion) ->
            application.getContext().callOnFxThread(() -> {
                submit(task, completion);
                return null;
            }));
    }

    private void submit(Task<?> task, TaskStreams.Completion observer) {
        synchronized (tracked) {
            if (closed) throw new RejectedExecutionException("The task manager is closed.");
            if (tracked.size() >= trackingCapacity) throw new RejectedExecutionException("The task queue is full.");
            if (task.isDone() || tracked.containsKey(task)) {
                throw new IllegalArgumentException("Submit each task only once.");
            }
            if (observer != null && !observer.claim()) return;
            TaskCompletion completion = new TaskCompletion(this, task, observer);
            completion.addHandlers();
            try {
                executor.execute(task);
            } catch (RejectedExecutionException exception) {
                completion.removeHandlers();
                throw exception;
            }
            tracked.put(task, completion);
        }
        tasks.add(task);
    }

    private static final class TaskCompletion implements EventHandler<WorkerStateEvent> {
        private final WeakReference<Tasks> owner;
        private final Task<?> task;
        private TaskStreams.Completion observer;

        TaskCompletion(Tasks owner, Task<?> task, TaskStreams.Completion observer) {
            this.owner = new WeakReference<>(owner);
            this.task = task;
            this.observer = observer;
        }

        void addHandlers() {
            task.addEventHandler(WorkerStateEvent.WORKER_STATE_CANCELLED, this);
            task.addEventHandler(WorkerStateEvent.WORKER_STATE_FAILED, this);
            task.addEventHandler(WorkerStateEvent.WORKER_STATE_SUCCEEDED, this);
        }

        void removeHandlers() {
            task.removeEventHandler(WorkerStateEvent.WORKER_STATE_CANCELLED, this);
            task.removeEventHandler(WorkerStateEvent.WORKER_STATE_FAILED, this);
            task.removeEventHandler(WorkerStateEvent.WORKER_STATE_SUCCEEDED, this);
        }

        void cancel() {
            try {
                task.cancel();
            } catch (IllegalStateException failure) {
                if (!task.isCancelled()) throw failure;
                log.debug("JavaFX could not publish a cancelled task state", failure);
            }
        }

        void detach() {
            TaskStreams.Completion current = takeObserver();
            if (current != null) current.detach();
        }

        private synchronized TaskStreams.Completion takeObserver() {
            TaskStreams.Completion current = observer;
            observer = null;
            return current;
        }

        @Override
        public void handle(WorkerStateEvent event) {
            removeHandlers();
            Tasks service = owner.get();
            if (service == null) return;
            synchronized (service.tracked) {
                service.tracked.remove(task);
            }
            if (event.getEventType() == WorkerStateEvent.WORKER_STATE_CANCELLED) service.executor.remove(task);
            service.tasks.remove(task);
            if (event.getEventType() == WorkerStateEvent.WORKER_STATE_FAILED) {
                log.error("Background task failed", task.getException());
            }
            TaskStreams.Completion current = takeObserver();
            if (current == null) return;
            if (service.closed) current.detach();
            else if (event.getEventType() == WorkerStateEvent.WORKER_STATE_SUCCEEDED) current.succeeded();
            else if (event.getEventType() == WorkerStateEvent.WORKER_STATE_FAILED) current.failed(task.getException());
            else current.cancelled();
        }
    }

    /**
     * Stops accepting tasks and clears the tracked list on FX when available.
     * Repeated calls have no effect. Off FX, list cleanup may run after this method returns.
     * With {@code cancelTasksOnShutdown=true} (the default), interrupts the executor and
     * requests cancellation of tracked tasks. Otherwise, submitted tasks finish normally.
     * Does not wait for executor termination; tasks must cooperate with cancellation,
     * and running executor threads may keep the JVM alive until they finish.
     */
    @Override
    public void close() {
        List<TaskCompletion> completions;
        boolean onFx = Platform.isFxApplicationThread();
        synchronized (tracked) {
            if (closed) return;
            closed = true;
            completions = List.copyOf(tracked.values());
            closingTasks = completions;
            tracked.clear();
            if (cancelOnShutdown) executor.getQueue().clear();
            if (!onFx) {
                WeakReference<Tasks> owner = new WeakReference<>(this);
                application.getContext().cleanUpOnFxThread(() -> {
                    Tasks service = owner.get();
                    if (service != null) service.clearOnFx();
                });
            }
        }
        destroySubscription.close();
        try {
            completions.forEach(TaskCompletion::detach);
            if (cancelOnShutdown) cancelAll(completions);
        } finally {
            if (cancelOnShutdown) executor.shutdownNow();
            else executor.shutdown();
            if (onFx) clearOnFx();
        }
    }

    private static void cancelAll(List<TaskCompletion> completions) {
        Throwable failure = null;
        for (TaskCompletion completion : completions) {
            try {
                completion.cancel();
            } catch (RuntimeException | Error rejected) {
                if (failure == null) failure = rejected;
                else if (failure != rejected) failure.addSuppressed(rejected);
            }
        }
        if (failure instanceof RuntimeException exception) throw exception;
        if (failure instanceof Error error) throw error;
    }

    private void clearOnFx() {
        List<TaskCompletion> completions;
        synchronized (tracked) {
            completions = closingTasks;
            closingTasks = List.of();
        }
        completions.forEach(TaskCompletion::removeHandlers);
        tasks.clear();
    }

    boolean isClosed() {
        return closed;
    }

    /**
     * Creates a view backed by the tracked task list. Call on the FX thread.
     * @return a TasksView that displays the list of tasks
     */
    public TasksView createView() {
        return new TasksView(tasks);
    }
}
