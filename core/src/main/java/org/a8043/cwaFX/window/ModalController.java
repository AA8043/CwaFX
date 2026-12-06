package org.a8043.cwaFX.window;

import javafx.animation.Animation;
import javafx.scene.Node;
import javafx.scene.layout.AnchorPane;
import lombok.Getter;
import lombok.Setter;

public class ModalController<N extends Node> {
    private Window window;
    @Getter
    private final N node;
    @Getter
    private final AnchorPane modalPane;
    @Setter
    @Getter
    private Runnable onClose;

    private boolean closing;
    private boolean closed;
    private Runnable cleanup = () -> {};
    private Animation animation;

    ModalController(Window window, N node, AnchorPane modalPane) {
        this.window = window;
        this.node = node;
        this.modalPane = modalPane;
    }

    void setCleanup(Runnable cleanup) { this.cleanup = cleanup; }

    void addCleanup(Runnable additional) {
        Runnable previous = cleanup;
        cleanup = () -> {
            try { previous.run(); }
            finally { additional.run(); }
        };
    }

    boolean isClosing() { return closing; }

    void play(Animation animation) {
        stopAnimation();
        this.animation = animation;
        animation.play();
    }

    void stopAnimation() {
        if (animation != null) {
            animation.setOnFinished(null);
            animation.stop();
            animation = null;
        }
    }

    public void close() {
        Window.requireFxThread();
        if (closing) {
            return;
        }
        closing = true;
        window.closeModal(this);
    }

    void finishClose() {
        if (closed) return;
        closing = true;
        closed = true;
        stopAnimation();
        cleanup.run();
        cleanup = () -> {};
        window.removeModal(this);
        window = null;
        Runnable callback = onClose;
        onClose = null;
        if (callback != null) callback.run();
    }
}
