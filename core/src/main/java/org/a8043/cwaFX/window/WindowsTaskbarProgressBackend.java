package org.a8043.cwaFX.window;

import com.sun.jna.Function;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.BaseTSD.DWORD_PTR;
import com.sun.jna.platform.win32.Guid;
import com.sun.jna.platform.win32.Ole32;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WTypes;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.platform.win32.WinDef.LPARAM;
import com.sun.jna.platform.win32.WinDef.LRESULT;
import com.sun.jna.platform.win32.WinDef.UINT_PTR;
import com.sun.jna.platform.win32.WinDef.WPARAM;
import com.sun.jna.ptr.PointerByReference;
import javafx.application.Platform;
import javafx.stage.Stage;
import lombok.extern.slf4j.Slf4j;

import java.util.HashMap;
import java.util.Map;

import static org.a8043.cwaFX.window.WindowsWindowMessages.*;

@Slf4j
final class WindowsTaskbarProgressBackend implements TaskbarProgressBackend {
    // The FX thread owns the map. Keep native callbacks reachable until their subclass is removed.
    private static final Map<Long, Binding> LIVE = new HashMap<>();

    @Override
    public Session open(Stage stage) {
        long handle = new JavaFxWindowPeer().currentHandle(stage);
        Binding binding = new Binding(handle);
        if (LIVE.putIfAbsent(handle, binding) != null) {
            throw new IllegalStateException("Window already has a taskbar progress subclass.");
        }
        try {
            if (!Comctl32.INSTANCE.SetWindowSubclass(binding.hwnd, binding.callback, SUBCLASS_ID, new DWORD_PTR(0))) {
                throw new IllegalStateException("SetWindowSubclass failed for taskbar progress.");
            }
            return binding;
        } catch (RuntimeException | LinkageError failure) {
            LIVE.remove(handle, binding);
            throw failure;
        }
    }

    private static final class Binding implements Session {
        private final long handle;
        private final HWND hwnd;
        private final SubclassProc callback = this::windowProc;
        private final int taskbarButtonCreated;
        private Progress requested = Progress.CLEAR;
        private TaskbarList taskbar;
        private boolean refreshPending;
        private boolean applying;
        private boolean closed;
        private boolean destroyed;

        Binding(long handle) {
            this.handle = handle;
            hwnd = new HWND(new Pointer(handle));
            taskbarButtonCreated = User32.INSTANCE.RegisterWindowMessage("TaskbarButtonCreated");
            if (taskbarButtonCreated == 0) {
                throw new IllegalStateException("Could not register the TaskbarButtonCreated message.");
            }
        }

        @Override
        public void apply(Progress progress) {
            requested = progress;
            if (closed || destroyed || applying) return;
            if (taskbar == null && progress.state() == State.CLEAR) return;
            applying = true;
            try {
                if (taskbar == null) taskbar = new TaskbarList();
                if (!closed && !destroyed) taskbar.apply(hwnd, progress);
            } finally {
                applying = false;
                // COM can dispatch native messages while a call is in flight.
                if (closed || destroyed) releaseTaskbar();
            }
        }

        private LRESULT windowProc(HWND window, int message, WPARAM wParam, LPARAM lParam,
                                   UINT_PTR subclassId, DWORD_PTR reference) {
            try {
                if (message == WM_NCDESTROY) {
                    destroyed = true;
                    Comctl32.INSTANCE.RemoveWindowSubclass(window, callback, subclassId);
                } else if (message == taskbarButtonCreated && !closed && !refreshPending) {
                    refreshPending = true;
                    Platform.runLater(this::refresh);
                }
            } catch (Throwable failure) {
                log.warn("Could not handle a Windows taskbar message.", failure);
            }
            try {
                return Comctl32.INSTANCE.DefSubclassProc(window, message, wParam, lParam);
            } catch (Throwable failure) {
                log.warn("Could not forward a Windows taskbar message.", failure);
                return new LRESULT(0);
            } finally {
                if (message == WM_NCDESTROY) LIVE.remove(handle, this);
            }
        }

        private void refresh() {
            refreshPending = false;
            if (closed || destroyed || applying) return;
            try {
                releaseTaskbar();
                apply(requested);
            } catch (RuntimeException | LinkageError failure) {
                log.warn("Could not restore taskbar progress after the taskbar button was created.", failure);
            }
        }

        private void releaseTaskbar() {
            var previous = taskbar;
            taskbar = null;
            if (previous != null) previous.close();
        }

        @Override
        public void close() {
            if (closed) return;
            closed = true;
            try {
                if (!destroyed && !applying && taskbar != null) taskbar.apply(hwnd, Progress.CLEAR);
            } finally {
                try {
                    if (destroyed || Comctl32.INSTANCE.RemoveWindowSubclass(hwnd, callback, SUBCLASS_ID)) {
                        LIVE.remove(handle, this);
                    } else {
                        throw new IllegalStateException("RemoveWindowSubclass failed for taskbar progress.");
                    }
                } finally {
                    if (!applying) releaseTaskbar();
                }
            }
        }
    }

    private static final class TaskbarList implements AutoCloseable {
        private static final Guid.GUID CLSID_TASKBAR_LIST = new Guid.GUID("56FDF344-FD6D-11D0-958A-006097C9A090");
        private static final Guid.GUID IID_ITASKBAR_LIST3 = new Guid.GUID("EA1AFB91-9E28-4B86-90E9-9E9F8A5EEFAF");
        private static final int RPC_E_CHANGED_MODE = 0x80010106;

        // COM vtable indices include the three IUnknown methods and inherited taskbar methods.
        private static final int RELEASE = 2;
        private static final int HR_INIT = 3;
        private static final int SET_PROGRESS_VALUE = 9;
        private static final int SET_PROGRESS_STATE = 10;
        private static final int TBPF_NOPROGRESS = 0;
        private static final int TBPF_INDETERMINATE = 1;
        private static final int TBPF_NORMAL = 2;
        private static final long TOTAL = 10_000;

        private final boolean uninitialize;
        private Pointer pointer;

        TaskbarList() {
            int initialized = Ole32.INSTANCE.CoInitializeEx(null, Ole32.COINIT_APARTMENTTHREADED).intValue();
            if (initialized != RPC_E_CHANGED_MODE) check("CoInitializeEx", initialized);
            // S_FALSE still needs balancing. RPC_E_CHANGED_MODE uses the existing apartment.
            uninitialize = initialized >= 0;
            try {
                PointerByReference result = new PointerByReference();
                check("CoCreateInstance", Ole32.INSTANCE.CoCreateInstance(CLSID_TASKBAR_LIST, null,
                    WTypes.CLSCTX_INPROC_SERVER, IID_ITASKBAR_LIST3, result).intValue());
                pointer = result.getValue();
                check("ITaskbarList3.HrInit", invoke(HR_INIT, pointer));
            } catch (RuntimeException | LinkageError failure) {
                try {
                    close();
                } catch (RuntimeException | LinkageError cleanupFailure) {
                    failure.addSuppressed(cleanupFailure);
                }
                throw failure;
            }
        }

        void apply(HWND hwnd, Progress progress) {
            int state = switch (progress.state()) {
                case CLEAR -> TBPF_NOPROGRESS;
                case INDETERMINATE -> TBPF_INDETERMINATE;
                case NORMAL -> TBPF_NORMAL;
            };
            check("ITaskbarList3.SetProgressState", invoke(SET_PROGRESS_STATE, pointer, hwnd, state));
            if (state == TBPF_NORMAL) {
                long completed = Math.round(progress.fraction() * TOTAL);
                check("ITaskbarList3.SetProgressValue", invoke(SET_PROGRESS_VALUE, pointer, hwnd, completed, TOTAL));
            }
        }

        private int invoke(int slot, Object... arguments) {
            Pointer method = pointer.getPointer(0).getPointer((long) slot * Native.POINTER_SIZE);
            return Function.getFunction(method, Function.ALT_CONVENTION).invokeInt(arguments);
        }

        private static void check(String operation, int result) {
            if (result < 0) throw new IllegalStateException(operation + " failed: 0x" + Integer.toHexString(result));
        }

        @Override
        public void close() {
            try {
                if (pointer != null) invoke(RELEASE, pointer);
            } finally {
                if (uninitialize) Ole32.INSTANCE.CoUninitialize();
            }
        }
    }
}
