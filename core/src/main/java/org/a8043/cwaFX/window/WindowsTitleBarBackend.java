package org.a8043.cwaFX.window;

import com.sun.jna.*;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.*;
import com.sun.jna.platform.win32.WinNT.OSVERSIONINFOEX;
import com.sun.jna.platform.win32.WinUser.MONITORINFO;
import com.sun.jna.platform.win32.WinUser.WindowProc;
import com.sun.jna.win32.StdCallLibrary;
import com.sun.jna.win32.W32APIOptions;
import javafx.scene.paint.Color;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Windows-only implementation. All scene state arrives as immutable snapshots.
 */
final class WindowsTitleBarBackend implements TitleBarBackend {
    private static final Logger LOG = LoggerFactory.getLogger(WindowsTitleBarBackend.class);
    // Keep callbacks reachable for as long as Windows can call their function pointers.
    private static final Map<Long, Binding> LIVE = new ConcurrentHashMap<>();
    private static final int GWLP_WNDPROC = -4;
    private static final int WM_NCCALCSIZE = 0x83, WM_NCHITTEST = 0x84, WM_NCDESTROY = 0x82;
    private static final int WM_GETMINMAXINFO = 0x24;
    private static final int WM_SETTINGCHANGE = 0x1a, WM_THEMECHANGED = 0x31a;
    private static final int WM_DWMCOMPOSITIONCHANGED = 0x31e;
    private static final int DWMWA_NCRENDERING_POLICY = 2;
    private static final int DWMNCRP_USEWINDOWSTYLE = 0;
    private static final int DWMNCRP_ENABLED = 2;
    private static final int DWMWA_USE_IMMERSIVE_DARK_MODE = 20;
    private static final int DWMWA_WINDOW_CORNER_PREFERENCE = 33;
    private static final int DWMWA_BORDER_COLOR = 34;
    private static final int DWMWA_CAPTION_COLOR = 35;
    private static final int DWMWA_TEXT_COLOR = 36;
    private static final int RDW_INVALIDATE = 0x0001;
    private static final int RDW_UPDATENOW = 0x0100;
    private static final int RDW_FRAME = 0x0400;
    private final U32 user = Native.load("user32", U32.class, W32APIOptions.DEFAULT_OPTIONS);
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
    public Session install(long handle, TitleBarMode mode, FrameAppearance appearance) {
        capabilities.validate(mode, appearance.preferences());
        Binding binding = new Binding(new HWND(new Pointer(handle)), mode);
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
        private final TitleBarMode mode;
        private final WindowProc callback = this::windowProc;
        private final Pointer callbackPointer = CallbackReference.getFunctionPointer(callback);
        private volatile Pointer previous;
        private volatile boolean closed;
        private boolean installed;
        private volatile TitleBarGeometry geometry = TitleBarGeometry.EMPTY;
        private volatile FrameAppearance appearance = new FrameAppearance(TitleBarAppearance.DEFAULT, null);
        private int extendedTop = -1;
        private volatile RuntimeException nativeFailure;

        Binding(HWND hwnd, TitleBarMode mode) {
            this.hwnd = hwnd;
            this.mode = mode;
        }

        void install() {
            if (!user.IsWindow(hwnd)) throw new IllegalStateException("JavaFX native window does not exist.");
            previous = getProc(); // Publish before replacement: callbacks may start immediately.
            if (previous == null) throw new IllegalStateException("Native window has no window procedure.");
            setProc(callbackPointer);
            installed = true;
            if (mode == TitleBarMode.CUSTOM) {
                attribute(DWMWA_NCRENDERING_POLICY, DWMNCRP_ENABLED);
                extendFrame(metric(4) + frameY());
                frameChanged();
            }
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
        public void apply(FrameAppearance next) {
            checkActive();
            capabilities.validate(mode, next.preferences());
            FrameAppearance old = appearance;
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

        private void applyAttributes(FrameAppearance frame) {
            TitleBarAppearance value = frame.preferences();
            if (mode == TitleBarMode.CUSTOM) {
                // JavaFX may recreate the frame while showing or changing window state.
                // Keep DWM's non-client renderer enabled so its caption buttons remain painted.
                attribute(DWMWA_NCRENDERING_POLICY, DWMNCRP_ENABLED);
            }
            if (capabilities.supports(TitleBarCapabilities.Feature.THEME)) {
                int dark = switch (value.getTheme()) {
                    case LIGHT -> 0;
                    case DARK -> 1;
                    case SYSTEM -> systemDark() ? 1 : 0;
                };
                attribute(DWMWA_USE_IMMERSIVE_DARK_MODE, dark);
                if (mode == TitleBarMode.NATIVE) {
                    attribute(DWMWA_CAPTION_COLOR, colorRef(value.getCaptionColor()));
                    attribute(DWMWA_TEXT_COLOR, colorRef(value.getTextColor()));
                } else if (mode == TitleBarMode.CUSTOM) {
                    // DWM supplies the background under the exposed button cluster.
                    Color background = frame.buttonBackground();
                    if (CaptionPane.buttonTheme(background) != (dark == 1 ? TitleBarAppearance.Theme.DARK : TitleBarAppearance.Theme.LIGHT))
                        background = dark == 1 ? Color.BLACK : Color.WHITE;
                    attribute(DWMWA_CAPTION_COLOR, colorRef(background));
                    attribute(DWMWA_TEXT_COLOR, dark == 1 ? 0xffffff : 0x000000);
                }
                attribute(DWMWA_BORDER_COLOR, colorRef(value.getBorderColor()));
                attribute(DWMWA_WINDOW_CORNER_PREFERENCE, value.getCorners().ordinal());
                if (mode == TitleBarMode.CUSTOM) {
                    // Ask Windows to repaint cached non-client visuals immediately after changing contrast.
                    if (!user.RedrawWindow(hwnd, null, null, RDW_INVALIDATE | RDW_UPDATENOW | RDW_FRAME)) {
                        throw new IllegalStateException("Refreshing caption contrast failed: " + Native.getLastError());
                    }
                }
            }
        }

        private boolean systemDark() {
            // AppsUseLightTheme is the user's app-color preference, not the system taskbar preference.
            try {
                return com.sun.jna.platform.win32.Advapi32Util.registryGetIntValue(
                    com.sun.jna.platform.win32.WinReg.HKEY_CURRENT_USER,
                    "Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize", "AppsUseLightTheme") == 0;
            } catch (com.sun.jna.platform.win32.Win32Exception absentPreference) {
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

        @Override
        public void update(TitleBarGeometry next) {
            checkActive();
            boolean frameChange = geometry.isFullScreen() != next.isFullScreen();
            geometry = next;
            if (mode == TitleBarMode.CUSTOM) {
                // DWM paints the native caption buttons over the extended top frame.
                int top = next.isFullScreen() ? 0 : metric(4) + frameY();
                extendFrame(top);
                if (frameChange) frameChanged();
            }
        }

        private void extendFrame(int top) {
            if (extendedTop == top) return;
            MARGINS margins = new MARGINS();
            margins.top = top;
            int hr = dwm.DwmExtendFrameIntoClientArea(hwnd, margins);
            if (hr < 0)
                throw new IllegalStateException("DwmExtendFrameIntoClientArea failed: 0x" + Integer.toHexString(hr));
            extendedTop = top;
        }

        @Override
        public TitleBarMetrics metrics() {
            checkActive();
            if (mode != TitleBarMode.CUSTOM || geometry.isFullScreen()) return TitleBarMetrics.EMPTY;
            RECT client = new RECT(), window = new RECT();
            if (!User32.INSTANCE.GetClientRect(hwnd, client) || !User32.INSTANCE.GetWindowRect(hwnd, window)) {
                throw new IllegalStateException("Reading native caption geometry failed: " + Native.getLastError());
            }
            if (client.right <= 0 || client.bottom <= 0) return TitleBarMetrics.EMPTY;
            POINT origin = new POINT(window.left, window.top);
            if (!user.ScreenToClient(hwnd, origin))
                throw new IllegalStateException("Mapping native caption geometry failed.");
            try (Memory bounds = new Memory(16)) {
                bounds.clear();
                // DWMWA_CAPTION_BUTTON_BOUNDS is in window coordinates and valid after showing.
                int hr = dwm.DwmGetWindowAttribute(hwnd, 5, bounds, 16);
                if (hr >= 0 && bounds.getInt(8) > bounds.getInt(0) && bounds.getInt(12) > bounds.getInt(4)) {
                    return new TitleBarMetrics(client.right, client.bottom,
                        bounds.getInt(0) + origin.x, bounds.getInt(4) + origin.y,
                        bounds.getInt(8) + origin.x, bounds.getInt(12) + origin.y,
                        user.IsZoomed(hwnd) ? frameY() : 0);
                }
            }
            // DWM documents undefined bounds for hidden/minimized windows. Reserve space until shown.
            // Once visible, missing bounds are a native integration error, not a silent fallback.
            if (User32.INSTANCE.IsWindowVisible(hwnd) && !user.IsIconic(hwnd)) {
                throw new IllegalStateException("DWM did not provide visible native caption button bounds.");
            }
            int height = metric(4) + frameY();
            int width = 3 * Math.max(metric(30), (int) Math.ceil(46.0 * user.GetDpiForWindow(hwnd) / 96));
            return new TitleBarMetrics(client.right, client.bottom, Math.max(0, client.right - width), 0,
                client.right, height);
        }

        private void checkActive() {
            if (closed) throw new IllegalStateException("Native title bar has been detached.");
            if (nativeFailure != null)
                throw new IllegalStateException("Native title bar callback failed.", nativeFailure);
        }

        private void frameChanged() {
            if (!User32.INSTANCE.SetWindowPos(hwnd, null, 0, 0, 0, 0,
                0x0001 | 0x0002 | 0x0004 | 0x0010 | 0x0020)) { // NOSIZE|NOMOVE|NOZORDER|NOACTIVATE|FRAMECHANGED
                throw new IllegalStateException("Refreshing the native window frame failed: " + Native.getLastError());
            }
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
                    && appearance.preferences().getTheme() == TitleBarAppearance.Theme.SYSTEM)
                    applyAttributes(appearance);
                if (mode != TitleBarMode.CUSTOM) return forward(message, wParam, lParam);
                if (message == WM_DWMCOMPOSITIONCHANGED) {
                    LRESULT result = forward(message, wParam, lParam);
                    // Glass extends UNIFIED windows on its own, so restore our margins afterward.
                    extendedTop = -1;
                    extendFrame(geometry.isFullScreen() ? 0 : metric(4) + frameY());
                    return result;
                }
                if (geometry.isFullScreen()) return forward(message, wParam, lParam);
                // DWM must see non-client input, especially button hover/leave and Snap flyouts.
                // NCCALCSIZE remains ours so JavaFX can occupy the former system caption.
                if (message != WM_NCCALCSIZE) {
                    try (Memory result = new Memory(Native.POINTER_SIZE)) {
                        result.clear();
                        if (dwm.DwmDefWindowProc(hwnd, message, wParam, lParam, result)) {
                            long value = Native.POINTER_SIZE == 8 ? result.getLong(0) : result.getInt(0);
                            if (message != WM_NCHITTEST || value == 8 || value == 9 || value == 20) {
                                return new LRESULT(value);
                            }
                        }
                    }
                }
                switch (message) {
                    case WM_NCCALCSIZE: {
                        // Reclaim the whole top edge, including the offscreen maximized resize frame.
                        // Insetting the top here makes DWM drop its maximized caption buttons.
                        // Scene layout reserves that invisible strip instead.
                        // LPARAM.toPointer() creates an opaque constant, which cannot be dereferenced.
                        Pointer rect = new Pointer(lParam.longValue());
                        int top = rect.getInt(4);
                        forward(message, wParam, lParam);
                        rect.setInt(4, top);
                        if (user.IsZoomed(hwnd)) reserveAutoHideTaskbar(rect);
                        return new LRESULT(0);
                    }
                    case WM_GETMINMAXINFO: {
                        LRESULT result = forward(message, wParam, lParam);
                        MONITORINFO info = new MONITORINFO();
                        if (User32.INSTANCE.GetMonitorInfo(User32.INSTANCE.MonitorFromWindow(hwnd, 2), info).booleanValue()) {
                            // Maximize into this monitor's work area, leaving the resize frame offscreen.
                            Pointer data = new Pointer(lParam.longValue());
                            int bx = geometry.isResizable() ? frameX() : 0, by = geometry.isResizable() ? frameY() : 0;
                            int maxWidth = info.rcWork.right - info.rcWork.left + 2 * bx;
                            int maxHeight = info.rcWork.bottom - info.rcWork.top + 2 * by;
                            int trackWidth = data.getInt(32), trackHeight = data.getInt(36);
                            data.setInt(8, trackWidth > 0 ? Math.min(maxWidth, trackWidth) : maxWidth);
                            data.setInt(12, trackHeight > 0 ? Math.min(maxHeight, trackHeight) : maxHeight);
                            data.setInt(16, info.rcWork.left - info.rcMonitor.left - bx);
                            data.setInt(20, info.rcWork.top - info.rcMonitor.top - by);
                        }
                        return result;
                    }
                    case WM_NCHITTEST:
                        return new LRESULT(hit(screenX(lParam), screenY(lParam)));
                    default:
                        break;
                }
                return forward(message, wParam, lParam);
            } catch (Throwable failure) {
                // Never unwind a Java exception through a native WNDPROC stack.
                if (nativeFailure == null) {
                    nativeFailure = new IllegalStateException("Windows title bar message 0x"
                                                              + Integer.toHexString(message) + " failed.", failure);
                    LOG.error("Native title bar callback failed", nativeFailure);
                }
                try {
                    return forward(message, wParam, lParam);
                } catch (Throwable forwardingFailure) {
                    LOG.error("Could not forward the Windows message", forwardingFailure);
                    return new LRESULT(0);
                }
            }
        }

        private LRESULT forward(int message, WPARAM wParam, LPARAM lParam) {
            Pointer proc = previous;
            return proc == null ? User32.INSTANCE.DefWindowProc(hwnd, message, wParam, lParam)
                : User32.INSTANCE.CallWindowProc(proc, hwnd, message, wParam, lParam);
        }

        private int metric(int id) {
            try {
                return user.GetSystemMetricsForDpi(id, user.GetDpiForWindow(hwnd));
            } catch (UnsatisfiedLinkError oldWindows10) {
                return User32.INSTANCE.GetSystemMetrics(id);
            }
        }

        private int frameX() {
            return metric(32) + metric(92);
        }

        private int frameY() {
            return metric(33) + metric(92);
        }

        private void reserveAutoHideTaskbar(Pointer rect) {
            MONITORINFO info = new MONITORINFO();
            if (!User32.INSTANCE.GetMonitorInfo(User32.INSTANCE.MonitorFromWindow(hwnd, 2), info).booleanValue())
                return;
            for (int edge = 0; edge < 4; edge++) {
                com.sun.jna.platform.win32.ShellAPI.APPBARDATA data = new com.sun.jna.platform.win32.ShellAPI.APPBARDATA();
                data.uEdge = new UINT(edge);
                data.rc = info.rcMonitor;
                // ABM_GETAUTOHIDEBAREX queries the edge of this monitor, including secondary displays.
                if (com.sun.jna.platform.win32.Shell32.INSTANCE.SHAppBarMessage(new DWORD(11), data).longValue() != 0) {
                    long offset = edge * 4L; // LEFT, TOP, RIGHT, BOTTOM match RECT field order.
                    rect.setInt(offset, rect.getInt(offset) + (edge < 2 ? 2 : -2));
                }
            }
        }

        private int hit(int screenX, int screenY) {
            RECT window = new RECT();
            if (!User32.INSTANCE.GetWindowRect(hwnd, window)) return 1;
            if (geometry.isResizable() && !user.IsZoomed(hwnd)) {
                int edge = TitleBarGeometry.resizeHit(screenX - window.left, screenY - window.top,
                    window.right - window.left, window.bottom - window.top, frameX(), frameY());
                if (edge != 0) return edge;
            }
            POINT point = new POINT(screenX, screenY);
            RECT client = new RECT();
            if (!user.ScreenToClient(hwnd, point) || !User32.INSTANCE.GetClientRect(hwnd, client)) return 1;
            return geometry.hit(point.x, point.y, client.right, client.bottom).hit;
        }

        @Override
        public void close() {
            if (closed) return;
            // If another library subclassed afterwards, fail rather than overwrite its procedure.
            if (installed && user.IsWindow(hwnd)) {
                if (!callbackPointer.equals(getProc())) {
                    throw new IllegalStateException("Another library replaced the native window procedure; cannot safely detach.");
                }
                setProc(previous);
                installed = false;
            }
            closed = true;
            LIVE.remove(Pointer.nativeValue(hwnd.getPointer()), this);
            if (mode == TitleBarMode.CUSTOM && user.IsWindow(hwnd)) {
                // Detach the callback first, even if restoring a DWM attribute fails.
                try {
                    extendFrame(0);
                } finally {
                    try {
                        if (capabilities.supports(TitleBarCapabilities.Feature.CAPTION_COLOR)) {
                            attribute(DWMWA_CAPTION_COLOR, -1);
                            attribute(DWMWA_TEXT_COLOR, -1);
                        }
                    } finally {
                        attribute(DWMWA_NCRENDERING_POLICY, DWMNCRP_USEWINDOWSTYLE);
                    }
                }
            }
        }
    }

    static int colorRef(Color color) {
        return color == null ? -1 : (int) Math.round(color.getRed() * 255)
                                    | (int) Math.round(color.getGreen() * 255) << 8 | (int) Math.round(color.getBlue() * 255) << 16;
    }

    private static int screenX(LPARAM value) {
        return (short) (value.longValue() & 0xffff);
    }

    private static int screenY(LPARAM value) {
        return (short) ((value.longValue() >>> 16) & 0xffff);
    }

    public interface Ntdll extends StdCallLibrary {
        int RtlGetVersion(OSVERSIONINFOEX version);
    }

    public interface Dwm extends StdCallLibrary {
        int DwmSetWindowAttribute(HWND window, int attribute, Pointer value, int size);

        int DwmGetWindowAttribute(HWND window, int attribute, Pointer value, int size);

        int DwmExtendFrameIntoClientArea(HWND window, MARGINS margins);

        boolean DwmDefWindowProc(HWND window, int message, WPARAM wParam, LPARAM lParam, Pointer result);
    }

    public interface U32 extends StdCallLibrary {
        boolean IsWindow(HWND window);

        boolean IsZoomed(HWND window);

        boolean IsIconic(HWND window);

        int GetDpiForWindow(HWND window);

        int GetSystemMetricsForDpi(int metric, int dpi);

        boolean ScreenToClient(HWND window, POINT point);

        boolean RedrawWindow(HWND window, Pointer updateRect, Pointer updateRegion, int flags);
    }

    @Structure.FieldOrder({"left", "right", "top", "bottom"})
    public static class MARGINS extends Structure {
        public int left, right, top, bottom;
    }
}
