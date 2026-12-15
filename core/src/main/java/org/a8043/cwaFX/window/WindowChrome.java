package org.a8043.cwaFX.window;

import javafx.event.EventHandler;
import javafx.scene.Scene;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import javafx.stage.WindowEvent;

import java.util.Objects;

/**
 * Manages the Windows title bar appearance for each visible Stage peer.
 */
final class WindowChrome implements AutoCloseable {
    private final Stage stage;
    private final Scene scene;
    private final TitleBarMode mode;
    private final TitleBarBackend backend;
    private final Peer peer;
    private final EventHandler<WindowEvent> hidden = _ -> detach();
    private TitleBarAppearance appearance;
    private TitleBarBackend.Session session;
    private boolean closed;

    WindowChrome(Stage stage, StackPane content, WindowOptions options) {
        this(stage, content, options, options.getTitleBarMode() == TitleBarMode.SYSTEM ? null : TitleBarBackend.current());
    }

    WindowChrome(Stage stage, StackPane content, WindowOptions options, TitleBarBackend backend) {
        this(stage, content, options, backend, null);
    }

    WindowChrome(Stage stage, StackPane content, WindowOptions options, TitleBarBackend backend, Peer peer) {
        this.stage = stage;
        this.scene = stage.getScene();
        this.mode = options.getTitleBarMode();
        this.appearance = options.getAppearance();
        this.backend = backend;
        if (mode == TitleBarMode.SYSTEM) {
            this.peer = null;
            return;
        }
        backend.capabilities().validate(mode, appearance);
        this.peer = peer == null ? new JavaFxWindowPeer() : peer;
        BorderPane root = new BorderPane(content);
        root.getStyleClass().add("window-frame");
        scene.setRoot(root);
        stage.addEventHandler(WindowEvent.WINDOW_HIDDEN, hidden);
    }

    TitleBarMode mode() {
        return mode;
    }

    TitleBarAppearance appearance() {
        return appearance;
    }

    void show() {
        requireOpen();
        if (mode == TitleBarMode.SYSTEM) {
            stage.show();
            return;
        }
        if (stage.getScene() != scene)
            throw new IllegalStateException("Restore the original Scene before showing a window with native title bar appearance.");
        if (stage.isShowing()) {
            if (session == null)
                throw new IllegalStateException("Use Window.show() to initialize native title bar appearance.");
            return;
        }
        try {
            scene.getRoot().applyCss();
            session = backend.install(peer.prepare(stage), appearance);
            stage.show();
        } catch (RuntimeException | Error failure) {
            try {
                detach();
            } catch (RuntimeException | Error cleanup) {
                failure.addSuppressed(cleanup);
            }
            try {
                if (stage.isShowing()) stage.hide();
                else peer.discard(stage);
            } catch (RuntimeException | Error cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    void setAppearance(TitleBarAppearance value) {
        requireOpen();
        Objects.requireNonNull(value, "appearance");
        if (mode == TitleBarMode.SYSTEM) throw new IllegalStateException("Native appearance requires NATIVE mode.");
        backend.capabilities().validate(mode, value);
        if (session != null) {
            try {
                session.apply(value);
            } catch (RuntimeException failure) {
                // A rollback failure leaves the frame's state unknown. Do not keep that window visible.
                if (failure.getSuppressed().length != 0) stage.hide();
                throw failure;
            }
        }
        appearance = value;
    }

    private void detach() {
        if (session != null) {
            TitleBarBackend.Session old = session;
            session = null;
            old.close();
        }
    }

    private void requireOpen() {
        Window.requireFxThread();
        if (closed) throw new IllegalStateException("Window title bar has been disposed.");
    }

    @Override
    public void close() {
        Window.requireFxThread();
        if (closed) return;
        closed = true;
        stage.removeEventHandler(WindowEvent.WINDOW_HIDDEN, hidden);
        detach();
    }

    interface Peer {
        long prepare(Stage stage);
        void discard(Stage stage);
    }
}
