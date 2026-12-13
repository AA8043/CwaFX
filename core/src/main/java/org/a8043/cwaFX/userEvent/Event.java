package org.a8043.cwaFX.userEvent;

import org.a8043.cwaFX.annotations.bean.OnEvent;

/**
 * Base class for application-defined events.
 * Extend this class to carry event data and publish instances through {@link EventPublisher#publish(Event)}.
 * Handlers annotated with {@link OnEvent} match the event's concrete class.
 */
public abstract class Event {
}
