package org.a8043.cwaFX.window;

import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.Advapi32Util;
import com.sun.jna.platform.win32.BaseTSD.DWORD_PTR;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.Win32Exception;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.platform.win32.WinDef.LPARAM;
import com.sun.jna.platform.win32.WinDef.LRESULT;
import com.sun.jna.platform.win32.WinDef.UINT_PTR;
import com.sun.jna.platform.win32.WinDef.WPARAM;
import com.sun.jna.platform.win32.WinNT.OSVERSIONINFOEX;
import com.sun.jna.platform.win32.WinReg;
import com.sun.jna.win32.StdCallLibrary;
import com.sun.jna.win32.W32APIOptions;
import javafx.scene.paint.Color;
import lombok.extern.slf4j.Slf4j;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static org.a8043.cwaFX.window.WindowsWindowMessages.*;

/**
 * Windows implementation of system title bar appearance.
 */
@Slf4j
final class WindowsTitleBarBackend implements TitleBarBackend {
    // Keep callbacks reachable for as long as Windows can call their function pointers.
    private static final Map<Long, Binding> LIVE = new ConcurrentHashMap<>();
    private static final int WM_SETTINGCHANGE = 0x1a, WM_THEMECHANGED = 0x31a;
    private static final int DWMWA_USE_IMMERSIVE_DARK_MODE = 20;
    private static final int DWMWA_WINDOW_CORNER_PREFERENCE = 33;
    private static final int DWMWA_BORDER_COLOR = 34;
    private static final int DWMWA_CAPTION_COLOR = 35;
    private static final int DWMWA_TEXT_COLOR = 36;
    private final Dwm dwm;
    private final TitleBarCapabilities capabilities;

    WindowsTitleBarBackend() {
        this(Native.load("dwmapi", Dwm.class));
    }

    WindowsTitleBarBackend(Dwm dwm) {
        this.dwm = dwm;
        Ntdll ntdll = Native.load("ntdll", Ntdll.class, W32APIOptions.DEFAULT_OPTIONS);
        OSVERSIONINFOEX version = new OSVERSIONINFOEX();
        int result = ntdll.RtlGetVersion(version);
        if (result != 0) throw new IllegalStateException("RtlGetVersion failed: " + result);
        capabilities = capabilitiesFor(version.getMajor(), version.getBuildNumber());
    }

    static TitleBarCapabilities capabilitiesFor(int major, int build) {
        Set<TitleBarMode> modes = major >= 10 ? EnumSet.allOf(TitleBarMode.class) : EnumSet.of(TitleBarMode.SYSTEM);
        Set<TitleBarCapabilities.Feature> features = EnumSet.noneOf(TitleBarCapabilities.Feature.class);
        // Only rely on documented DWM attributes; earlier Windows 10 dark-mode IDs are undocumented.
        if (major >= 10 && build >= 22000) features = EnumSet.allOf(TitleBarCapabilities.Feature.class);
        return new TitleBarCapabilities(modes, features);
    }

    @Override
    public TitleBarCapabilities capabilities() {
        return capabilities;
    }

    @Override
    public Session install(long handle, TitleBarAppearance appearance) {
        Binding binding = new Binding(new HWND(new Pointer(handle)));
        if (LIVE.putIfAbsent(handle, binding) != null)
            throw new IllegalStateException("Window already has a native title bar.");
        try {
            binding.install();
            binding.apply(appearance);
            return binding;
        } catch (RuntimeException | Error failure) {
            try {
                binding.close();
            } catch (RuntimeException | Error cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    private final class Binding implements Session {
        private final HWND hwnd;
        private final SubclassProc callback = this::windowProc;
        private volatile boolean closed;
        private boolean installed;
        private volatile TitleBarAppearance appearance = TitleBarAppearance.DEFAULT;
        private volatile RuntimeException nativeFailure;

        Binding(HWND hwnd) {
            this.hwnd = hwnd;
        }

        void install() {
            if (!User32.INSTANCE.IsWindow(hwnd))
                throw new IllegalStateException("JavaFX native window does not exist.");
            if (!Comctl32.INSTANCE.SetWindowSubclass(hwnd, callback, SUBCLASS_ID, new DWORD_PTR(0))) {
                throw new IllegalStateException("SetWindowSubclass failed for the native title bar.");
            }
            installed = true;
        }

        @Override
        public void apply(TitleBarAppearance next) {
            checkActive();
            capabilities.validate(TitleBarMode.NATIVE, next);
            TitleBarAppearance old = appearance;
            try {
                applyAttributes(next);
                appearance = next;
            } catch (RuntimeException failure) {
                try {
                    applyAttributes(old);
                } catch (RuntimeException rollback) {
                    failure.addSuppressed(rollback);
                }
                throw failure;
            }
        }

        private void applyAttributes(TitleBarAppearance value) {
            if (!capabilities.supports(TitleBarCapabilities.Feature.THEME)) return;

            int dark = switch (value.getTheme()) {
                case LIGHT -> 0;
                case DARK -> 1;
                case SYSTEM -> systemDark() ? 1 : 0;
            };
            attribute(DWMWA_USE_IMMERSIVE_DARK_MODE, dark);
            attribute(DWMWA_CAPTION_COLOR, colorRef(value.getCaptionColor()));
            attribute(DWMWA_TEXT_COLOR, colorRef(value.getTextColor()));
            attribute(DWMWA_BORDER_COLOR, colorRef(value.getBorderColor()));
            attribute(DWMWA_WINDOW_CORNER_PREFERENCE, value.getCorners().ordinal());
        }

        private boolean systemDark() {
            // AppsUseLightTheme is the user's app-color preference, not the system taskbar preference.
            try {
                return Advapi32Util.registryGetIntValue(
                    WinReg.HKEY_CURRENT_USER,
                    "Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize", "AppsUseLightTheme") == 0;
            } catch (Win32Exception absentPreference) {
                return false;
            }
        }

        private void attribute(int attribute, int value) {
            try (Memory memory = new Memory(4)) {
                memory.setInt(0, value);
                int hr = dwm.DwmSetWindowAttribute(hwnd, attribute, memory, 4);
                if (hr < 0) throw new IllegalStateException("DwmSetWindowAttribute(" + attribute + ") failed: 0x"
                                                            + Integer.toHexString(hr));
            }
        }

        private void checkActive() {
            if (closed) throw new IllegalStateException("Native title bar has been detached.");
            if (nativeFailure != null)
                throw new IllegalStateException("Native title bar callback failed.", nativeFailure);
        }

        private LRESULT windowProc(HWND window, int message, WPARAM wParam, LPARAM lParam,
                                   UINT_PTR subclassId, DWORD_PTR reference) {
            try {
                if (message == WM_NCDESTROY) {
                    closed = true;
                    Comctl32.INSTANCE.RemoveWindowSubclass(window, callback, subclassId);
                } else if (!closed && (message == WM_SETTINGCHANGE || message == WM_THEMECHANGED)
                    && appearance.getTheme() == TitleBarAppearance.Theme.SYSTEM) {
                    applyAttributes(appearance);
                }
            } catch (Throwable failure) {
                // Never unwind a Java exception through a native WNDPROC stack.
                if (nativeFailure == null) {
                    nativeFailure = new IllegalStateException("Windows title bar message 0x"
                                                              + Integer.toHexString(message) + " failed.", failure);
                    log.error("Native title bar callback failed", nativeFailure);
                }
            }
            try {
                return Comctl32.INSTANCE.DefSubclassProc(window, message, wParam, lParam);
            } catch (Throwable failure) {
                log.error("Could not forward the Windows message", failure);
                return new LRESULT(0);
            } finally {
                if (message == WM_NCDESTROY) LIVE.remove(Pointer.nativeValue(hwnd.getPointer()), this);
            }
        }

        @Override
        public void close() {
            if (closed) return;
            if (installed && User32.INSTANCE.IsWindow(hwnd)
                && !Comctl32.INSTANCE.RemoveWindowSubclass(hwnd, callback, SUBCLASS_ID)) {
                throw new IllegalStateException("RemoveWindowSubclass failed for the native title bar.");
            }
            closed = true;
            LIVE.remove(Pointer.nativeValue(hwnd.getPointer()), this);
        }
    }

    static int colorRef(Color color) {
        return color == null ? -1 : (int) Math.round(color.getRed() * 255)
                                    | (int) Math.round(color.getGreen() * 255) << 8 | (int) Math.round(color.getBlue() * 255) << 16;
    }

    public interface Ntdll extends StdCallLibrary {
        int RtlGetVersion(OSVERSIONINFOEX version);
    }

    public interface Dwm extends StdCallLibrary {
        int DwmSetWindowAttribute(HWND window, int attribute, Pointer value, int size);
    }
}
