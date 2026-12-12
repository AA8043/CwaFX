package org.a8043.cwaFX.window;

import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.*;
import com.sun.jna.win32.StdCallLibrary;
import com.sun.jna.win32.W32APIOptions;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.robot.Robot;
import javafx.stage.Stage;
import javafx.util.Duration;
import lombok.Value;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Actual Win32/DWM integration. Requires a Windows desktop; intentionally skipped on other platforms.
 */
@EnabledOnOs(OS.WINDOWS)
@Timeout(20)
class WindowsTitleBarNativeTest {
    @BeforeAll
    static void startToolkit() throws Exception {
        WindowChromeTest.startToolkit();
    }

    @Test
    void nativeColorsAreAppliedAndUpdated() throws Exception {
        assumeTrue(TitleBarBackend.current().capabilities().supports(TitleBarCapabilities.Feature.CAPTION_COLOR));
        RecordingDwm dwm = new RecordingDwm();
        Fixture fixture = onFx(() -> fixture(WindowOptions.nativeTitleBar(new TitleBarAppearance(
                TitleBarAppearance.Theme.DARK, Color.rgb(17, 34, 51), Color.WHITE, null, TitleBarAppearance.Corners.ROUND)),
            new WindowsTitleBarBackend(dwm)));
        try {
            onFx(() -> {
                assertEquals(0x332211, dwm.attribute(fixture.hwnd, 35));
                assertEquals(0xffffff, dwm.attribute(fixture.hwnd, 36));
                assertEquals(1, attribute(fixture.hwnd, 20));
                assertEquals(2, attribute(fixture.hwnd, 33));
                fixture.chrome.setAppearance(new TitleBarAppearance(TitleBarAppearance.Theme.LIGHT,
                    Color.rgb(34, 51, 68), Color.BLACK, null, TitleBarAppearance.Corners.SQUARE));
                assertEquals(0x443322, dwm.attribute(fixture.hwnd, 35));
                assertEquals(0, dwm.attribute(fixture.hwnd, 36));
                assertEquals(0, attribute(fixture.hwnd, 20));
                assertEquals(1, attribute(fixture.hwnd, 33));
                fixture.chrome.setAppearance(TitleBarAppearance.DEFAULT);
                assertEquals(-1, dwm.attribute(fixture.hwnd, 35));
                assertEquals(-1, dwm.attribute(fixture.hwnd, 36));
                assertEquals(0, attribute(fixture.hwnd, 33));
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
    void customCaptionContentRemainsVisibleUnderTheNativeFrame() throws Exception {
        Region marker = onFx(() -> {
            Region value = new Region();
            value.setMinSize(120, 36);
            value.setPrefSize(120, 36);
            value.setMaxSize(120, 36);
            value.setStyle("-fx-background-color: #e020c0;");
            return value;
        });
        Fixture fixture = onFx(() -> {
            HBox bar = new HBox(marker, new TextField("search"));
            bar.setStyle("-fx-background-color: #40a0d0;");
            Fixture value = fixture(WindowOptions.customTitleBar(bar));
            value.stage.getScene().getStylesheets().setAll(WindowCreator.LIGHT_STYLE);
            value.stage.setAlwaysOnTop(true);
            value.stage.toFront();
            return value;
        });
        try {
            settle();
            onFx(() -> {
                assertMarkerVisible(marker);
                fixture.stage.setMaximized(true);
                return null;
            });
            settle();
            onFx(() -> {
                assertMarkerVisible(marker);
                fixture.stage.setMaximized(false);
                return null;
            });
            settle();
            onFx(() -> {
                assertMarkerVisible(marker);
                fixture.stage.getScene().getStylesheets().setAll(WindowCreator.DARK_STYLE);
                fixture.stage.hide();
                fixture.chrome.show();
                return null;
            });
            settle();
            onFx(() -> {
                assertMarkerVisible(marker);
                fixture.stage.setFullScreenExitHint("");
                fixture.stage.setFullScreen(true);
                return null;
            });
            settle();
            onFx(() -> {
                fixture.stage.setFullScreen(false);
                return null;
            });
            settle();
            onFx(() -> {
                assertMarkerVisible(marker);
                return null;
            });
        } finally {
            onFx(() -> {
                fixture.close();
                return null;
            });
        }
    }

    private static void assertMarkerVisible(Region marker) {
        Robot robot = new Robot();
        for (double y : new double[]{8, 18, 28}) {
            var screen = marker.localToScreen(60, y);
            Color actual = robot.getPixelColor(screen);
            assertEquals(0xe0 / 255.0, actual.getRed(), 0.03, "Caption red at " + screen + ": " + actual);
            assertEquals(0x20 / 255.0, actual.getGreen(), 0.03, "Caption green at " + screen + ": " + actual);
            assertEquals(0xc0 / 255.0, actual.getBlue(), 0.03, "Caption blue at " + screen + ": " + actual);
        }
    }

    @Test
    void hitTestsAndNativeCloseRequestUseActualWindowProcedure() throws Exception {
        Fixture fixture = onFx(() -> {
            Fixture value = fixture(WindowOptions.customTitleBar());
            TextField search = new TextField();
            ((WindowTitleBar) value.chrome.content()).getContent().getChildren().add(search);
            return value;
        });
        AtomicInteger closeRequests = new AtomicInteger();
        try {
            settle();
            onFx(() -> {
                assertNull(fixture.chrome.content().lookup(".window-maximize"));
                assertNull(fixture.chrome.content().lookup(".window-close"));
                RECT buttons = captionButtons(fixture);
                // DWM reports the actual cluster in window coordinates, not JavaFX node bounds.
                int buttonWidth = (buttons.right - buttons.left) / 3;
                assertEquals(8, hitWindow(fixture, buttons.left + buttonWidth / 2, (buttons.top + buttons.bottom) / 2));
                assertEquals(9, hitWindow(fixture, buttons.left + buttonWidth * 3 / 2, (buttons.top + buttons.bottom) / 2));
                assertEquals(20, hitWindow(fixture, buttons.right - buttonWidth / 2, (buttons.top + buttons.bottom) / 2));
                CaptionPane caption = (CaptionPane) fixture.chrome.content().getParent().getParent();
                RECT client = new RECT();
                assertTrue(User32.INSTANCE.GetClientRect(fixture.hwnd, client));
                assertTrue(caption.getHeight() >= (buttons.bottom - buttons.top) *
                                                  fixture.stage.getScene().getHeight() / client.bottom);
                assertEquals(1, hit(fixture, fixture.chrome.content().lookup(".text-field")));
                fixture.stage.setOnCloseRequest(event -> {
                    closeRequests.incrementAndGet();
                    event.consume();
                });
                User32.INSTANCE.PostMessage(fixture.hwnd, 0x112, new WPARAM(0xf060), new LPARAM(0));
                return null;
            });
            settle();
            onFx(() -> {
                assertEquals(1, closeRequests.get());
                assertTrue(fixture.stage.isShowing());
                fixture.stage.setOnCloseRequest(null);
                User32.INSTANCE.PostMessage(fixture.hwnd, 0x112, new WPARAM(0xf060), new LPARAM(0));
                return null;
            });
            settle();
            onFx(() -> {
                assertFalse(fixture.stage.isShowing());
                return null;
            });
        } finally {
            onFx(() -> {
                fixture.close();
                return null;
            });
        }
    }

    private static RECT captionButtons(Fixture fixture) {
        RECT rect = new RECT();
        Dwm dwm = Native.load("dwmapi", Dwm.class);
        assertEquals(0, dwm.DwmGetWindowAttribute(fixture.hwnd, 5, rect.getPointer(), rect.size()));
        rect.read();
        assertTrue(rect.right > rect.left);
        return rect;
    }

    @Test
    void unmarkedCustomCaptionSupportsNativeDoubleClickAndKeepsControlsInteractive() throws Exception {
        Fixture fixture = onFx(() -> {
            TextField search = new TextField("search");
            search.setPrefWidth(120);
            HBox bar = new HBox(search);
            bar.setPrefHeight(42);
            return fixture(WindowOptions.customTitleBar(bar));
        });
        try {
            settle();
            onFx(() -> {
                assertEquals(1, hit(fixture, fixture.chrome.content().lookup(".text-field")));
                assertEquals(2, captionHit(fixture));
                doubleClickCaption(fixture);
                return null;
            });
            settle();
            onFx(() -> {
                assertTrue(fixture.stage.isMaximized());
                doubleClickCaption(fixture);
                return null;
            });
            settle();
            onFx(() -> {
                assertFalse(fixture.stage.isMaximized());
                fixture.stage.setResizable(false);
                return null;
            });
            settle();
            onFx(() -> {
                doubleClickCaption(fixture);
                return null;
            });
            settle();
            onFx(() -> {
                assertFalse(fixture.stage.isMaximized());
                return null;
            });
        } finally {
            onFx(() -> {
                fixture.close();
                return null;
            });
        }
    }

    private static POINT captionPoint(Fixture fixture) {
        Node bar = fixture.chrome.content();
        var point = bar.localToScene(Math.max(0, bar.getLayoutBounds().getWidth() - 12),
            bar.getLayoutBounds().getHeight() / 2);
        RECT client = new RECT();
        assertTrue(User32.INSTANCE.GetClientRect(fixture.hwnd, client));
        POINT screen = new POINT((int) Math.round(point.getX() * client.right / fixture.stage.getScene().getWidth()),
            (int) Math.round(point.getY() * client.bottom / fixture.stage.getScene().getHeight()));
        assertTrue(Native.load("user32", U32.class, W32APIOptions.DEFAULT_OPTIONS).ClientToScreen(fixture.hwnd, screen));
        return screen;
    }

    private static LPARAM packed(POINT point) {
        return new LPARAM((point.x & 0xffffL) | (point.y & 0xffffL) << 16);
    }

    private static int captionHit(Fixture fixture) {
        return User32.INSTANCE.SendMessage(fixture.hwnd, 0x84, new WPARAM(0), packed(captionPoint(fixture))).intValue();
    }

    private static void doubleClickCaption(Fixture fixture) {
        User32.INSTANCE.SendMessage(fixture.hwnd, 0xa3, new WPARAM(captionHit(fixture)), packed(captionPoint(fixture)));
    }

    @Test
    void captionPressDispatchesWindowsMoveCommand() throws Exception {
        RecordingDwm dwm = new RecordingDwm();
        Fixture fixture = onFx(() -> fixture(WindowOptions.customTitleBar(new HBox()), new WindowsTitleBarBackend(dwm)));
        ScheduledExecutorService release = Executors.newSingleThreadScheduledExecutor();
        try {
            settle();
            onFx(() -> {
                assertEquals(2, captionHit(fixture));
                // Posting a caption press must reach DefWindowProc and generate SC_MOVE | HTCAPTION.
                // This verifies native routing without injecting global mouse input into the user's desktop.
                release.schedule(() -> {
                    User32.INSTANCE.PostMessage(fixture.hwnd, 0x100, new WPARAM(0x1b), new LPARAM(0));
                    User32.INSTANCE.PostMessage(fixture.hwnd, 0x202, new WPARAM(0), new LPARAM(0));
                }, 300, TimeUnit.MILLISECONDS);
                User32.INSTANCE.PostMessage(fixture.hwnd, 0xa1, new WPARAM(2), packed(captionPoint(fixture)));
                return null;
            });
            assertTrue(dwm.moveRequested.await(3, TimeUnit.SECONDS), "Caption dragging must use the Windows move command");
        } finally {
            release.shutdown();
            assertTrue(release.awaitTermination(2, TimeUnit.SECONDS));
            onFx(() -> {
                fixture.close();
                return null;
            });
        }
    }

    @Test
    void builtInCaptionSupportsNativeDoubleClick() throws Exception {
        Fixture fixture = onFx(() -> fixture(WindowOptions.customTitleBar()));
        try {
            settle();
            onFx(() -> {
                assertEquals(2, captionHit(fixture));
                doubleClickCaption(fixture);
                return null;
            });
            settle();
            onFx(() -> {
                assertTrue(fixture.stage.isMaximized());
                doubleClickCaption(fixture);
                return null;
            });
            settle();
            onFx(() -> {
                assertFalse(fixture.stage.isMaximized());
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
    void customCaptionButtonsUseDocumentedLightAndDarkThemes() throws Exception {
        assumeTrue(TitleBarBackend.current().capabilities().supports(TitleBarCapabilities.Feature.THEME));
        Fixture fixture = onFx(() -> fixture(WindowOptions.customTitleBar().withAppearance(new TitleBarAppearance(
            TitleBarAppearance.Theme.DARK, null, null, null, TitleBarAppearance.Corners.SYSTEM))));
        try {
            onFx(() -> {
                assertEquals(1, attribute(fixture.hwnd, 20));
                fixture.chrome.setAppearance(new TitleBarAppearance(TitleBarAppearance.Theme.LIGHT,
                    null, null, null, TitleBarAppearance.Corners.SYSTEM));
                assertEquals(0, attribute(fixture.hwnd, 20));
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
    void defaultCustomButtonsFollowCssContrastInActualDwm() throws Exception {
        assumeTrue(TitleBarBackend.current().capabilities().supports(TitleBarCapabilities.Feature.THEME));
        RecordingDwm dwm = new RecordingDwm();
        Fixture fixture = onFx(() -> {
            Fixture value = fixture(WindowOptions.customTitleBar(), new WindowsTitleBarBackend(dwm), WindowCreator.LIGHT_STYLE);
            value.stage.setAlwaysOnTop(true);
            value.stage.toFront();
            value.stage.requestFocus();
            new Robot().mouseMove(value.stage.getX() + 100, value.stage.getY() + 100);
            return value;
        });
        try {
            settle();
            onFx(() -> {
                assertEquals(0, attribute(fixture.hwnd, 20), "Light background requires dark native glyphs");
                assertEquals(0xfaf7f5, dwm.attribute(fixture.hwnd, 35));
                assertEquals(0x000000, dwm.attribute(fixture.hwnd, 36));
                assertButtonContrast(fixture, false);
                fixture.stage.getScene().getStylesheets().setAll(WindowCreator.DARK_STYLE);
                return null;
            });
            settle();
            onFx(() -> {
                assertEquals(1, attribute(fixture.hwnd, 20), "Dark background requires light native glyphs");
                assertEquals(0x2b2420, dwm.attribute(fixture.hwnd, 35));
                assertEquals(0xffffff, dwm.attribute(fixture.hwnd, 36));
                assertButtonContrast(fixture, true);
                fixture.stage.getScene().getStylesheets().setAll(WindowCreator.LIGHT_STYLE);
                fixture.stage.setMaximized(true);
                return null;
            });
            settle();
            Fixture reopened = onFx(() -> {
                assertButtonContrast(fixture, false);
                assertEquals(0, attribute(fixture.hwnd, 20));
                assertEquals(0xfaf7f5, dwm.attribute(fixture.hwnd, 35));
                assertEquals(0x000000, dwm.attribute(fixture.hwnd, 36));
                assertEquals(TitleBarAppearance.DEFAULT, fixture.chrome.appearance());
                fixture.stage.hide();
                assertEquals(-1, dwm.attribute(fixture.hwnd, 35), "Detach must restore native caption defaults");
                assertEquals(-1, dwm.attribute(fixture.hwnd, 36));
                fixture.chrome.show();
                HWND handle = new HWND(new Pointer(new JavaFxWindowPeer().prepare(fixture.stage)));
                assertEquals(0xfaf7f5, dwm.attribute(handle, 35));
                assertEquals(0x000000, dwm.attribute(handle, 36));
                return new Fixture(fixture.stage, fixture.chrome, handle);
            });
            settle();
            onFx(() -> {
                assertButtonContrast(reopened, false);
                return null;
            });
        } finally {
            onFx(() -> {
                fixture.close();
                return null;
            });
        }
    }

    private static void assertButtonContrast(Fixture fixture, boolean lightGlyphs) {
        RECT buttons = captionButtons(fixture);
        RECT window = new RECT(), client = new RECT();
        assertTrue(User32.INSTANCE.GetWindowRect(fixture.hwnd, window));
        assertTrue(User32.INSTANCE.GetClientRect(fixture.hwnd, client));
        POINT origin = new POINT(0, 0);
        U32 user = Native.load("user32", U32.class, W32APIOptions.DEFAULT_OPTIONS);
        assertTrue(user.ClientToScreen(fixture.hwnd, origin));
        Scene scene = fixture.stage.getScene();
        var screen = scene.getRoot().localToScreen(0, 0);
        double scaleX = scene.getWidth() / client.right;
        double scaleY = scene.getHeight() / client.bottom;
        double x = screen.getX() + (window.left + buttons.left - origin.x) * scaleX;
        double y = screen.getY() + (window.top + buttons.top - origin.y) * scaleY;
        double width = (buttons.right - buttons.left) * scaleX / 3;
        double height = (buttons.bottom - buttons.top) * scaleY;
        Robot robot = new Robot();
        for (int button = 0; button < 3; button++) {
            // Scan around the center to include thin and antialiased glyph strokes.
            var image = robot.getScreenCapture(null, x + (button + 0.2) * width, y + height * 0.2,
                width * 0.6, height * 0.6, false);
            var pixels = image.getPixelReader();
            double[] luminances = new double[(int) image.getWidth() * (int) image.getHeight()];
            int index = 0;
            for (int row = 0; row < image.getHeight(); row++) {
                for (int col = 0; col < image.getWidth(); col++) {
                    Color color = pixels.getColor(col, row);
                    luminances[index++] = 0.2126 * linear(color.getRed()) + 0.7152 * linear(color.getGreen())
                                          + 0.0722 * linear(color.getBlue());
                }
            }
            Arrays.sort(luminances);
            double background = luminances[luminances.length / 2];
            double contrast = lightGlyphs
                ? (luminances[luminances.length - 4] + 0.05) / (background + 0.05)
                : (background + 0.05) / (luminances[3] + 0.05);
            // Allow the native inactive color and antialiasing used at fractional DPI scales.
            assertTrue(contrast >= 2.5, "Caption button " + (button + 1) + " has contrast ratio " + contrast);
        }
    }

    private static double linear(double value) {
        return value <= 0.04045 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
    }

    @Test
    void nativeButtonsSurviveMaximizeResizePolicyAndFullscreen() throws Exception {
        Fixture fixture = onFx(() -> fixture(WindowOptions.customTitleBar()));
        try {
            onFx(() -> {
                fixture.stage.setMaximized(true);
                return null;
            });
            settle();
            onFx(() -> {
                RECT buttons = captionButtons(fixture);
                assertEquals(20, hitWindow(fixture, buttons.right - (buttons.right - buttons.left) / 6,
                    (buttons.top + buttons.bottom) / 2));
                fixture.stage.setMaximized(false);
                fixture.stage.setResizable(false);
                return null;
            });
            settle();
            onFx(() -> {
                assertTrue(fixture.stage.isShowing());
                RECT buttons = captionButtons(fixture);
                assertEquals(20, hitWindow(fixture, buttons.right - (buttons.right - buttons.left) / 6,
                    (buttons.top + buttons.bottom) / 2));
                fixture.stage.setResizable(true);
                fixture.stage.setFullScreenExitHint("");
                fixture.stage.setFullScreen(true);
                return null;
            });
            settle();
            onFx(() -> {
                assertFalse(fixture.chrome.content().getParent().getParent().isManaged());
                fixture.stage.setFullScreen(false);
                return null;
            });
            settle();
            onFx(() -> {
                RECT buttons = captionButtons(fixture);
                assertTrue(fixture.chrome.content().getParent().getParent().isManaged());
                assertEquals(9, hitWindow(fixture, (buttons.left + buttons.right) / 2,
                    (buttons.top + buttons.bottom) / 2));
                return null;
            });
        } finally {
            onFx(() -> {
                fixture.close();
                return null;
            });
        }
    }

    private static int hitWindow(Fixture fixture, int x, int y) {
        RECT window = new RECT();
        assertTrue(User32.INSTANCE.GetWindowRect(fixture.hwnd, window));
        long packed = ((window.left + x) & 0xffffL) | ((window.top + y) & 0xffffL) << 16;
        return User32.INSTANCE.SendMessage(fixture.hwnd, 0x84, new WPARAM(0), new LPARAM(packed)).intValue();
    }

    private static int hit(Fixture fixture, Node node) {
        assertNotNull(node);
        Bounds bounds = node.localToScene(node.getBoundsInLocal());
        RECT client = new RECT();
        assertTrue(User32.INSTANCE.GetClientRect(fixture.hwnd, client));
        POINT point = new POINT(
            (int) Math.round((bounds.getMinX() + bounds.getWidth() / 2) * client.right / fixture.stage.getScene().getWidth()),
            (int) Math.round((bounds.getMinY() + bounds.getHeight() / 2) * client.bottom / fixture.stage.getScene().getHeight()));
        U32 user = Native.load("user32", U32.class, W32APIOptions.DEFAULT_OPTIONS);
        assertTrue(user.ClientToScreen(fixture.hwnd, point));
        long packed = (point.x & 0xffffL) | (point.y & 0xffffL) << 16;
        return User32.INSTANCE.SendMessage(fixture.hwnd, 0x84, new WPARAM(0), new LPARAM(packed)).intValue();
    }

    private static int attribute(HWND window, int id) {
        Dwm dwm = Native.load("dwmapi", Dwm.class);
        try (Memory memory = new Memory(4)) {
            assertEquals(0, dwm.DwmGetWindowAttribute(window, id, memory, 4));
            return memory.getInt(0);
        }
    }

    private static Fixture fixture(WindowOptions options) {
        return fixture(options, TitleBarBackend.current());
    }

    private static Fixture fixture(WindowOptions options, TitleBarBackend backend, String... stylesheets) {
        Stage stage = new Stage();
        StackPane content = new StackPane();
        stage.setScene(new Scene(content, 640, 480));
        stage.getScene().getStylesheets().setAll(stylesheets);
        WindowChrome chrome = new WindowChrome(stage, content, options, backend);
        chrome.show();
        HWND hwnd = new HWND(new Pointer(new JavaFxWindowPeer().prepare(stage)));
        return new Fixture(stage, chrome, hwnd);
    }

    @Value
    private static class Fixture {
        Stage stage;
        WindowChrome chrome;
        HWND hwnd;

        void close() {
            chrome.close();
            stage.hide();
        }
    }

    public interface U32 extends StdCallLibrary {
        boolean ClientToScreen(HWND window, POINT point);
    }


    public interface Dwm extends StdCallLibrary {
        int DwmGetWindowAttribute(HWND window, int id, Pointer value, int size);
    }

    // Caption/text colors support DwmSetWindowAttribute, but not DwmGetWindowAttribute.
    // Observe successful writes while still calling the real Windows DWM implementation.
    private static final class RecordingDwm implements WindowsTitleBarBackend.Dwm {
        private final CountDownLatch moveRequested = new CountDownLatch(1);
        private final WindowsTitleBarBackend.Dwm nativeDwm = Native.load("dwmapi", WindowsTitleBarBackend.Dwm.class);
        private final Map<Long, Map<Integer, Integer>> attributes = new HashMap<>();

        @Override
        public int DwmSetWindowAttribute(HWND window, int id, Pointer value, int size) {
            int result = nativeDwm.DwmSetWindowAttribute(window, id, value, size);
            if (result >= 0)
                attributes.computeIfAbsent(Pointer.nativeValue(window.getPointer()), key -> new HashMap<>())
                    .put(id, value.getInt(0));
            return result;
        }

        @Override
        public int DwmGetWindowAttribute(HWND window, int id, Pointer value, int size) {
            return nativeDwm.DwmGetWindowAttribute(window, id, value, size);
        }

        @Override
        public int DwmExtendFrameIntoClientArea(HWND window, WindowsTitleBarBackend.MARGINS margins) {
            return nativeDwm.DwmExtendFrameIntoClientArea(window, margins);
        }

        @Override
        public boolean DwmDefWindowProc(HWND window, int message, WPARAM wParam, LPARAM lParam, Pointer result) {
            if (message == 0x112 && wParam.intValue() == 0xf012) moveRequested.countDown();
            return nativeDwm.DwmDefWindowProc(window, message, wParam, lParam, result);
        }

        int attribute(HWND window, int id) {
            return attributes.get(Pointer.nativeValue(window.getPointer())).get(id);
        }
    }

    private static void settle() throws Exception {
        CompletableFuture<Void> done = new CompletableFuture<>();
        onFx(() -> {
            PauseTransition delay = new PauseTransition(Duration.millis(250));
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
