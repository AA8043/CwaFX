package org.a8043.cwaFX;

import javafx.application.Platform;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.function.Supplier;

final class FxDispatcher {
    private final Set<CompletableFuture<?>> pending = new HashSet<>();
    private final Set<Runnable> cleanups = new LinkedHashSet<>();
    private boolean stopping;
    private boolean cleanupFinished;

    <T> CompletableFuture<T> submit(Supplier<T> action) {
        CompletableFuture<T> result = new CompletableFuture<>();
        boolean onFx = Platform.isFxApplicationThread();
        synchronized (pending) {
            if (stopping) return CompletableFuture.failedFuture(unavailable());
            if (!onFx) pending.add(result);
        }
        if (onFx) {
            invoke(action, result);
        } else {
            result.whenComplete((_, _) -> remove(result));
            try {
                Platform.runLater(() -> {
                    if (remove(result) && !result.isDone()) invoke(action, result);
                });
            } catch (IllegalStateException failure) {
                result.completeExceptionally(new IllegalStateException("Unable to schedule work on the JavaFX application thread", failure));
            }
        }
        return result;
    }

    private boolean remove(CompletableFuture<?> result) {
        synchronized (pending) {
            return pending.remove(result);
        }
    }

    private static <T> void invoke(Supplier<T> action, CompletableFuture<T> result) {
        try {
            result.complete(action.get());
        } catch (Throwable failure) {
            result.completeExceptionally(failure);
        }
    }

    <T> T call(Supplier<T> action) {
        CompletableFuture<T> result = submit(AppContext.carryLifecycle(action));
        try {
            return result.get();
        } catch (InterruptedException failure) {
            result.cancel(false);
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for the JavaFX application thread", failure);
        } catch (ExecutionException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof RuntimeException exception) throw exception;
            if (cause instanceof Error error) throw error;
            throw new IllegalStateException(cause);
        }
    }

    boolean isStopping() {
        synchronized (pending) {
            return stopping;
        }
    }

    void stop() {
        List<CompletableFuture<?>> abandoned;
        synchronized (pending) {
            stopping = true;
            abandoned = List.copyOf(pending);
            pending.clear();
        }
        abandoned.forEach(result -> result.completeExceptionally(unavailable()));
    }

    void cleanup(Runnable cleanup) {
        if (Platform.isFxApplicationThread()) {
            cleanup.run();
            return;
        }
        synchronized (cleanups) {
            if (cleanupFinished) return;
            cleanups.add(cleanup);
        }
        try {
            Platform.runLater(() -> {
                boolean queued;
                synchronized (cleanups) {
                    queued = cleanups.remove(cleanup);
                }
                if (queued) cleanup.run();
            });
        } catch (IllegalStateException unavailable) {
            synchronized (cleanups) {
                cleanups.remove(cleanup);
            }
        }
    }

    List<Runnable> finishCleanup() {
        synchronized (cleanups) {
            cleanupFinished = true;
            List<Runnable> finished = List.copyOf(cleanups);
            cleanups.clear();
            return finished;
        }
    }

    private static IllegalStateException unavailable() {
        return new IllegalStateException("The JavaFX application is stopping.");
    }
}
