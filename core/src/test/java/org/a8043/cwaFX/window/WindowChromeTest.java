package org.a8043.cwaFX.window;

import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import lombok.Value;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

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
            return null;
        });
    }

    @Test
    void eachShowInstallsAndEachHideDetachesWithoutDuplicatingCallbacks() throws Exception {
        onFx(() -> {
            Fixture fixture = fixture(WindowOptions.nativeTitleBar(TitleBarAppearance.DEFAULT));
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
            Fixture value = fixture(WindowOptions.nativeTitleBar(TitleBarAppearance.DEFAULT));
            value.stage.setOnShown(_ -> Platform.runLater(value.stage::hide));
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
                assertEquals(1, fixture.peer.discards);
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
            } finally {
                fixture.close();
            }
            return null;
        });
    }

    @Test
    void differentWindowsKeepNativeSessionsIndependent() throws Exception {
        onFx(() -> {
            Fixture first = fixture(WindowOptions.nativeTitleBar(TitleBarAppearance.DEFAULT));
            Fixture second = fixture(WindowOptions.nativeTitleBar(TitleBarAppearance.DEFAULT));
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

    private static Fixture fixture(WindowOptions options) {
        Stage stage = new Stage();
        StackPane content = new StackPane();
        stage.setScene(new Scene(content, 600, 400));
        FakeBackend backend = new FakeBackend();
        FakePeer peer = new FakePeer();
        return new Fixture(stage, backend, peer, new WindowChrome(stage, content, options, backend, peer));
    }

    @Value
    private static class Fixture {
        Stage stage;
        FakeBackend backend;
        FakePeer peer;
        WindowChrome chrome;

        void close() {
            chrome.close();
            stage.hide();
        }
    }

    private static class FakePeer implements WindowChrome.Peer {
        int discards;

        @Override public long prepare(Stage stage) { return 1; }

        @Override public void discard(Stage stage) { discards++; }
    }

    private static class FakeBackend implements TitleBarBackend {
        final List<FakeSession> sessions = new ArrayList<>();
        boolean failInstall;

        public TitleBarCapabilities capabilities() {
            return new TitleBarCapabilities(EnumSet.allOf(TitleBarMode.class), EnumSet.allOf(TitleBarCapabilities.Feature.class));
        }

        public Session install(long handle, TitleBarAppearance appearance) {
            assertNotEquals(0, handle);
            if (failInstall) throw new IllegalStateException("install failed");
            FakeSession session = new FakeSession(appearance);
            sessions.add(session);
            return session;
        }
    }

    private static class FakeSession implements TitleBarBackend.Session {
        TitleBarAppearance appearance;
        int closes;
        boolean failApply;

        FakeSession(TitleBarAppearance appearance) {
            this.appearance = appearance;
        }

        public void apply(TitleBarAppearance value) {
            if (failApply) throw new IllegalStateException("apply failed");
            appearance = value;
        }

        public void close() {
            closes++;
        }
    }

    private static <T> T onFx(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }
}
