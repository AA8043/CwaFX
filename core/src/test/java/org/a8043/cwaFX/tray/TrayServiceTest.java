package org.a8043.cwaFX.tray;

import javafx.application.Platform;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;
import org.a8043.cwaFX.CwaFX;
import org.a8043.cwaFX.events.DestroyEvent;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.awt.AWTException;
import java.awt.EventQueue;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(25)
class TrayServiceTest {
    @BeforeAll
    static void startToolkit() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyStarted) {
            onFx(() -> {
                Platform.setImplicitExit(false);
                return null;
            });
        }
    }

    @Test
    void updatesIconTooltipAndMenuAndDeliversCallbacksOnFx() throws Exception {
        FakeBackend backend = new FakeBackend();
        TrayService tray = service(backend);
        var ready = onFx(tray::enable);
        assertTrue(ready.toCompletableFuture().get(5, TimeUnit.SECONDS));
        assertSame(ready, onFx(tray::enable));
        var original = backend.takeSettings();
        assertEquals(32, original.icon().getWidth());
        assertNull(original.tooltip());
        assertTrue(original.items().isEmpty());

        BlockingQueue<String> actions = new LinkedBlockingQueue<>();
        onFx(() -> {
            tray.setOnClick(() -> actions.add("click:" + Platform.isFxApplicationThread()));
            WritableImage icon = new WritableImage(2, 3);
            icon.getPixelWriter().setColor(0, 0, Color.RED);
            tray.setIcon(icon);
            tray.setTooltip("Working");
            tray.setMenuItems(List.of(new TrayMenuItem("Action", () ->
                actions.add("menu:" + Platform.isFxApplicationThread()))));
            return null;
        });
        var image = backend.takeSettings();
        assertEquals(2, image.icon().getWidth());
        assertEquals(0xFFFF0000, image.icon().getRGB(0, 0));
        assertEquals("Working", backend.takeSettings().tooltip());
        var menu = backend.takeSettings();
        assertEquals(List.of("Action"), menu.items().stream().map(TrayMenuItem::label).toList());
        EventQueue.invokeAndWait(() -> {
            backend.click.run();
            backend.menuAction.accept(menu.items().getFirst().action());
        });
        assertEquals("click:true", actions.poll(5, TimeUnit.SECONDS));
        assertEquals("menu:true", actions.poll(5, TimeUnit.SECONDS));

        onFx(() -> {
            tray.setIcon(null);
            tray.setTooltip(null);
            tray.setMenuItems(List.of());
            tray.setOnClick(null);
            return null;
        });
        assertSame(original.icon(), backend.takeSettings().icon());
        assertNull(backend.takeSettings().tooltip());
        assertTrue(backend.takeSettings().items().isEmpty());
        EventQueue.invokeAndWait(backend.click);
        onFx(() -> {
            tray.disable();
            return null;
        });
        assertTrue(actions.isEmpty());
        assertTrue(backend.removed.await(5, TimeUnit.SECONDS));
    }

    @Test
    void handlesUnsupportedTrayAndAllowsRetryAfterFailureOrLoss() throws Exception {
        FakeBackend backend = new FakeBackend();
        backend.unsupported = true;
        TrayService tray = service(backend);
        assertFalse(onFx(tray::enable).toCompletableFuture().get(5, TimeUnit.SECONDS));
        assertFalse(onFx(tray::isActive));
        backend.unsupported = false;
        backend.fail = true;
        assertFalse(onFx(tray::enable).toCompletableFuture().get(5, TimeUnit.SECONDS));
        backend.fail = false;
        assertTrue(onFx(tray::enable).toCompletableFuture().get(5, TimeUnit.SECONDS));

        CountDownLatch inactive = new CountDownLatch(1);
        onFx(() -> {
            tray.activeProperty().addListener((_, _, active) -> {
                if (!active) inactive.countDown();
            });
            return null;
        });
        EventQueue.invokeAndWait(backend.lost);
        assertTrue(inactive.await(5, TimeUnit.SECONDS));
        assertTrue(backend.removed.await(5, TimeUnit.SECONDS));
        assertTrue(onFx(tray::enable).toCompletableFuture().get(5, TimeUnit.SECONDS));
        onFx(() -> {
            tray.disable();
            return null;
        });
    }

    @Test
    void cancellingInFlightRegistrationRemovesIconAndIgnoresOldEvents() throws Exception {
        FakeBackend backend = new FakeBackend();
        CountDownLatch allowOpen = new CountDownLatch(1);
        backend.allowOpen = allowOpen;
        TrayService tray = service(backend);
        var ready = onFx(tray::enable);
        try {
            backend.takeSettings();
            BlockingQueue<Boolean> actions = new LinkedBlockingQueue<>();
            assertSame(ready, onFx(tray::enable));
            onFx(() -> {
                tray.setOnClick(() -> actions.add(true));
                tray.disable();
                return null;
            });
            assertFalse(ready.toCompletableFuture().get(5, TimeUnit.SECONDS));
            allowOpen.countDown();
            assertTrue(backend.removed.await(5, TimeUnit.SECONDS));
            Runnable oldClick = backend.click;
            Runnable oldLoss = backend.lost;
            assertTrue(onFx(tray::enable).toCompletableFuture().get(5, TimeUnit.SECONDS));
            EventQueue.invokeAndWait(() -> {
                oldClick.run();
                oldLoss.run();
            });
            assertTrue(onFx(tray::isActive));
            assertTrue(actions.isEmpty());
        } finally {
            allowOpen.countDown();
            onFx(() -> {
                tray.disable();
                return null;
            });
        }
    }

    @Test
    void removesRegistrationOnDestroy() throws Exception {
        FakeBackend backend = new FakeBackend();
        CwaFX app = new CwaFX(TrayServiceTest.class, new String[0]);
        TrayService tray = onFx(() -> new TrayService(app, backend));
        assertTrue(onFx(tray::enable).toCompletableFuture().get(5, TimeUnit.SECONDS));
        onFx(() -> {
            app.notifyEvent(new DestroyEvent());
            assertFalse(tray.isActive());
            assertThrows(IllegalStateException.class, tray::enable);
            return null;
        });
        assertTrue(backend.removed.await(5, TimeUnit.SECONDS));
    }

    private static TrayService service(FakeBackend backend) throws Exception {
        return onFx(() -> new TrayService(new CwaFX(TrayServiceTest.class, new String[0]), backend));
    }

    private static <T> T onFx(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(5, TimeUnit.SECONDS);
    }

    private static final class FakeBackend implements TrayBackend {
        private final BlockingQueue<Settings> settings = new LinkedBlockingQueue<>();
        private final CountDownLatch removed = new CountDownLatch(1);
        private volatile CountDownLatch allowOpen = new CountDownLatch(0);
        private volatile boolean unsupported;
        private volatile boolean fail;
        private volatile Runnable click;
        private volatile Runnable lost;
        private volatile Consumer<Runnable> menuAction;

        @Override
        public Registration open(Settings initial, Runnable click, Consumer<Runnable> menuAction, Runnable lost)
            throws AWTException {
            assertTrue(EventQueue.isDispatchThread());
            if (unsupported) return null;
            if (fail) throw new AWTException("Simulated failure");
            this.click = click;
            this.menuAction = menuAction;
            this.lost = lost;
            settings.add(initial);
            try {
                assertTrue(allowOpen.await(5, TimeUnit.SECONDS));
            } catch (InterruptedException failure) {
                Thread.currentThread().interrupt();
                throw new AssertionError(failure);
            }
            return new Registration() {
                @Override
                public void update(Settings next) {
                    assertTrue(EventQueue.isDispatchThread());
                    settings.add(next);
                }

                @Override
                public void close() {
                    assertTrue(EventQueue.isDispatchThread());
                    removed.countDown();
                }
            };
        }

        private Settings takeSettings() throws InterruptedException {
            Settings next = settings.poll(5, TimeUnit.SECONDS);
            assertNotNull(next);
            return next;
        }
    }
}
