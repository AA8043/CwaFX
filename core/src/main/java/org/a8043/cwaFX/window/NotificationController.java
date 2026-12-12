package org.a8043.cwaFX.window;

import animatefx.animation.AnimationFX;
import javafx.animation.PauseTransition;
import javafx.scene.layout.Region;
import lombok.Getter;
import lombok.Setter;
import org.a8043.cwaFX.components.MaterialButton;

public class NotificationController {
    private Window window;
    @Getter
    private final Region node;
    @Getter
    private final NotificationLocation location;
    private PauseTransition timer;
    private AnimationFX animation;
    @Setter
    @Getter
    private Runnable onClose;
    private boolean closed = false;
    private boolean finished;

    NotificationController(Window window, Region node, NotificationLocation location, PauseTransition timer) {
        this.window = window;
        this.node = node;
        this.location = location;
        this.timer = timer;
    }

    void play(AnimationFX animation) {
        stopAnimation();
        this.animation = animation;
        animation.play();
    }

    private void stopAnimation() {
        if (animation != null) {
            animation.setOnFinished(null);
            animation.stop();
            animation = null;
        }
    }

    private void stopTimer() {
        if (timer != null) {
            timer.setOnFinished(null);
            timer.stop();
            timer = null;
        }
    }

    private void notifyClose() {
        Runnable callback = onClose;
        onClose = null;
        if (callback != null) callback.run();
    }

    public void close() {
        Window.requireFxThread();
        if (closed) {
            return;
        }
        closed = true;
        stopTimer();
        stopAnimation();
        window.removeNotification(this);
        notifyClose();
    }

    void dispose() {
        boolean notify = !closed;
        closed = true;
        finishClose();
        if (notify) notifyClose();
    }

    void finishClose() {
        if (finished) return;
        finished = true;
        stopTimer();
        stopAnimation();
        ((MaterialButton) node.getProperties().get("closeButton")).setOnAction(null);
        window.forgetNotification(this);
        window = null;
    }
}
