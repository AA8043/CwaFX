package org.a8043.cwaFX.window;

import com.sun.jna.Native;
import com.sun.jna.platform.win32.BaseTSD.DWORD_PTR;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.platform.win32.WinDef.LPARAM;
import com.sun.jna.platform.win32.WinDef.LRESULT;
import com.sun.jna.platform.win32.WinDef.UINT_PTR;
import com.sun.jna.platform.win32.WinDef.WPARAM;
import com.sun.jna.win32.StdCallLibrary;

/** Win32 subclass API shared by the window integrations so their message handlers can coexist. */
final class WindowsWindowMessages {
    static final int WM_NCDESTROY = 0x0082;
    // The API identifies each subclass by the callback pointer and ID together.
    static final UINT_PTR SUBCLASS_ID = new UINT_PTR(1);

    private WindowsWindowMessages() {
    }

    public interface SubclassProc extends StdCallLibrary.StdCallCallback {
        LRESULT callback(HWND hwnd, int message, WPARAM wParam, LPARAM lParam, UINT_PTR subclassId, DWORD_PTR reference);
    }

    public interface Comctl32 extends StdCallLibrary {
        Comctl32 INSTANCE = Native.load("comctl32", Comctl32.class);

        boolean SetWindowSubclass(HWND hwnd, SubclassProc callback, UINT_PTR subclassId, DWORD_PTR reference);

        boolean RemoveWindowSubclass(HWND hwnd, SubclassProc callback, UINT_PTR subclassId);

        LRESULT DefSubclassProc(HWND hwnd, int message, WPARAM wParam, LPARAM lParam);
    }
}
