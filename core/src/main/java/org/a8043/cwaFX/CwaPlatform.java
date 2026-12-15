package org.a8043.cwaFX;

import javafx.application.Platform;
import lombok.Getter;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * Provides a static facade for interacting with the active CwaFX application.
 */
@Getter
public class CwaPlatform {
    private static volatile CwaFX cwa;
    private static volatile boolean fxAvailable;

    static void setCwa(CwaFX cwa) {
        CwaPlatform.cwa = cwa;
        fxAvailable = false;
    }

    static void markFxAvailable() {
        fxAvailable = true;
    }

    static void markFxUnavailable() {
        fxAvailable = false;
    }

    /**
     * Requests a bean using a fresh random name on each call. Scanned singleton beans
     * ignore that name; other types can produce a new retained instance on every call.
     * Uses the construction, readiness and failure rules of {@link AppContext#getBean}.
     *
     * @param clazz the registration type or concrete class
     * @param args constructor arguments used only when creating an instance
     * @param <T> the requested type
     * @return the cached singleton or the newly named instance
     */
    public static <T> T getBean(Class<T> clazz, Object... args) {
        return getBean(UUID.randomUUID().toString(), clazz, args);
    }

    /**
     * Retrieves or creates a bean in the active application context.
     * Uses the naming, construction, readiness and failure rules of {@link AppContext#getBean}.
     *
     * @param name the bean name, or an empty string for unique-type resolution
     * @param clazz the registration type or concrete class
     * @param args constructor arguments used only on creation
     * @param <T> the requested type
     * @return the cached or newly created bean
     */
    public static <T> T getBean(String name, Class<T> clazz, Object... args) {
        return cwa.getContext().getBean(clazz, name, args);
    }

    /**
     * Runs immediately on the FX thread, otherwise queues the task and returns without waiting.
     * Exceptions from queued work are handled by the FX thread; they do not propagate to the submitting caller.
     *
     * @param task the task to run
     * @throws IllegalStateException if called off the FX thread while JavaFX is unavailable
     */
    public static void runOnFxThread(Runnable task) {
        if (!fxAvailable && !Platform.isFxApplicationThread()) {
            throw new IllegalStateException("The JavaFX application is not running.");
        }
        if (Platform.isFxApplicationThread()) task.run();
        else Platform.runLater(() -> {
            if (fxAvailable) task.run();
        });
    }

    /**
     * Runs a callback on the FX thread and waits for its result. Runs immediately when already on FX.
     * Preserves the current synchronous framework lifecycle. Runtime exceptions and errors propagate
     * to the caller; interruption restores the interrupt flag and throws a runtime exception.
     *
     * @param task the callback to run
     * @param <R> the result type
     * @return the callback result
     * @throws IllegalStateException if JavaFX is unavailable or stops before queued work finishes
     * @throws RuntimeException if the callback fails or waiting is interrupted
     */
    public static <R> R runOnFxThread(Supplier<R> task) {
        if (Platform.isFxApplicationThread()) {
            AppContext.checkCancellation();
            return task.get();
        }
        CwaFX activeApp = cwa;
        if (!fxAvailable || activeApp == null) {
            throw new IllegalStateException("The JavaFX application is not running.");
        }
        return activeApp.getContext().runOnFxThread(task);
    }

    /**
     * Requests JavaFX shutdown, which triggers framework destruction callbacks.
     * This method does not wait for shutdown to complete.
     */
    public static void exit() {
        Platform.exit();
    }
}
