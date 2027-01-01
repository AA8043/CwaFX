package org.a8043.cwaFX.window;

import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.beans.value.ChangeListener;
import javafx.concurrent.Task;
import javafx.event.EventHandler;
import javafx.stage.Stage;
import javafx.stage.WindowEvent;
import lombok.extern.slf4j.Slf4j;

import static org.a8043.cwaFX.window.TaskbarProgressBackend.Progress;
import static org.a8043.cwaFX.window.TaskbarProgressBackend.State;

@Slf4j
final class WindowTaskbarProgress implements AutoCloseable {
    private final Stage stage;
    private final TaskbarProgressBackend backend;
    private final InvalidationListener taskChanged = _ -> updateFromTask();
    private final ChangeListener<Boolean> showingChanged = (_, _, showing) -> {
        if (showing) scheduleSync();
        else closeSession();
    };
    // Clear the taskbar button while the native window is still visible.
    private final EventHandler<WindowEvent> hiding = _ -> closeSession();
    private Progress requested = Progress.CLEAR;
    private Task<?> task;
    private TaskbarProgressBackend.Session session;
    private boolean syncPending;
    private boolean failureReported;
    private boolean closed;

    WindowTaskbarProgress(Stage stage, TaskbarProgressBackend backend) {
        this.stage = stage;
        this.backend = backend;
        stage.showingProperty().addListener(showingChanged);
        stage.addEventFilter(WindowEvent.WINDOW_HIDING, hiding);
    }

    void set(Progress progress) {
        unbind();
        request(progress);
    }

    void bind(Task<?> next) {
        unbind();
        task = next;
        task.stateProperty().addListener(taskChanged);
        task.progressProperty().addListener(taskChanged);
        updateFromTask();
    }

    private void updateFromTask() {
        if (task == null) return;
        switch (task.getState()) {
            case READY -> request(Progress.CLEAR);
            case SCHEDULED, RUNNING -> {
                double progress = task.getProgress();
                request(Double.isFinite(progress) && progress >= 0
                    ? new Progress(State.NORMAL, Math.min(progress, 1)) : Progress.INDETERMINATE);
            }
            case SUCCEEDED, CANCELLED, FAILED -> set(Progress.CLEAR);
        }
    }

    private void unbind() {
        if (task != null) {
            task.stateProperty().removeListener(taskChanged);
            task.progressProperty().removeListener(taskChanged);
            task = null;
        }
    }

    private void request(Progress progress) {
        requested = progress;
        scheduleSync();
    }

    private void scheduleSync() {
        if (closed || syncPending || !stage.isShowing()) return;
        syncPending = true;
        Platform.runLater(this::sync);
    }

    private void sync() {
        syncPending = false;
        if (closed || !stage.isShowing()) return;
        try {
            if (session == null && requested.state() != State.CLEAR) session = backend.open(stage);
            if (session != null) session.apply(requested);
            failureReported = false;
        } catch (RuntimeException | LinkageError failure) {
            if (!failureReported) log.warn("Could not update window taskbar progress.", failure);
            failureReported = true;
        }
    }

    private void closeSession() {
        var previous = session;
        session = null;
        failureReported = false;
        if (previous != null) {
            try {
                previous.close();
            } catch (RuntimeException | LinkageError failure) {
                log.warn("Could not release window taskbar progress.", failure);
            }
        }
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        stage.removeEventFilter(WindowEvent.WINDOW_HIDING, hiding);
        stage.showingProperty().removeListener(showingChanged);
        unbind();
        closeSession();
    }
}
