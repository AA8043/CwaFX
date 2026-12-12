package org.a8043.cwaFX.window;

import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.win32.StdCallLibrary;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import lombok.Value;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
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

    private static int attribute(HWND window, int id) {
        Dwm dwm = Native.load("dwmapi", Dwm.class);
        try (Memory memory = new Memory(4)) {
            assertEquals(0, dwm.DwmGetWindowAttribute(window, id, memory, 4));
            return memory.getInt(0);
        }
    }

    private static Fixture fixture(WindowOptions options, TitleBarBackend backend) {
        Stage stage = new Stage();
        StackPane content = new StackPane();
        stage.setScene(new Scene(content, 640, 480));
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

    public interface Dwm extends StdCallLibrary {
        int DwmGetWindowAttribute(HWND window, int id, Pointer value, int size);
    }

    // Caption/text colors support DwmSetWindowAttribute, but not DwmGetWindowAttribute.
    // Observe successful writes while still calling the real Windows DWM implementation.
    private static final class RecordingDwm implements WindowsTitleBarBackend.Dwm {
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

        int attribute(HWND window, int id) {
            return attributes.get(Pointer.nativeValue(window.getPointer())).get(id);
        }
    }

    private static <T> T onFx(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }
}
