package org.a8043.cwaFX.window;

import javafx.stage.Stage;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/**
 * All JavaFX internals are isolated here. No internal types leak into the published API.
 */
final class JavaFxWindowPeer implements WindowChrome.Peer {
    private final Method getPeer;
    private final Method visibleChanging;
    private final Method setPeer;
    private final Method getRawHandle;
    private final Method close;

    JavaFxWindowPeer() {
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
        } catch (ReflectiveOperationException e) {
            throw unavailable(e);
        }
    }

    @Override
    public long prepare(Stage stage) {
        Window.requireFxThread();
        Object peer = invoke(getPeer, null, stage);
        if (peer == null) {
            invoke(visibleChanging, null, stage, true);
            peer = invoke(getPeer, null, stage);
        }
        return rawHandle(peer);
    }

    long currentHandle(Stage stage) {
        Window.requireFxThread();
        return rawHandle(invoke(getPeer, null, stage));
    }

    private long rawHandle(Object peer) {
        if (peer == null) throw new IllegalStateException("JavaFX window has no native peer.");
        long handle = (long) invoke(getRawHandle, peer);
        if (handle == 0) throw new IllegalStateException("JavaFX created a null native window handle.");
        return handle;
    }

    /**
     * Closes a prepared peer when show failed before JavaFX took ownership of its lifecycle.
     */
    @Override
    public void discard(Stage stage) {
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
        return new IllegalStateException("Native window integration requires JavaFX internal access. Add "
                                         + "--add-exports=javafx.graphics/com.sun.javafx.stage=ALL-UNNAMED and "
                                         + "--add-exports=javafx.graphics/com.sun.javafx.tk=ALL-UNNAMED "
                                         + "(use the CwaFX module name instead of ALL-UNNAMED when CwaFX is a named module).",
            cause);
    }
}
