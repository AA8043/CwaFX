package org.a8043.cwaFX.userEvent;

import lombok.AllArgsConstructor;
import org.a8043.cwaFX.CwaFX;

@AllArgsConstructor
public class EventPublisher {
    private final CwaFX cwaFX;

    /**
     * Synchronously dispatches an event to handlers and event streams matching its concrete class.
     * Handlers run on the publishing thread unless annotated with
     * {@link org.a8043.cwaFX.annotations.bean.OnFXThread}; such handlers run on the FX
     * thread and the publisher waits for them. Streams are notified after the annotation
     * handlers and can select their delivery thread per subscription.
     *
     * @param event the event to publish
     * @throws RuntimeException if dispatch or a handler fails, aborting remaining dispatch;
     *         checked handler exceptions are wrapped in {@link IllegalStateException}
     */
    public void publish(Event event) {
        cwaFX.notifyEvent(new UserEventWrapper(event));
    }
}
