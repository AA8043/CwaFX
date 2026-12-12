package org.a8043.cwaFX.window;

import com.sun.jna.CallbackReference;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.Advapi32Util;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.Win32Exception;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.platform.win32.WinDef.LPARAM;
import com.sun.jna.platform.win32.WinDef.LRESULT;
import com.sun.jna.platform.win32.WinDef.WPARAM;
import com.sun.jna.platform.win32.WinNT.OSVERSIONINFOEX;
import com.sun.jna.platform.win32.WinReg;
import com.sun.jna.platform.win32.WinUser.WindowProc;
import com.sun.jna.win32.StdCallLibrary;
import com.sun.jna.win32.W32APIOptions;
import javafx.scene.paint.Color;
import lombok.extern.slf4j.Slf4j;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Windows implementation of system title bar appearance.
 */
@Slf4j
final class WindowsTitleBarBackend implements TitleBarBackend {
    // Keep callbacks reachable for as long as Windows can call their function pointers.
    private static final Map<Long, Binding> LIVE = new ConcurrentHashMap<>();
    private static final int GWLP_WNDPROC = -4;
    private static final int WM_NCDESTROY = 0x82;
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
        private final WindowProc callback = this::windowProc;
        private final Pointer callbackPointer = CallbackReference.getFunctionPointer(callback);
        private volatile Pointer previous;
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
            previous = getProc(); // Publish before replacement: callbacks may start immediately.
            if (previous == null) throw new IllegalStateException("Native window has no window procedure.");
            setProc(callbackPointer);
            installed = true;
        }

        private Pointer getProc() {
            return Native.POINTER_SIZE == 8
                ? User32.INSTANCE.GetWindowLongPtr(hwnd, GWLP_WNDPROC).toPointer()
                : Pointer.createConstant(Integer.toUnsignedLong(User32.INSTANCE.GetWindowLong(hwnd, GWLP_WNDPROC)));
        }

        private void setProc(Pointer proc) {
            Native.setLastError(0);
            long replaced = Native.POINTER_SIZE == 8
                ? Pointer.nativeValue(User32.INSTANCE.SetWindowLongPtr(hwnd, GWLP_WNDPROC, proc))
                : Integer.toUnsignedLong(User32.INSTANCE.SetWindowLong(hwnd, GWLP_WNDPROC, (int) Pointer.nativeValue(proc)));
            int error = Native.getLastError();
            // LastError is only meaningful on a zero return; JNA's lazy symbol lookup may also set it.
            if (replaced == 0 && error != 0) {
                throw new IllegalStateException("Setting the Windows window procedure failed: " + error);
            }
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

        private LRESULT windowProc(HWND window, int message, WPARAM wParam, LPARAM lParam) {
            try {
                if (message == WM_NCDESTROY) {
                    LRESULT result = forward(message, wParam, lParam);
                    closed = true;
                    LIVE.remove(Pointer.nativeValue(hwnd.getPointer()), this);
                    return result;
                }
                if (closed) return forward(message, wParam, lParam);
                if ((message == WM_SETTINGCHANGE || message == WM_THEMECHANGED)
                    && appearance.getTheme() == TitleBarAppearance.Theme.SYSTEM)
                    applyAttributes(appearance);
                return forward(message, wParam, lParam);
            } catch (Throwable failure) {
                // Never unwind a Java exception through a native WNDPROC stack.
                if (nativeFailure == null) {
                    nativeFailure = new IllegalStateException("Windows title bar message 0x"
                                                              + Integer.toHexString(message) + " failed.", failure);
                    log.error("Native title bar callback failed", nativeFailure);
                }
                try {
                    return forward(message, wParam, lParam);
                } catch (Throwable forwardingFailure) {
                    log.error("Could not forward the Windows message", forwardingFailure);
                    return new LRESULT(0);
                }
            }
        }

        private LRESULT forward(int message, WPARAM wParam, LPARAM lParam) {
            Pointer proc = previous;
            return proc == null ? User32.INSTANCE.DefWindowProc(hwnd, message, wParam, lParam)
                : User32.INSTANCE.CallWindowProc(proc, hwnd, message, wParam, lParam);
        }

        @Override
        public void close() {
            if (closed) return;
            // If another library subclassed afterwards, fail rather than overwrite its procedure.
            if (installed && User32.INSTANCE.IsWindow(hwnd)) {
                if (!callbackPointer.equals(getProc())) {
                    throw new IllegalStateException("Another library replaced the native window procedure; cannot safely detach.");
                }
                setProc(previous);
                installed = false;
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
