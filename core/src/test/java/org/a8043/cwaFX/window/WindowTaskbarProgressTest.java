package org.a8043.cwaFX.window;

import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.concurrent.WorkerStateEvent;
import javafx.stage.Stage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.a8043.cwaFX.window.TaskbarProgressBackend.Progress;
import static org.a8043.cwaFX.window.TaskbarProgressBackend.State;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Timeout(20)
class WindowTaskbarProgressTest {
    @BeforeAll
    static void startToolkit() throws Exception {
        WindowChromeTest.startToolkit();
    }

    @Test
    void defersUntilShownAndReleasesEachVisibleSession() throws Exception {
        Fixture fixture = onFx(Fixture::new);
        try {
            onFx(() -> {
                fixture.progress.set(Progress.INDETERMINATE);
                return null;
            });
            onFx(() -> {
                assertTrue(fixture.backend.sessions.isEmpty());
                fixture.stage.show();
                return null;
            });
            onFx(() -> {
                assertEquals(List.of(Progress.INDETERMINATE), fixture.backend.sessions.getFirst().updates);
                fixture.stage.hide();
                assertEquals(1, fixture.backend.sessions.getFirst().closes);
                fixture.progress.set(new Progress(State.NORMAL, 0.4));
                fixture.stage.show();
                return null;
            });
            onFx(() -> {
                assertEquals(2, fixture.backend.sessions.size());
                assertEquals(List.of(new Progress(State.NORMAL, 0.4)), fixture.backend.sessions.getLast().updates);
                fixture.progress.set(Progress.CLEAR);
                return null;
            });
            onFx(() -> {
                assertEquals(Progress.CLEAR, fixture.backend.sessions.getLast().updates.getLast());
                fixture.progress.close();
                assertEquals(1, fixture.backend.sessions.getLast().closes);
                fixture.stage.hide();
                fixture.stage.show();
                return null;
            });
            onFx(() -> {
                assertEquals(2, fixture.backend.sessions.size());
                return null;
            });
        } finally {
            close(fixture);
        }
    }

    @Test
    void bindsActiveTaskProgressAndClearsOnEveryTerminalState() throws Exception {
        for (var terminal : List.of(WorkerStateEvent.WORKER_STATE_SUCCEEDED, WorkerStateEvent.WORKER_STATE_FAILED,
                                   WorkerStateEvent.WORKER_STATE_CANCELLED)) {
            Fixture fixture = onFx(Fixture::new);
            TestTask task = new TestTask(terminal == WorkerStateEvent.WORKER_STATE_FAILED);
            CountDownLatch running = new CountDownLatch(1);
            CountDownLatch finished = new CountDownLatch(1);
            try {
                onFx(() -> {
                    task.addEventHandler(WorkerStateEvent.WORKER_STATE_RUNNING, _ -> running.countDown());
                    task.addEventHandler(terminal, _ -> finished.countDown());
                    fixture.stage.show();
                    fixture.progress.bind(task);
                    return null;
                });
                onFx(() -> {
                    assertTrue(fixture.backend.sessions.isEmpty());
                    return null;
                });
                Thread.startVirtualThread(task);
                assertTrue(running.await(5, TimeUnit.SECONDS));
                onFx(() -> {
                    assertEquals(Progress.INDETERMINATE, fixture.backend.sessions.getFirst().updates.getLast());
                    task.report(2, 5);
                    return null;
                });
                onFx(() -> {
                    assertEquals(new Progress(State.NORMAL, 0.4), fixture.backend.sessions.getFirst().updates.getLast());
                    if (terminal == WorkerStateEvent.WORKER_STATE_CANCELLED) task.cancel();
                    else task.release.countDown();
                    return null;
                });
                assertTrue(finished.await(5, TimeUnit.SECONDS));
                onFx(() -> {
                    assertEquals(Progress.CLEAR, fixture.backend.sessions.getFirst().updates.getLast());
                    fixture.progress.set(new Progress(State.NORMAL, 0.6));
                    fixture.progress.bind(task);
                    return null;
                });
                onFx(() -> {
                    assertEquals(Progress.CLEAR, fixture.backend.sessions.getFirst().updates.getLast());
                    return null;
                });
            } finally {
                task.release.countDown();
                close(fixture);
            }
        }
    }

    @Test
    void rebindingAndManualOverrideIgnoreOldTaskUpdates() throws Exception {
        Fixture fixture = onFx(Fixture::new);
        TestTask first = new TestTask(false);
        TestTask second = new TestTask(false);
        CountDownLatch running = new CountDownLatch(2);
        try {
            onFx(() -> {
                fixture.stage.show();
                first.addEventHandler(WorkerStateEvent.WORKER_STATE_RUNNING, _ -> running.countDown());
                second.addEventHandler(WorkerStateEvent.WORKER_STATE_RUNNING, _ -> running.countDown());
                fixture.progress.bind(first);
                return null;
            });
            Thread.startVirtualThread(first);
            Thread.startVirtualThread(second);
            assertTrue(running.await(5, TimeUnit.SECONDS));
            onFx(() -> {
                fixture.progress.bind(second);
                second.report(1, 4);
                first.cancel();
                return null;
            });
            onFx(() -> {
                assertEquals(new Progress(State.NORMAL, 0.25), fixture.backend.sessions.getFirst().updates.getLast());
                fixture.progress.set(Progress.INDETERMINATE);
                second.report(1, 2);
                second.cancel();
                return null;
            });
            onFx(() -> {
                assertEquals(Progress.INDETERMINATE, fixture.backend.sessions.getFirst().updates.getLast());
                return null;
            });
        } finally {
            first.release.countDown();
            second.release.countDown();
            close(fixture);
        }
    }

    @DisabledOnOs(OS.WINDOWS)
    @Test
    void unsupportedPlatformCanOpenWithoutAnInitializedNativePeer() throws Exception {
        onFx(() -> {
            try (var session = TaskbarProgressBackend.current().open(new Stage())) {
                session.apply(Progress.INDETERMINATE);
                session.apply(new Progress(State.NORMAL, 0.5));
                session.apply(Progress.CLEAR);
            }
            return null;
        });
    }

    private static void close(Fixture fixture) throws Exception {
        onFx(() -> {
            fixture.progress.close();
            fixture.stage.hide();
            return null;
        });
    }

    private static <T> T onFx(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(5, TimeUnit.SECONDS);
    }

    private static final class Fixture {
        final Stage stage = new Stage();
        final RecordingBackend backend = new RecordingBackend();
        final WindowTaskbarProgress progress = new WindowTaskbarProgress(stage, backend);
    }

    private static final class RecordingBackend implements TaskbarProgressBackend {
        final List<RecordingSession> sessions = new ArrayList<>();

        @Override
        public Session open(Stage stage) {
            assertTrue(stage.isShowing());
            RecordingSession session = new RecordingSession();
            sessions.add(session);
            return session;
        }
    }

    private static final class RecordingSession implements TaskbarProgressBackend.Session {
        final List<Progress> updates = new ArrayList<>();
        int closes;

        @Override
        public void apply(Progress progress) {
            updates.add(progress);
        }

        @Override
        public void close() {
            closes++;
        }
    }

    private static final class TestTask extends Task<Void> {
        final CountDownLatch release = new CountDownLatch(1);
        final boolean fails;

        TestTask(boolean fails) {
            this.fails = fails;
        }

        @Override
        protected Void call() throws InterruptedException {
            release.await();
            if (fails) throw new IllegalStateException("test failure");
            return null;
        }

        void report(long work, long total) {
            updateProgress(work, total);
        }
    }
}
