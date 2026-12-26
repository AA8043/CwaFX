package org.a8043.cwaFX.internal.stream;

import javafx.concurrent.Task;
import org.a8043.cwaFX.AppContext;
import org.a8043.cwaFX.userEvent.EventStream;

import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

/**
 * Connects stream subscriptions to the task service's tracked completion hook.
 *
 * @hidden
 */
public final class TaskStreams {
    private TaskStreams() {
    }

    public static <T> EventStream<T> adapt(AppContext context, Supplier<? extends Task<T>> factory,
                                           BiConsumer<Task<T>, Completion> submit) {
        Objects.requireNonNull(factory, "taskFactory");
        return new Stream<>(link -> {
            try {
                Task<T> task = Objects.requireNonNull(factory.get(), "Task factory returned null");
                TaskObserver<T> observer = new TaskObserver<>(task, link);
                link.onClose(observer::cancel);
                if (!link.isClosed()) submit.accept(task, observer);
            } catch (Throwable failure) {
                link.dispatch(() -> link.fail(failure), false);
            }
        }, Set.of(), context);
    }

    public interface Completion {
        boolean claim();

        void succeeded();

        void failed(Throwable failure);

        void cancelled();

        void detach();
    }

    private static final class TaskObserver<T> implements Completion {
        private final Task<T> task;
        private final Stream.Link<T> link;
        private volatile boolean owned;
        private volatile boolean detached;

        private TaskObserver(Task<T> task, Stream.Link<T> link) {
            this.task = task;
            this.link = link;
        }

        private void cancel() {
            if (owned && !detached && !task.isDone()) task.cancel();
        }

        @Override
        public boolean claim() {
            owned = true;
            return !link.isClosed();
        }

        @Override
        public void succeeded() {
            link.dispatch(() -> {
                link.next(task.getValue());
                link.complete();
            }, true);
        }

        @Override
        public void failed(Throwable failure) {
            link.dispatch(() -> link.fail(failure), true);
        }

        @Override
        public void cancelled() {
            failed(new CancellationException("Task was cancelled."));
        }

        @Override
        public void detach() {
            detached = true;
            link.cancelPipeline();
        }
    }
}
