package org.a8043.cwaFX.window;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.Rectangle;
import javafx.stage.Stage;
import javafx.stage.WindowEvent;
import javafx.util.Duration;
import lombok.Value;
import org.a8043.cwaFX.I18n;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(20)
class WindowChromeTest {
    @BeforeAll
    static void startToolkit() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        try {
            Platform.startup(started::countDown);
            assertTrue(started.await(5, TimeUnit.SECONDS));
        } catch (IllegalStateException alreadyStarted) {
        }
        onFx(() -> {
            Platform.setImplicitExit(false);
            var load = I18n.class.getDeclaredMethod("load", Class.class, Locale.class);
            load.setAccessible(true);
            load.invoke(null, WindowChromeTest.class, Locale.ENGLISH);
            return null;
        });
    }

    @Test
    void eachShowInstallsAndEachHideDetachesWithoutDuplicatingCallbacks() throws Exception {
        onFx(() -> {
            Fixture fixture = fixture(WindowOptions.customTitleBar());
            try {
                for (int i = 0; i < 4; i++) {
                    fixture.chrome.show();
                    fixture.chrome.show();
                    assertEquals(i + 1, fixture.backend.sessions.size());
                    assertTrue(fixture.stage.isShowing());
                    fixture.stage.hide();
                    assertEquals(1, fixture.backend.sessions.get(i).closes);
                }
                fixture.chrome.close();
                fixture.chrome.close();
                assertThrows(IllegalStateException.class, fixture.chrome::show);
            } finally {
                fixture.close();
            }
            return null;
        });
    }

    @Test
    void deferredOnShownHideReleasesNativeResources() throws Exception {
        Fixture fixture = onFx(() -> {
            Fixture value = fixture(WindowOptions.customTitleBar());
            value.stage.setOnShown(event -> Platform.runLater(value.stage::hide));
            value.chrome.show();
            return value;
        });
        try {
            onFx(() -> {
                assertFalse(fixture.stage.isShowing());
                assertEquals(1, fixture.backend.sessions.getFirst().closes);
                fixture.stage.setOnShown(null);
                fixture.chrome.show();
                assertTrue(fixture.stage.isShowing());
                return null;
            });
        } finally {
            onFx(() -> {
                fixture.close();
                return null;
            });
        }
    }

    @Test
    void nativeInstallationFailureDiscardsPreparedPeerAndAllowsRetry() throws Exception {
        onFx(() -> {
            Fixture fixture = fixture(WindowOptions.nativeTitleBar(TitleBarAppearance.DEFAULT));
            try {
                fixture.backend.failInstall = true;
                assertThrows(IllegalStateException.class, fixture.chrome::show);
                assertFalse(fixture.stage.isShowing());
                fixture.backend.failInstall = false;
                fixture.chrome.show();
                assertTrue(fixture.stage.isShowing());
                assertEquals(1, fixture.backend.sessions.size());
            } finally {
                fixture.close();
            }
            return null;
        });
    }

    @Test
    void appearanceFailurePreservesPublicStateAndSuccessfulUpdatesSurviveReopen() throws Exception {
        onFx(() -> {
            Fixture fixture = fixture(WindowOptions.nativeTitleBar(TitleBarAppearance.DEFAULT));
            var dark = new TitleBarAppearance(TitleBarAppearance.Theme.DARK, null, null, null, TitleBarAppearance.Corners.ROUND);
            try {
                fixture.chrome.show();
                fixture.backend.sessions.getFirst().failApply = true;
                assertThrows(IllegalStateException.class, () -> fixture.chrome.setAppearance(dark));
                assertEquals(TitleBarAppearance.DEFAULT, fixture.chrome.appearance());
                fixture.backend.sessions.getFirst().failApply = false;
                fixture.chrome.setAppearance(dark);
                fixture.stage.hide();
                fixture.chrome.show();
                assertEquals(dark, fixture.backend.sessions.getLast().appearance);
                assertNull(fixture.chrome.content());
            } finally {
                fixture.close();
            }
            return null;
        });
    }

    @Test
    void replacementKeepsContentAndReleasesBuiltInBindings() throws Exception {
        onFx(() -> {
            Fixture fixture = fixture(WindowOptions.customTitleBar());
            try {
                WindowTitleBar old = (WindowTitleBar) fixture.chrome.content();
                Label page = new Label("page");
                fixture.content.getChildren().add(page);
                HBox custom = new HBox(new Label("custom"));
                TitleBarRole.set(custom, TitleBarRole.CAPTION);
                fixture.chrome.setContent(custom);
                assertNull(old.getParent());
                assertEquals(List.of(page), fixture.content.getChildren());
                new StackPane(old);
                assertThrows(IllegalArgumentException.class, () -> fixture.chrome.setContent(old));
                assertSame(custom, fixture.chrome.content());
                fixture.chrome.setContent(null);
                assertInstanceOf(WindowTitleBar.class, fixture.chrome.content());
                assertNull(custom.getParent());
            } finally {
                fixture.close();
            }
            return null;
        });
    }

    @Test
    void defaultBarTracksStateCloseCanBeConsumedAndThemesApply() throws Exception {
        onFx(() -> {
            Fixture fixture = fixture(WindowOptions.customTitleBar());
            try {
                fixture.chrome.show();
                for (String stylesheet : List.of(WindowCreator.LIGHT_STYLE, WindowCreator.DARK_STYLE)) {
                    fixture.stage.getScene().getStylesheets().setAll(stylesheet);
                    fixture.stage.getScene().getRoot().applyCss();
                    fixture.stage.getScene().getRoot().layout();
                    assertTrue(fixture.chrome.content().getBoundsInParent().getHeight() >= 36);
                }
                fixture.stage.setTitle("New title");
                Label title = (Label) fixture.chrome.content().lookup(".window-title");
                assertEquals("New title", title.getText());
                assertNull(fixture.chrome.content().lookup(".window-minimize"));
                assertNull(fixture.chrome.content().lookup(".window-maximize"));
                assertNull(fixture.chrome.content().lookup(".window-close"));
                AtomicInteger requests = new AtomicInteger();
                fixture.stage.setOnCloseRequest(event -> {
                    requests.incrementAndGet();
                    event.consume();
                });
                Event.fireEvent(fixture.stage, new WindowEvent(fixture.stage, WindowEvent.WINDOW_CLOSE_REQUEST));
                assertEquals(1, requests.get());
                assertTrue(fixture.stage.isShowing());
                fixture.stage.setOnCloseRequest(null);
                Event.fireEvent(fixture.stage, new WindowEvent(fixture.stage, WindowEvent.WINDOW_CLOSE_REQUEST));
                assertFalse(fixture.stage.isShowing());
                assertEquals(1, fixture.backend.sessions.getFirst().closes);
            } finally {
                fixture.close();
            }
            return null;
        });
    }

    @Test
    void defaultNativeButtonThemeTracksCssBackgroundAndHonorsExplicitAppearance() throws Exception {
        Fixture fixture = onFx(() -> {
            Fixture value = fixture(WindowOptions.customTitleBar());
            value.stage.getScene().getStylesheets().setAll(WindowCreator.LIGHT_STYLE);
            value.chrome.show();
            assertEquals(TitleBarAppearance.Theme.LIGHT, value.backend.sessions.getFirst().appearance.getTheme());
            value.stage.getScene().getStylesheets().setAll(WindowCreator.DARK_STYLE);
            return value;
        });
        try {
            settle();
            onFx(() -> {
                assertEquals(TitleBarAppearance.Theme.DARK, fixture.backend.sessions.getFirst().appearance.getTheme());
                assertEquals(TitleBarAppearance.DEFAULT, fixture.chrome.appearance(), "Keep the requested public appearance");
                fixture.stage.getScene().getStylesheets().setAll(WindowCreator.LIGHT_STYLE);
                return null;
            });
            settle();
            onFx(() -> {
                assertEquals(TitleBarAppearance.Theme.LIGHT, fixture.backend.sessions.getFirst().appearance.getTheme());
                var explicit = new TitleBarAppearance(TitleBarAppearance.Theme.DARK, null, null,
                    javafx.scene.paint.Color.RED, TitleBarAppearance.Corners.ROUND);
                fixture.chrome.setAppearance(explicit);
                assertEquals(explicit, fixture.backend.sessions.getFirst().appearance);
                return null;
            });
            settle();
            onFx(() -> {
                assertEquals(TitleBarAppearance.Theme.DARK, fixture.backend.sessions.getFirst().appearance.getTheme());
                fixture.chrome.setAppearance(TitleBarAppearance.DEFAULT);
                assertEquals(TitleBarAppearance.Theme.LIGHT, fixture.backend.sessions.getFirst().appearance.getTheme());
                fixture.stage.hide();
                fixture.chrome.show();
                assertEquals(TitleBarAppearance.Theme.LIGHT, fixture.backend.sessions.getLast().appearance.getTheme());
                return null;
            });
        } finally {
            onFx(() -> {
                fixture.close();
                return null;
            });
        }
    }

    @Test
    void customCaptionReappliesAppearanceAfterPeerBecomesVisible() throws Exception {
        Fixture fixture = onFx(() -> {
            Fixture value = fixture(WindowOptions.customTitleBar());
            value.chrome.show();
            return value;
        });
        try {
            onFx(() -> {
                assertEquals(1, fixture.backend.sessions.size());
                assertEquals(1, fixture.backend.sessions.getFirst().applies,
                    "The visible peer must receive the effective appearance after showing");
                return null;
            });
        } finally {
            onFx(() -> {
                fixture.close();
                return null;
            });
        }
    }

    @Test
    void nativeButtonContrastUsesFrameBackgroundAndCompositesTransparentColors() throws Exception {
        onFx(() -> {
            Fixture fixture = fixture(WindowOptions.customTitleBar());
            try {
                fixture.stage.getScene().setFill(javafx.scene.paint.Color.WHITE);
                CaptionPane caption = (CaptionPane) fixture.chrome.content().getParent().getParent();
                fixture.chrome.content().setStyle("-fx-background-color: black;");
                caption.setStyle("-fx-background-color: white;");
                fixture.chrome.show();
                assertEquals(TitleBarAppearance.Theme.LIGHT, CaptionPane.buttonTheme(caption.buttonBackground()),
                    "Buttons use the frame background");
                caption.setStyle("-fx-background-color: rgba(0, 0, 0, 0.9);");
                fixture.stage.getScene().getRoot().applyCss();
                assertEquals(TitleBarAppearance.Theme.DARK, CaptionPane.buttonTheme(caption.buttonBackground()));
                caption.setStyle("-fx-background-color: transparent;");
                fixture.stage.getScene().getRoot().applyCss();
                assertEquals(TitleBarAppearance.Theme.LIGHT, CaptionPane.buttonTheme(caption.buttonBackground()));
                caption.setStyle("-fx-background-color: linear-gradient(to right, white, black);");
                fixture.stage.getScene().getRoot().applyCss();
                assertNull(caption.buttonBackground(), "Unresolved gradient background");
            } finally {
                fixture.close();
            }
            return null;
        });
    }

    @Test
    void snapshotsExcludeInteractiveControlsAndHonorRolesClipsAndViewOrder() throws Exception {
        onFx(() -> {
            HBox bar = new HBox();
            bar.setPrefSize(500, 40);
            TitleBarRole.set(bar, TitleBarRole.CAPTION);
            Label caption = new Label("caption");
            TitleBarRole.set(caption, TitleBarRole.CAPTION);
            TextField search = new TextField("search");
            search.setPrefWidth(100);
            Button button = new Button("close");
            TitleBarRole.set(button, TitleBarRole.CLOSE);
            bar.getChildren().addAll(caption, search, button);
            StackPane root = new StackPane(bar);
            Scene scene = new Scene(root, 500, 40);
            root.applyCss();
            root.layout();
            TitleBarGeometry snapshot = TitleBarGeometry.capture(bar, scene, true, false);
            var searchPoint = search.localToScene(5, 5);
            var buttonPoint = button.localToScene(5, 5);
            assertEquals(TitleBarRole.CLIENT, snapshot.hit(searchPoint.getX(), searchPoint.getY(), 500, 40));
            assertEquals(TitleBarRole.CLIENT, snapshot.hit(buttonPoint.getX(), buttonPoint.getY(), 500, 40));
            button.setDisable(true);
            snapshot = TitleBarGeometry.capture(bar, scene, true, false);
            assertEquals(TitleBarRole.CLIENT, snapshot.hit(buttonPoint.getX(), buttonPoint.getY(), 500, 40));
            button.setDisable(false);
            bar.setClip(new Rectangle(10, 40));
            snapshot = TitleBarGeometry.capture(bar, scene, true, false);
            assertEquals(TitleBarRole.CLIENT, snapshot.hit(buttonPoint.getX(), buttonPoint.getY(), 500, 40));
            StackPane overlap = new StackPane();
            Label top = new Label("top"), bottom = new Label("bottom");
            top.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
            bottom.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
            top.setViewOrder(-1);
            TitleBarRole.set(top, TitleBarRole.CLOSE);
            TitleBarRole.set(bottom, TitleBarRole.CAPTION);
            overlap.getChildren().addAll(top, bottom);
            Scene overlapScene = new Scene(overlap, 100, 40);
            overlap.applyCss();
            overlap.layout();
            assertEquals(TitleBarRole.CLIENT, TitleBarGeometry.capture(overlap, overlapScene, true, false).hit(5, 5, 100, 40));
            return null;
        });
    }

    @Test
    void customCaptionDefaultsToDraggingButExplicitClientAndInputsRemainInteractive() throws Exception {
        onFx(() -> {
            Label title = new Label("caption text");
            TextField search = new TextField("search");
            search.setPrefWidth(100);
            Button button = new Button("action");
            HBox interactive = new HBox(new Label("client area"));
            TitleBarRole.set(interactive, TitleBarRole.CLIENT);
            HBox bar = new HBox(title, search, button, interactive);
            bar.setPrefHeight(42);
            Fixture fixture = fixture(WindowOptions.customTitleBar(bar));
            try {
                fixture.chrome.show();
                var geometry = fixture.backend.sessions.getFirst().geometry;
                for (NodeRole expected : List.of(new NodeRole(title, TitleBarRole.CAPTION),
                    new NodeRole(search, TitleBarRole.CLIENT), new NodeRole(button, TitleBarRole.CLIENT),
                    new NodeRole(interactive, TitleBarRole.CLIENT))) {
                    var point = expected.node.localToScene(5, 5);
                    assertEquals(expected.role, geometry.hit(point.getX(), point.getY(),
                        geometry.getWidth(), geometry.getHeight()));
                }
                var blank = bar.localToScene(bar.getWidth() - 10, bar.getHeight() / 2);
                assertEquals(TitleBarRole.CAPTION, geometry.hit(blank.getX(), blank.getY(),
                    geometry.getWidth(), geometry.getHeight()));
                assertNull(TitleBarRole.get(bar), "Do not mutate application role metadata");
            } finally {
                fixture.close();
            }
            return null;
        });
    }

    private record NodeRole(javafx.scene.Node node, TitleBarRole role) {
    }

    @Test
    void nativeButtonMetricsReserveSpaceAndClipOversizedContent() throws Exception {
        onFx(() -> {
            Fixture fixture = fixture(WindowOptions.customTitleBar());
            try {
                fixture.chrome.show();
                CaptionPane caption = (CaptionPane) fixture.chrome.content().getParent().getParent();
                var backend = fixture.backend.sessions.getFirst();
                backend.metrics = new TitleBarMetrics(1200, 800, 924, 0, 1200, 88);
                fixture.chrome.show();
                // Trigger the next layout snapshot synchronously through content replacement.
                HBox custom = new HBox(new Label("oversized"));
                custom.setMinWidth(2000);
                custom.setPrefHeight(12);
                TitleBarRole.set(custom, TitleBarRole.CAPTION);
                fixture.chrome.setContent(custom);
                fixture.stage.getScene().getRoot().layout();
                double expectedWidth = fixture.stage.getScene().getWidth() -
                                       Math.ceil(backend.metrics.reservedWidth(fixture.stage.getScene().getWidth()));
                assertEquals(Math.max(0, expectedWidth), custom.getParent().getLayoutBounds().getWidth(), 1);
                assertNotNull(custom.getParent().getClip());
                assertTrue(caption.getHeight() >= backend.metrics.minimumHeight(fixture.stage.getScene().getHeight()));
                fixture.stage.setWidth(120);
                fixture.chrome.setContent(new HBox());
                assertTrue(caption.getWidth() >= 0);
                fixture.stage.hide();
                fixture.chrome.show();
                assertNotSame(backend, fixture.backend.sessions.getLast());
                assertEquals(TitleBarMetrics.EMPTY, fixture.backend.sessions.getLast().metrics());
            } finally {
                fixture.close();
            }
            return null;
        });
    }

    @Test
    void fullscreenRemovesTitleBarAndRestoresItAfterExit() throws Exception {
        Fixture fixture = onFx(() -> {
            var value = fixture(WindowOptions.customTitleBar());
            value.chrome.show();
            return value;
        });
        try {
            onFx(() -> {
                fixture.stage.setFullScreen(true);
                return null;
            });
            settle();
            onFx(() -> {
                assertFalse(fixture.chrome.content().isManaged());
                assertFalse(fixture.chrome.content().isVisible());
                assertTrue(fixture.backend.sessions.getFirst().geometry.isFullScreen());
                fixture.stage.setFullScreen(false);
                return null;
            });
            settle();
            onFx(() -> {
                assertTrue(fixture.chrome.content().isManaged());
                assertTrue(fixture.chrome.content().isVisible());
                assertFalse(fixture.backend.sessions.getFirst().geometry.isFullScreen());
                return null;
            });
        } finally {
            onFx(() -> {
                fixture.close();
                return null;
            });
        }
    }

    @Test
    void differentWindowsKeepNativeSessionsIndependent() throws Exception {
        onFx(() -> {
            Fixture first = fixture(WindowOptions.customTitleBar());
            Fixture second = fixture(WindowOptions.customTitleBar());
            try {
                first.chrome.show();
                second.chrome.show();
                first.stage.hide();
                assertEquals(1, first.backend.sessions.getFirst().closes);
                assertTrue(second.stage.isShowing());
                assertEquals(0, second.backend.sessions.getFirst().closes);
            } finally {
                first.close();
                second.close();
            }
            return null;
        });
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void realWindowsBackendShowsUpdatesAndReopens() throws Exception {
        Stage stage = onFx(() -> {
            Stage value = new Stage();
            value.setScene(new Scene(new StackPane(), 600, 400));
            return value;
        });
        WindowChrome chrome = onFx(() -> new WindowChrome(stage, (StackPane) stage.getScene().getRoot(), WindowOptions.customTitleBar()));
        try {
            for (int i = 0; i < 3; i++) {
                onFx(() -> {
                    chrome.show();
                    stage.setMaximized(true);
                    return null;
                });
                settle();
                onFx(() -> {
                    assertTrue(stage.isShowing());
                    stage.setMaximized(false);
                    return null;
                });
                settle();
                onFx(() -> {
                    stage.hide();
                    return null;
                });
            }
        } finally {
            onFx(() -> {
                chrome.close();
                stage.hide();
                return null;
            });
        }
    }

    private static Fixture fixture(WindowOptions options) {
        Stage stage = new Stage();
        StackPane content = new StackPane();
        stage.setScene(new Scene(content, 600, 400));
        FakeBackend backend = new FakeBackend();
        return new Fixture(stage, content, backend, new WindowChrome(stage, content, options, backend));
    }

    @Value
    private static class Fixture {
        Stage stage;
        StackPane content;
        FakeBackend backend;
        WindowChrome chrome;

        void close() {
            chrome.close();
            stage.hide();
        }
    }

    private static class FakeBackend implements TitleBarBackend {
        final List<FakeSession> sessions = new ArrayList<>();
        boolean failInstall;

        public TitleBarCapabilities capabilities() {
            return new TitleBarCapabilities(EnumSet.allOf(TitleBarMode.class), EnumSet.allOf(TitleBarCapabilities.Feature.class));
        }

        public Session install(long handle, TitleBarMode mode, FrameAppearance appearance) {
            assertNotEquals(0, handle);
            if (failInstall) throw new IllegalStateException("install failed");
            FakeSession session = new FakeSession(appearance.preferences());
            sessions.add(session);
            return session;
        }
    }

    private static class FakeSession implements TitleBarBackend.Session {
        TitleBarAppearance appearance;
        TitleBarGeometry geometry;
        TitleBarMetrics metrics = TitleBarMetrics.EMPTY;
        int closes;
        int applies;
        boolean failApply;

        FakeSession(TitleBarAppearance appearance) {
            this.appearance = appearance;
        }

        public void apply(TitleBarBackend.FrameAppearance value) {
            if (failApply) throw new IllegalStateException("apply failed");
            applies++;
            appearance = value.preferences();
        }

        public void update(TitleBarGeometry value) {
            geometry = value;
        }

        public TitleBarMetrics metrics() {
            return metrics;
        }

        public void close() {
            closes++;
        }
    }

    private static void settle() throws Exception {
        CompletableFuture<Void> done = new CompletableFuture<>();
        onFx(() -> {
            PauseTransition delay = new PauseTransition(Duration.millis(200));
            delay.setOnFinished(event -> done.complete(null));
            delay.play();
            return null;
        });
        done.get(5, TimeUnit.SECONDS);
    }

    private static <T> T onFx(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }
}
