package org.a8043.cwaFX.window;

import animatefx.animation.AnimationFX;
import cn.hutool.json.JSONObject;
import javafx.animation.Animation;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.AnchorPane;
import javafx.scene.layout.Region;
import javafx.util.Duration;
import org.a8043.cwaFX.AppConfig;
import org.a8043.cwaFX.CwaFX;
import org.a8043.cwaFX.container.BeanKey;
import org.a8043.cwaFX.events.DestroyEvent;
import org.a8043.cwaFX.events.KeyPressEvent;
import org.a8043.cwaFX.events.NewBeanEvent;
import org.a8043.cwaFX.i18n.I18n;
import org.a8043.cwaFX.keymapping.KeyMapping;
import org.a8043.cwaFX.keymapping.KeyMappings;
import org.a8043.cwaFX.navigation.PageDefinition;
import org.a8043.cwaFX.navigation.PageRegistry;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(20)
class WindowLifecycleTest {
    @TempDir Path directory;

    @BeforeAll
    static void startToolkit() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        try {
            Platform.startup(started::countDown);
            assertTrue(started.await(5, TimeUnit.SECONDS));
        } catch (IllegalStateException alreadyStarted) { }
        onFx(() -> {
            Platform.setImplicitExit(false);
            var load = I18n.class.getDeclaredMethod("load", Class.class, Locale.class);
            load.setAccessible(true);
            load.invoke(null, WindowLifecycleTest.class, Locale.ENGLISH);
            return null;
        });
    }

    @Test
    void repeatedModalCloseDetachesAllRecenterListenersAndCallsBackOnce() throws Exception {
        onFx(() -> {
            Fixture fixture = fixture();
            Window window = fixture.create("main");
            try {
                for (int index = 0; index < 20; index++) {
                    ModalController<Label> controller = window.showModal("Details", new Label("Content"));
                    Region modal = (Region) controller.getModalPane().getChildren().getFirst();
                    modal.resize(100, 80);
                    window.getPane().resize(500, 400);
                    Double left = AnchorPane.getLeftAnchor(modal);
                    Double top = AnchorPane.getTopAnchor(modal);
                    AtomicInteger callbacks = new AtomicInteger();
                    controller.setOnClose(callbacks::incrementAndGet);
                    controller.close();
                    controller.finishClose();
                    controller.finishClose();
                    controller.close();
                    window.getPane().resize(700, 600);
                    modal.resize(200, 160);
                    assertEquals(left, AnchorPane.getLeftAnchor(modal));
                    assertEquals(top, AnchorPane.getTopAnchor(modal));
                    assertFalse(window.getPane().getChildren().contains(controller.getModalPane()));
                    assertTrue(((Set<?>) field(window, "modals")).isEmpty());
                    assertEquals(1, callbacks.get());
                }
            } finally { window.dispose(); }
            return null;
        });
    }

    @Test
    void realCloseAnimationFinishesAndCancelsQueuedOpen() throws Exception {
        CompletableFuture<Void> closed = new CompletableFuture<>();
        ModalController<?> controller = onFx(() -> {
            Fixture fixture = fixture();
            Window window = fixture.create("main");
            var modal = window.showModal("Details", new Label("Content"));
            modal.setOnClose(() -> {
                window.dispose();
                closed.complete(null);
            });
            modal.close();
            return modal;
        });
        closed.get(5, TimeUnit.SECONDS);
        onFx(() -> {
            assertNull(controller.getModalPane().getParent());
            assertNull(field(controller, "animation"));
            return null;
        });
    }

    @Test
    void hideAndStageClosePreserveWindowUntilExplicitDisposal() throws Exception {
        Window window = onFx(() -> {
            Fixture fixture = fixture();
            Window result = fixture.create("main");
            Label content = new Label("Keep me");
            fixture.pages.register("page", content, null);
            result.navigate("page", null);
            result.show();
            result.getStage().hide();
            assertFalse(result.isDisposed());
            result.show();
            result.getStage().close();
            assertSame(result, fixture.app.getContext().findBeanExact(Window.class, "main"));
            result.show();
            assertSame(content, result.getPane().getChildren().getFirst());
            return result;
        });
        assertThrows(IllegalStateException.class, window::dispose);
        onFx(() -> { window.dispose(); return null; });
    }

    @Test
    void taskbarProgressRejectsInvalidValuesAndRequiresAnActiveFxWindow() throws Exception {
        Window window = onFx(() -> {
            Window result = fixture().create("taskbar");
            result.setTaskbarProgress(0);
            result.setTaskbarProgress(1);
            for (double invalid : new double[]{-0.01, 1.01, Double.NaN, Double.POSITIVE_INFINITY}) {
                assertThrows(IllegalArgumentException.class, () -> result.setTaskbarProgress(invalid));
            }
            assertThrows(NullPointerException.class, () -> result.bindTaskbarProgress(null));
            return result;
        });
        assertThrows(IllegalStateException.class, window::setTaskbarProgressIndeterminate);
        onFx(() -> {
            window.clearTaskbarProgress();
            window.dispose();
            assertThrows(IllegalStateException.class, window::clearTaskbarProgress);
            return null;
        });
    }

    @Test
    void disposeClearsRegistrationsListenersTimersAndPagesDespiteCallbackFailure() throws Exception {
        onFx(() -> {
            Fixture fixture = fixture();
            AtomicInteger keys = new AtomicInteger();
            fixture.app.addOnEvent(event -> { if (event instanceof KeyPressEvent) keys.incrementAndGet(); });
            fixture.keys.add(new KeyMapping("test", KeyCombination.valueOf("Ctrl+K"), null));
            AtomicInteger pages = new AtomicInteger();
            fixture.pages.registerFactory("page", () -> new PageDefinition("page", new Label("Page"), null,
                pages::incrementAndGet));
            Window window = fixture.create("main");
            window.navigate("page", null);
            Scene scene = window.getStage().getScene();
            scene.getRoot().fireEvent(keyEvent());
            assertEquals(1, keys.get());
            ModalController<?> modal = window.showModal("Details", new Label("Content"));
            AtomicInteger modalCloses = new AtomicInteger();
            modal.setOnClose(() -> { modalCloses.incrementAndGet(); throw new IllegalArgumentException("callback"); });
            NotificationController notice = window.showNotification("info", "Title", "Content");
            PauseTransition timer = (PauseTransition) field(notice, "timer");
            AtomicInteger noticeCloses = new AtomicInteger();
            notice.setOnClose(noticeCloses::incrementAndGet);
            fixture.app.getContext().markBeanInitialized(window);
            assertSame(window, fixture.app.getContext().getWindows().get("main"));
            assertThrows(UnsupportedOperationException.class, fixture.app.getContext().getWindows()::clear);
            assertThrows(IllegalStateException.class, window::dispose);
            window.dispose();
            assertEquals(1, pages.get());
            assertEquals(1, modalCloses.get());
            assertEquals(1, noticeCloses.get());
            assertEquals(Animation.Status.STOPPED, timer.getStatus());
            assertNull(timer.getOnFinished());
            assertNull(field(notice, "animation"));
            assertNull(field(modal, "animation"));
            assertTrue(((Set<?>) field(window, "modals")).isEmpty());
            assertTrue(((Set<?>) field(window, "notifications")).isEmpty());
            assertNull(window.getStage().getScene());
            assertTrue(window.getPane().getChildren().isEmpty());
            assertTrue(fixture.creator.getWindows().isEmpty());
            assertTrue(fixture.app.getContext().getWindows().isEmpty());
            assertNull(fixture.app.getContext().findBeanExact(Window.class, "main"));
            assertFalse(fixture.app.getContext().getInitializedBeans().contains(window));
            double width = window.getStatus().getWidth();
            window.getStage().setWidth(width + 100);
            assertEquals(width, window.getStatus().getWidth());
            scene.getRoot().fireEvent(keyEvent());
            assertEquals(1, keys.get());
            assertThrows(IllegalStateException.class, window::show);
            assertThrows(IllegalStateException.class, () -> window.navigate("page", null));
            assertThrows(IllegalStateException.class, () -> window.showModal("Details", new Label()));
            assertThrows(IllegalStateException.class, () -> window.showNotification("info", "Title", "Content"));
            return null;
        });
    }

    @Test
    void disposingOldWindowDoesNotUnregisterReplacement() throws Exception {
        onFx(() -> {
            Fixture fixture = fixture();
            Window old = fixture.create("main");
            assertNotNull(fixture.creator.getStatusJson().getJSONObject("main"), fixture.creator.getStatusJson().toString());
            Window replacement = fixture.create("main");
            old.dispose();
            assertSame(replacement, fixture.app.getContext().findBeanExact(Window.class, "main"));
            assertEquals(List.of(replacement), fixture.creator.getWindows());
            replacement.dispose();
            Window reopened = fixture.create("main");
            assertEquals(replacement.getStatus().getWidth(), reopened.getStage().getWidth());
            reopened.dispose();
            return null;
        });
    }

    @Test
    void failedBeanRegistrationReleasesWindowAndKeepsPreviousInstance() throws Exception {
        onFx(() -> {
            Fixture fixture = fixture();
            Window previous = fixture.create("main");
            fixture.app.addOnEvent(event -> {
                if (event instanceof NewBeanEvent added
                    && added.getObject() instanceof Window) {
                    throw new IllegalStateException("Registration failed");
                }
            });
            assertThrows(IllegalStateException.class, () -> fixture.create("main"));
            assertEquals(List.of(previous), fixture.creator.getWindows());
            assertSame(previous, fixture.app.getContext().findBeanExact(Window.class, "main"));
            previous.dispose();
            return null;
        });
    }

    @Test
    void shutdownDisposesOtherWindowsAndPersistsStatusAfterFailure() throws Exception {
        onFx(() -> {
            Fixture fixture = fixture();
            Window first = fixture.create("first");
            Window second = fixture.create("second");
            AssertionError sharedFailure = new AssertionError("callback");
            first.showModal("Details", new Label()).setOnClose(() -> { throw sharedFailure; });
            second.showModal("Details", new Label()).setOnClose(() -> { throw sharedFailure; });
            first.getStage().setWidth(777);
            double expectedWidth = first.getStatus().getWidth();
            assertSame(sharedFailure, assertThrows(AssertionError.class,
                () -> fixture.app.notifyEvent(new DestroyEvent())));
            assertTrue(first.isDisposed());
            assertTrue(second.isDisposed());
            assertTrue(fixture.creator.getWindows().isEmpty());
            var saved = new JSONObject(Files.readString(directory.resolve("windowStatus.json")));
            assertNotNull(saved.getJSONObject("first"), saved.toString());
            assertEquals(expectedWidth, saved.getJSONObject("first").getDouble("width"));
            fixture.app.notifyEvent(new DestroyEvent());
            assertThrows(IllegalStateException.class, () -> fixture.create("late"));
            return null;
        });
    }

    @Test
    void disposingDuringOpenAndNotificationExitStopsAnimations() throws Exception {
        Fixture fixture = onFx(this::fixture);
        Window window = onFx(() -> fixture.create("main"));
        ModalController<?> modal = onFx(() -> window.showModal("Details", new Label()));
        CompletableFuture<Void> done = new CompletableFuture<>();
        onFx(() -> {
            Animation opening = (Animation) field(modal, "animation");
            assertNotNull(opening);
            NotificationController notice = window.showNotification("info", "Title", "Content");
            notice.close();
            var exit = (AnimationFX) field(notice, "animation");
            window.dispose();
            assertEquals(Animation.Status.STOPPED, opening.getStatus());
            assertEquals(Animation.Status.STOPPED, exit.getTimeline().getStatus());
            PauseTransition delay = new PauseTransition(Duration.millis(300));
            delay.setOnFinished(_ -> done.complete(null));
            delay.play();
            return null;
        });
        done.get(5, TimeUnit.SECONDS);
        onFx(() -> { assertTrue(window.getPane().getChildren().isEmpty()); return null; });
    }

    @Test
    void restoresOldJsonWithCorrectedGeometryAndPersistsIt() throws Exception {
        Files.writeString(directory.resolve("windowStatus.json"), """
            {"main":{"width":100000,"height":100000,"x":100000,"y":100000,"maximized":true},
             "other":{"width":500,"height":400,"x":100,"y":100,"maximized":false}}
            """);
        onFx(() -> {
            Fixture fixture = fixture();
            WindowStatus expected = WindowCreator.correctPlacement(
                new WindowStatus(100000, 100000, 100000, 100000, true), 500, 400);
            Window window = fixture.create("main");
            assertEquals(expected, window.getStatus());
            assertTrue(window.getStage().isMaximized());
            fixture.app.notifyEvent(new DestroyEvent());
            var saved = new JSONObject(Files.readString(directory.resolve("windowStatus.json")));
            assertEquals(expected, saved.getJSONObject("main").toBean(WindowStatus.class));
            assertEquals(100, saved.getJSONObject("other").getInt("x"));
            return null;
        });
    }

    @Test
    void resetImmediatelyCentersLiveWindowsAndRemovesUnusedSavedEntries() throws Exception {
        onFx(() -> {
            Fixture fixture = fixture();
            Window first = fixture.create("main");
            Window second = fixture.creator.create("main", "modal.info", 600, 450);
            try {
                first.getStage().setX(100000);
                first.getStage().setWidth(700);
                first.getStage().setMaximized(true);
                first.getStage().setIconified(true);
                fixture.creator.getStatusJson().set("unused", new WindowStatus(200, 150, 0, 0, true));
                fixture.creator.resetWindowPlacement("unused");
                fixture.creator.resetWindowPlacement("unused");
                assertFalse(fixture.creator.getStatusJson().containsKey("unused"));
                fixture.creator.resetWindowPlacement("main");
                assertEquals(WindowCreator.correctPlacement(null, 500, 400), first.getStatus());
                assertEquals(WindowCreator.correctPlacement(null, 600, 450), second.getStatus());
                assertFalse(first.getStage().isMaximized());
                assertFalse(first.getStage().isIconified());
                assertEquals(first.getStatus().getX(), first.getStage().getX());
                assertEquals(first.getStatus().getY(), first.getStage().getY());
                fixture.creator.resetWindowPlacement("main");
                assertEquals(second.getStatus(), fixture.creator.getStatusJson()
                    .getJSONObject("main").toBean(WindowStatus.class));
                fixture.app.notifyEvent(new DestroyEvent());
                var saved = new JSONObject(Files.readString(directory.resolve("windowStatus.json")));
                assertFalse(saved.containsKey("unused"));
                assertEquals(second.getStatus(), saved.getJSONObject("main").toBean(WindowStatus.class));
            } finally {
                first.dispose();
                second.dispose();
            }
            assertThrows(IllegalStateException.class, () -> fixture.creator.resetWindowPlacement("main"));
            return null;
        });
    }

    @Test
    void clearingClosedWindowPlacementUsesOriginalDefaultsOnRecreation() throws Exception {
        onFx(() -> {
            Fixture fixture = fixture();
            Window window = fixture.create("main");
            window.getStage().setWidth(700);
            window.dispose();
            fixture.creator.resetWindowPlacement("main");
            Window reopened = fixture.create("main");
            try {
                assertEquals(WindowCreator.correctPlacement(null, 500, 400), reopened.getStatus());
                assertThrows(IllegalArgumentException.class,
                    () -> fixture.creator.create("bad", "modal.info", 0, 100));
            } finally { reopened.dispose(); }
            return null;
        });
    }

    @Test
    void resetRequiresFxThread() throws Exception {
        Fixture fixture = onFx(this::fixture);
        assertThrows(IllegalStateException.class, () -> fixture.creator.resetWindowPlacement("main"));
    }

    @Test
    void maximizedAndIconifiedGeometryDoesNotReplaceNormalPlacement() throws Exception {
        onFx(() -> {
            Fixture fixture = fixture();
            Window window = fixture.create("main");
            try {
                WindowStatus normal = WindowCreator.correctPlacement(null, 500, 400);
                window.getStage().setMaximized(true);
                window.getStage().setWidth(1200);
                window.getStage().setHeight(800);
                window.getStage().setX(-10);
                window.getStage().setY(-10);
                normal.setMaximized(true);
                assertEquals(normal, window.getStatus());
                window.getStage().setMaximized(false);
                window.getStage().setIconified(true);
                window.getStage().setWidth(300);
                window.getStage().setX(-32000);
                normal.setMaximized(false);
                assertEquals(normal, window.getStatus());
                window.getStage().setIconified(false);
                window.getStage().setWidth(550);
                assertEquals(550, window.getStatus().getWidth());
            } finally { window.dispose(); }
            return null;
        });
    }

    @Test
    void nativeMaximizeRestoreAndResetKeepNormalBounds() throws Exception {
        Fixture fixture = onFx(this::fixture);
        Window window = onFx(() -> {
            Window result = fixture.create("main");
            result.show();
            return result;
        });
        try {
            settleNativeWindow();
            WindowStatus normal = onFx(() -> {
                WindowStatus status = window.getStatus();
                return new WindowStatus(status.getWidth(), status.getHeight(), status.getX(), status.getY(), false);
            });
            onFx(() -> { window.getStage().setMaximized(true); return null; });
            settleNativeWindow();
            onFx(() -> {
                normal.setMaximized(true);
                assertEquals(normal, window.getStatus());
                assertTrue(window.getStage().getWidth() >= normal.getWidth());
                window.getStage().setMaximized(false);
                return null;
            });
            settleNativeWindow();
            onFx(() -> {
                normal.setMaximized(false);
                assertEquals(normal, window.getStatus());
                window.getStage().setMaximized(true);
                return null;
            });
            settleNativeWindow();
            onFx(() -> { fixture.creator.resetWindowPlacement("main"); return null; });
            settleNativeWindow();
            onFx(() -> {
                WindowStatus expected = WindowCreator.correctPlacement(null, 500, 400);
                assertEquals(expected, window.getStatus());
                assertEquals(expected.getWidth(), window.getStage().getWidth());
                assertEquals(expected.getHeight(), window.getStage().getHeight());
                assertEquals(expected.getX(), window.getStage().getX());
                assertEquals(expected.getY(), window.getStage().getY());
                assertFalse(window.getStage().isMaximized());
                return null;
            });
        } finally { onFx(() -> { window.dispose(); return null; }); }
    }

    @Test
    void defaultCreationUsesSystemTitleBarAndUnsupportedNativeModeDoesNotRegister() throws Exception {
        onFx(() -> {
            Fixture fixture = fixture();
            Window normal = fixture.create("normal");
            try {
                assertEquals(TitleBarMode.SYSTEM, normal.getTitleBarMode());
                assertSame(normal.getPane(), normal.getStage().getScene().getRoot());
                if (!fixture.creator.getTitleBarCapabilities().supports(TitleBarMode.NATIVE)) {
                    assertThrows(UnsupportedOperationException.class, () -> fixture.creator.create(
                        "unsupported", "modal.info", 500, 400, WindowOptions.nativeTitleBar(TitleBarAppearance.DEFAULT)));
                    assertEquals(List.of(normal), fixture.creator.getWindows());
                }
            } finally {
                normal.dispose();
            }
            return null;
        });
    }

    private static void settleNativeWindow() throws Exception {
        CompletableFuture<Void> settled = new CompletableFuture<>();
        onFx(() -> {
            PauseTransition delay = new PauseTransition(Duration.millis(250));
            delay.setOnFinished(_ -> settled.complete(null));
            delay.play();
            return null;
        });
        settled.get(5, TimeUnit.SECONDS);
    }

    private Fixture fixture() throws Exception {
        CwaFX app = new CwaFX(WindowLifecycleTest.class, new String[0]);
        var settings = AppConfig.class.getDeclaredField("settingsBaseDir");
        settings.setAccessible(true);
        settings.set(app.getConfig(), directory.toFile());
        PageRegistry pages = new PageRegistry();
        KeyMappings keys = new KeyMappings(app);
        app.getContext().addBean(new BeanKey(PageRegistry.class, "PageRegistry"), pages);
        app.getContext().addBean(new BeanKey(KeyMappings.class, "KeyMappings"), keys);
        return new Fixture(app, new WindowCreator(app.getContext()), pages, keys);
    }

    private record Fixture(CwaFX app, WindowCreator creator, PageRegistry pages, KeyMappings keys) {
        Window create(String name) { return creator.create(name, "modal.info", 500, 400); }
    }

    private static KeyEvent keyEvent() {
        return new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.K, false, true, false, false);
    }

    private static Object field(Object object, String name) throws Exception {
        var field = object.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(object);
    }

    private static <T> T onFx(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }
}
