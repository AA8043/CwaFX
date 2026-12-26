package org.a8043.cwaFX.userEvent;

import org.a8043.cwaFX.CwaFX.EventSubscription;

/**
 * A handle for cancelling a subscription or scheduled stream action. Cancellation
 * releases resources associated with that handle, such as listeners, timers and
 * unfinished work.
 */
@FunctionalInterface
public interface Subscription extends EventSubscription {
    /**
     * Cancels pending delivery without invoking a terminal callback. This method can be
     * called more than once and from any thread. A callback already running may finish.
     */
    @Override
    void close();
}
