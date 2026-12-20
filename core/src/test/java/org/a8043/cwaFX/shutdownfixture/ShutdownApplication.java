package org.a8043.cwaFX.shutdownfixture;

import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.scene.Node;
import javafx.scene.layout.Pane;
import org.a8043.cwaFX.AppContext;
import org.a8043.cwaFX.CwaFX;
import org.a8043.cwaFX.CwaPlatform;
import org.a8043.cwaFX.annotations.Settings;
import org.a8043.cwaFX.annotations.bean.Bean;
import org.a8043.cwaFX.container.BeanKey;
import org.a8043.cwaFX.events.DestroyEvent;
import org.a8043.cwaFX.events.NewBeanEvent;
import org.a8043.cwaFX.navigation.PageDefinition;
import org.a8043.cwaFX.navigation.PageRegistry;
import org.a8043.cwaFX.tasks.Tasks;
import org.a8043.cwaFX.window.Window;
import org.a8043.cwaFX.window.WindowCreator;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Runs in a fresh JVM so the JavaFX launcher owns startup and shutdown.
 */
public final class ShutdownApplication {
    public static void main(String[] args) throws Exception {
        CwaFX.start(ShutdownApplication.class, args);
        try {
            verifyShutdown(args[0]);
        } finally {
            Platform.exit();
        }
    }

    private static void verifyShutdown(String exitMode) throws Exception {
        CwaFX app = CwaFX.getInstance();
        AppContext context = app.getContext();
        Options options = context.getBean(Options.class, "");
        options.setValue("persisted before shutdown");
        WindowCreator windows = context.getBean(WindowCreator.class, "WindowCreator");
        Tasks tasks = context.getBean(Tasks.class, "Tasks");
        PageRegistry pages = context.getBean(PageRegistry.class, "PageRegistry");
        Node template = CwaPlatform.runOnFxThread(() -> new Pane());
        Window window = CwaPlatform.runOnFxThread(() -> {
            Window created = windows.create("main", "main", 400, 300);
            created.show();
            return created;
        });
        CountDownLatch taskStarted = new CountDownLatch(1);
        CountDownLatch taskInterrupted = new CountDownLatch(1);
        CountDownLatch releaseTask = new CountDownLatch(1);
        Task<Void> task = new Task<>() {
            @Override
            protected Void call() throws InterruptedException {
                taskStarted.countDown();
                try {
                    releaseTask.await();
                } catch (InterruptedException exception) {
                    taskInterrupted.countDown();
                    throw exception;
                }
                return null;
            }
        };
        tasks.executeTask(task);
        await(taskStarted);
        CountDownLatch secondWorkerStarted = new CountDownLatch(1);
        Task<Void> secondWorker = new Task<>() {
            @Override protected Void call() throws InterruptedException {
                secondWorkerStarted.countDown();
                releaseTask.await();
                return null;
            }
        };
        tasks.executeTask(secondWorker);
        await(secondWorkerStarted);
        Task<Void> queued = new Task<>() {
            @Override protected Void call() {
                return fail("Queued work ran during shutdown");
            }
        };
        tasks.executeTask(queued);

        BeanKey key = new BeanKey(String.class, "replacement");
        context.addBean(key, "committed");
        CountDownLatch callbackEntered = new CountDownLatch(1);
        CountDownLatch releaseCallback = new CountDownLatch(1);
        FutureTask<Void> destroyed = new FutureTask<>(() -> {
            assertTrue(Platform.isFxApplicationThread());
            assertEquals("committed", context.findBeanExact(String.class, "replacement"));
            assertThrows(IllegalStateException.class, () -> context.addBean(new BeanKey(String.class, "late"), "late"));
            assertNull(window.getStage().getScene());
            assertNull(context.findBeanExact(Window.class, "main"));
            assertTrue(tasks.getTasks().isEmpty());
            assertTrue(task.isCancelled());
            assertTrue(secondWorker.isCancelled());
            assertThrows(CancellationException.class, () -> queued.get(1, TimeUnit.SECONDS));
            return null;
        });
        app.addOnEvent(event -> {
            if (event instanceof NewBeanEvent added && added.getKey().equals(key)) {
                context.registerFxmlPage(pages, "provisionalPage", template,
                    () -> new PageDefinition("provisionalPage", template, null));
                callbackEntered.countDown();
                await(releaseCallback);
                context.addBean(new BeanKey(String.class, "late"), "late");
            } else if (event instanceof DestroyEvent) {
                destroyed.run();
            }
        });

        FutureTask<Void> replace = new FutureTask<>(() -> {
            context.addBean(key, "provisional");
            return null;
        });
        Thread.ofVirtual().start(replace);
        try {
            await(callbackEntered);
            assertThrows(IllegalArgumentException.class, () -> pages.get("provisionalPage"));
            CountDownLatch waiting = new CountDownLatch(1);
            FutureTask<String> reader = new FutureTask<>(() -> {
                waiting.countDown();
                return context.findBeanExact(String.class, "replacement");
            });
            Thread.ofVirtual().start(reader);
            await(waiting);
            assertThrows(TimeoutException.class, () -> reader.get(200, TimeUnit.MILLISECONDS));

            if (exitMode.equals("write-failure")) {
                Path settings = app.getConfig().getSettingsBaseDir().toPath();
                Files.createDirectories(settings.resolve("options.json"));
            }
            if (exitMode.equals("last-window")) Platform.runLater(() -> window.getStage().hide());
            else CwaPlatform.exit();

            destroyed.get(10, TimeUnit.SECONDS);
            await(taskInterrupted);
            assertInstanceOf(IllegalStateException.class, assertThrows(ExecutionException.class,
                () -> reader.get(5, TimeUnit.SECONDS)).getCause());
            assertThrows(IllegalArgumentException.class, () -> pages.get("provisionalPage"));
            assertNull(context.findBeanExact(Node.class, "provisionalPage"));

            releaseCallback.countDown();
            assertInstanceOf(IllegalStateException.class, assertThrows(ExecutionException.class,
                () -> replace.get(5, TimeUnit.SECONDS)).getCause());
            assertEquals("committed", context.findBeanExact(String.class, "replacement"));
            assertNull(context.findBeanExact(String.class, "late"));
        } finally {
            releaseTask.countDown();
            releaseCallback.countDown();
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(10, TimeUnit.SECONDS));
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError(exception);
        }
    }

    @Bean
    @Settings("options.json")
    public static class Options {
        private String value = "default";

        public String getValue() {
            return value;
        }

        public void setValue(String value) {
            this.value = value;
        }
    }
}
