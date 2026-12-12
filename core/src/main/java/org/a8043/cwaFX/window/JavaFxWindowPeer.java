package org.a8043.cwaFX.window;

import javafx.stage.Stage;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/**
 * All JavaFX internals are isolated here. No internal types leak into the published API.
 */
final class JavaFxWindowPeer {
    private final Method getPeer;
    private final Method visibleChanging;
    private final Method setPeer;
    private final Method getRawHandle;
    private final Method close;
    private final Field uploadingPainter;

    JavaFxWindowPeer() {
        this(false);
    }

    JavaFxWindowPeer(boolean customCaption) {
        try {
            Class<?> helper = Class.forName("com.sun.javafx.stage.WindowHelper");
            Class<?> peerType = Class.forName("com.sun.javafx.tk.TKStage");
            getPeer = helper.getMethod("getPeer", javafx.stage.Window.class);
            visibleChanging = helper.getMethod("visibleChanging", javafx.stage.Window.class, boolean.class);
            setPeer = helper.getMethod("setPeer", javafx.stage.Window.class, peerType);
            getRawHandle = peerType.getMethod("getRawHandle");
            close = peerType.getMethod("close");
            if (!helper.getModule().isExported(helper.getPackageName(), getClass().getModule())
                || !peerType.getModule().isExported(peerType.getPackageName(), getClass().getModule())) {
                throw new IllegalAccessException("JavaFX internal packages are not exported");
            }
            if (customCaption) {
                // JavaFX 21 selects UploadingPainter using WindowStage.transparent when the
                // scene is attached. Its D3D swap chain otherwise lets DWM cover the caption.
                // Change this flag only after creating the decorated native peer; StageStyle
                // and the Glass window must retain their normal native decorations and input.
                uploadingPainter = Class.forName("com.sun.javafx.tk.quantum.WindowStage").getDeclaredField("transparent");
                if (!uploadingPainter.trySetAccessible()) {
                    throw new IllegalAccessException("CUSTOM title bars require "
                                                     + "--add-opens=javafx.graphics/com.sun.javafx.tk.quantum=ALL-UNNAMED "
                                                     + "(use the CwaFX module name when CwaFX is a named module).");
                }
            } else uploadingPainter = null;
        } catch (ReflectiveOperationException e) {
            if (customCaption) throw customUnavailable(e);
            throw unavailable(e);
        }
    }

    long prepare(Stage stage) {
        Window.requireFxThread();
        Object peer = invoke(getPeer, null, stage);
        if (peer == null) {
            invoke(visibleChanging, null, stage, true);
            peer = invoke(getPeer, null, stage);
        }
        long handle = (long) invoke(getRawHandle, peer);
        if (handle == 0) throw new IllegalStateException("JavaFX created a null native window handle.");
        return handle;
    }

    void showCustom(Stage stage) {
        Window.requireFxThread();
        if (uploadingPainter == null) throw new IllegalStateException("Custom caption rendering was not prepared.");
        try {
            Object windowPeer = invoke(getPeer, null, stage);
            boolean old = uploadingPainter.getBoolean(windowPeer);
            uploadingPainter.setBoolean(windowPeer, true);
            try {
                stage.show();
            } finally {
                uploadingPainter.setBoolean(windowPeer, old);
            }
        } catch (ReflectiveOperationException e) {
            throw customUnavailable(e);
        }
    }

    /**
     * Closes a prepared peer when show failed before JavaFX took ownership of its lifecycle.
     */
    void discard(Stage stage) {
        Object peer = invoke(getPeer, null, stage);
        if (peer != null) {
            invoke(close, peer);
            invoke(setPeer, null, stage, null);
        }
    }

    private static Object invoke(Method method, Object receiver, Object... args) {
        try {
            return method.invoke(receiver, args);
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof RuntimeException failure) throw failure;
            if (e.getCause() instanceof Error failure) throw failure;
            throw unavailable(e.getCause());
        } catch (ReflectiveOperationException e) {
            throw unavailable(e);
        }
    }

    private static IllegalStateException unavailable(Throwable cause) {
        return new IllegalStateException("Native title bars require JavaFX 21 internal access. Add "
                                         + "--add-exports=javafx.graphics/com.sun.javafx.stage=ALL-UNNAMED and "
                                         + "--add-exports=javafx.graphics/com.sun.javafx.tk=ALL-UNNAMED "
                                         + "(use the CwaFX module name instead of ALL-UNNAMED when CwaFX is a named module).",
            cause);
    }

    private static IllegalStateException customUnavailable(Throwable cause) {
        return new IllegalStateException("CUSTOM title bars require JavaFX 21 internal access. Add "
                                         + "--add-exports=javafx.graphics/com.sun.javafx.stage=ALL-UNNAMED, "
                                         + "--add-exports=javafx.graphics/com.sun.javafx.tk=ALL-UNNAMED and "
                                         + "--add-opens=javafx.graphics/com.sun.javafx.tk.quantum=ALL-UNNAMED "
                                         + "(use the CwaFX module name instead of ALL-UNNAMED when CwaFX is a named module).", cause);
    }
}
