package org.a8043.cwaFX.userEvent;

import java.time.Duration;

/**
 * Controls when a time-based event stream operator can emit a pending value.
 */
@FunctionalInterface
public interface Scheduler {
    /**
     * Schedules an action to run once after the delay. The scheduler chooses the thread
     * that runs the action. An event stream can then hand delivery off to the subscriber's
     * selected thread.
     *
     * <p>The handle must support cancellation from another thread and repeated calls to
     * {@link Subscription#close()}. Cancellation should prevent a pending action from
     * starting. An action already running can finish.
     *
     * @param delay  the non-null, non-negative delay
     * @param action the non-null action to run
     * @return the non-null handle used to cancel the scheduled action
     */
    Subscription schedule(Duration delay, Runnable action);
}
