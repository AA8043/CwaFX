package org.a8043.cwaFX.window;

import javafx.animation.AnimationTimer;
import javafx.event.EventHandler;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import javafx.stage.WindowEvent;

import java.util.Objects;

/**
 * Owns the scene composition and per-visible-peer native session. All entry points are on the FX thread.
 */
final class WindowChrome implements AutoCloseable {
    private final Stage stage;
    private final Scene scene;
    private final TitleBarMode mode;
    private final TitleBarBackend backend;
    private final BorderPane root;
    private final CaptionPane caption;
    private final EventHandler<WindowEvent> hidden = event -> detach();
    private final AnimationTimer pulse = new AnimationTimer() {
        // An active timer requests layout pulses even when only hit-test role metadata changed.
        @Override
        public void handle(long now) {
        }
    };
    private final Runnable afterLayout = this::afterLayout;
    private TitleBarAppearance appearance;
    private TitleBarAppearance appliedAppearance;
    private JavaFxWindowPeer peer;
    private TitleBarBackend.Session session;
    private Node titleBar;
    private WindowTitleBar builtIn;
    private RuntimeException pulseFailure;
    private boolean closed;

    WindowChrome(Stage stage, StackPane content, WindowOptions options) {
        this(stage, content, options, options.getTitleBarMode() == TitleBarMode.SYSTEM ? null : TitleBarBackend.current());
    }

    WindowChrome(Stage stage, StackPane content, WindowOptions options, TitleBarBackend backend) {
        this.stage = stage;
        this.scene = stage.getScene();
        this.mode = options.getTitleBarMode();
        this.appearance = options.getAppearance();
        this.backend = backend;
        if (options.getTitleBarContent() != null
            && (options.getTitleBarContent().getParent() != null || options.getTitleBarContent().getScene() != null)) {
            throw new IllegalArgumentException("Title bar content must not already belong to a parent or scene.");
        }
        if (mode == TitleBarMode.SYSTEM) {
            root = null;
            caption = null;
            return;
        }
        backend.capabilities().validate(mode, appearance);
        peer = new JavaFxWindowPeer(mode == TitleBarMode.CUSTOM); // Validate internal access before creating a peer.
        root = new BorderPane(content);
        root.getStyleClass().add("window-frame");
        scene.setRoot(root);
        caption = mode == TitleBarMode.CUSTOM ? new CaptionPane() : null;
        if (caption != null) {
            root.setTop(caption);
            setContent(options.getTitleBarContent());
        }
        stage.addEventHandler(WindowEvent.WINDOW_HIDDEN, hidden);
    }

    TitleBarMode mode() {
        return mode;
    }

    Node content() {
        return titleBar;
    }

    TitleBarAppearance appearance() {
        return appearance;
    }

    void show() {
        requireOpen();
        if (pulseFailure != null) throw new IllegalStateException("The native title bar failed.", pulseFailure);
        if (mode == TitleBarMode.SYSTEM) {
            stage.show();
            return;
        }
        if (stage.getScene() != scene)
            throw new IllegalStateException("Do not replace the Scene of a window with a native title bar.");
        if (stage.isShowing()) {
            if (session == null) throw new IllegalStateException("Use Window.show() to initialize native title bars.");
            return;
        }
        try {
            root.applyCss();
            long handle = peer.prepare(stage);
            TitleBarAppearance effective = effectiveAppearance(appearance);
            session = backend.install(handle, mode, effective);
            appliedAppearance = effective;
            updateGeometry();
            if (mode == TitleBarMode.CUSTOM) peer.showCustom(stage);
            else stage.show();
            if (!stage.isShowing() || session == null) return; // An onShown handler may hide the window.
            // Stage.show applies its final maximized/resizable state after WINDOW_SHOWN.
            root.applyCss();
            root.layout();
            updateGeometry();
            scene.addPostLayoutPulseListener(afterLayout);
            pulse.start();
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
        if (mode == TitleBarMode.SYSTEM) throw new IllegalStateException("SYSTEM mode has no custom appearance.");
        backend.capabilities().validate(mode, value);
        if (session != null) {
            TitleBarAppearance effective = effectiveAppearance(value);
            try {
                session.apply(effective);
                appliedAppearance = effective;
            } catch (RuntimeException failure) {
                // A rollback failure leaves the frame's state unknown. Do not keep that window visible.
                if (failure.getSuppressed().length != 0) stage.hide();
                throw failure;
            }
        }
        appearance = value;
    }

    private TitleBarAppearance effectiveAppearance(TitleBarAppearance requested) {
        if (caption == null || requested.getTheme() != TitleBarAppearance.Theme.SYSTEM
            || !backend.capabilities().supports(TitleBarCapabilities.Feature.THEME)) return requested;
        TitleBarAppearance.Theme theme = caption.buttonTheme();
        if (theme == TitleBarAppearance.Theme.SYSTEM) return requested;
        return new TitleBarAppearance(theme, requested.getCaptionColor(), requested.getTextColor(),
            requested.getBorderColor(), requested.getCorners());
    }

    void setContent(Node value) {
        requireOpen();
        if (mode != TitleBarMode.CUSTOM) throw new IllegalStateException("Title bar content requires CUSTOM mode.");
        if (value == titleBar && value != null) return;
        if (value != null && (value.getParent() != null || value.getScene() != null)) {
            throw new IllegalArgumentException("Title bar content must not already belong to a parent or scene.");
        }
        WindowTitleBar nextBuiltIn = value == null ? new WindowTitleBar(stage) : null;
        Node next = nextBuiltIn == null ? value : nextBuiltIn;
        Node old = titleBar;
        WindowTitleBar oldBuiltIn = builtIn;
        titleBar = next;
        builtIn = nextBuiltIn;
        caption.setContent(next);
        try {
            if (stage.isShowing()) {
                root.applyCss();
                root.layout();
            }
            if (session != null) updateGeometry();
        } catch (RuntimeException | Error failure) {
            caption.setContent(old);
            titleBar = old;
            builtIn = oldBuiltIn;
            if (session != null) {
                try {
                    updateGeometry();
                } catch (RuntimeException | Error rollback) {
                    failure.addSuppressed(rollback);
                }
            }
            if (nextBuiltIn != null) nextBuiltIn.close();
            throw failure;
        }
        if (oldBuiltIn != null) oldBuiltIn.close();
    }

    private void afterLayout() {
        if (session == null) return;
        try {
            updateGeometry();
        } catch (RuntimeException failure) {
            // A failed native hook must not leave a visible, partially working custom frame.
            pulseFailure = failure;
            stage.hide();
            throw failure;
        }
    }

    private void updateGeometry() {
        TitleBarAppearance effective = effectiveAppearance(appearance);
        if (!effective.equals(appliedAppearance)) {
            session.apply(effective);
            appliedAppearance = effective;
        }
        if (titleBar != null) {
            titleBar.setVisible(!stage.isFullScreen());
            titleBar.setManaged(!stage.isFullScreen());
        }
        session.update(TitleBarGeometry.capture(caption, scene, stage.isResizable(), stage.isFullScreen()));
        if (caption != null) {
            caption.setVisible(!stage.isFullScreen());
            caption.setManaged(!stage.isFullScreen());
            caption.setMetrics(session.metrics(), scene.getWidth(), scene.getHeight());
            if (root.isNeedsLayout()) {
                root.layout();
                session.update(TitleBarGeometry.capture(caption, scene, stage.isResizable(), stage.isFullScreen()));
            }
        }
    }

    private void detach() {
        pulse.stop();
        scene.removePostLayoutPulseListener(afterLayout);
        if (session != null) {
            TitleBarBackend.Session old = session;
            session = null;
            appliedAppearance = null;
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
        try {
            detach();
        } finally {
            if (builtIn != null) builtIn.close();
            if (caption != null) caption.setContent(null);
            if (root != null) root.setTop(null);
            titleBar = null;
            builtIn = null;
        }
    }
}
