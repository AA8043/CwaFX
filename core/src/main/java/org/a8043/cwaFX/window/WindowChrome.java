package org.a8043.cwaFX.window;

import javafx.animation.AnimationTimer;
import javafx.event.EventHandler;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.Shape;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.WindowEvent;
import org.a8043.cwaFX.window.TitleBarBackend.FrameAppearance;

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
    private final boolean nativeCaptionPixels;
    private final EventHandler<WindowEvent> hidden = event -> detach();
    private final AnimationTimer pulse = new AnimationTimer() {
        // An active timer requests layout pulses even when only hit-test role metadata changed.
        @Override
        public void handle(long now) {
        }
    };
    private final Runnable afterLayout = this::afterLayout;
    private TitleBarAppearance appearance;
    private FrameAppearance appliedAppearance;
    private CaptionClip appliedClip;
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
        nativeCaptionPixels = mode == TitleBarMode.CUSTOM && com.sun.jna.Platform.isWindows();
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
            if (nativeCaptionPixels) {
                // Glass permits zero-alpha scene pixels on decorated UNIFIED windows.
                stage.initStyle(StageStyle.UNIFIED);
                scene.setFill(Color.TRANSPARENT);
            }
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
            FrameAppearance effective = effectiveAppearance(appearance);
            session = backend.install(handle, mode, effective);
            appliedAppearance = effective;
            updateGeometry();
            if (mode == TitleBarMode.CUSTOM) peer.showCustom(stage);
            else stage.show();
            if (!stage.isShowing() || session == null) return; // An onShown handler may hide the window.
            // Stage.show applies its final maximized/resizable state after WINDOW_SHOWN.
            root.applyCss();
            root.layout();
            // Refresh the native appearance after Glass has shown and sized the frame.
            if (caption != null) appliedAppearance = null;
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
            FrameAppearance effective = effectiveAppearance(value);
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

    private FrameAppearance effectiveAppearance(TitleBarAppearance requested) {
        if (caption == null || !backend.capabilities().supports(TitleBarCapabilities.Feature.THEME))
            return new FrameAppearance(requested, null);
        Color background = caption.buttonBackground();
        if (requested.getTheme() == TitleBarAppearance.Theme.SYSTEM) {
            var theme = CaptionPane.buttonTheme(background);
            if (theme != TitleBarAppearance.Theme.SYSTEM) {
                requested = new TitleBarAppearance(theme, null, null, requested.getBorderColor(), requested.getCorners());
            }
        }
        return new FrameAppearance(requested, background);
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
        FrameAppearance effective = effectiveAppearance(appearance);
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
            TitleBarMetrics metrics = session.metrics();
            caption.setMetrics(metrics, scene.getWidth(), scene.getHeight());
            if (nativeCaptionPixels) updateCaptionClip(metrics);
            if (root.isNeedsLayout()) {
                root.layout();
                session.update(TitleBarGeometry.capture(caption, scene, stage.isResizable(), stage.isFullScreen()));
            }
        }
    }

    private void updateCaptionClip(TitleBarMetrics metrics) {
        var clip = CaptionClip.of(metrics, scene.getWidth(), scene.getHeight());
        if (Objects.equals(clip, appliedClip)) return;
        // Any opaque JavaFX pixels here hide the extended DWM frame, including glyphs.
        root.setClip(clip == null ? null : clip.shape());
        appliedClip = clip;
    }

    private record CaptionClip(double width, double height, double x, double y, double buttonWidth,
                               double buttonHeight) {
        static CaptionClip of(TitleBarMetrics metrics, double width, double height) {
            if (metrics.clientWidth() <= 0 || metrics.clientHeight() <= 0 || width <= 0 || height <= 0
                || metrics.right() <= metrics.left() || metrics.bottom() <= metrics.top()) return null;
            double scaleX = width / metrics.clientWidth(), scaleY = height / metrics.clientHeight();
            return new CaptionClip(width, height, metrics.left() * scaleX, metrics.top() * scaleY,
                (metrics.right() - metrics.left()) * scaleX, (metrics.bottom() - metrics.top()) * scaleY);
        }

        Shape shape() {
            return Shape.subtract(new Rectangle(0, 0, width, height), new Rectangle(x, y, buttonWidth, buttonHeight));
        }
    }

    private void detach() {
        pulse.stop();
        scene.removePostLayoutPulseListener(afterLayout);
        if (session != null) {
            TitleBarBackend.Session old = session;
            session = null;
            appliedAppearance = null;
            if (appliedClip != null) {
                root.setClip(null);
                appliedClip = null;
            }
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
