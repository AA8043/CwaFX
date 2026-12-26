package org.a8043.cwaFX.internal.stream;

import org.a8043.cwaFX.AppContext;
import org.a8043.cwaFX.userEvent.Event;
import org.a8043.cwaFX.userEvent.EventStream;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The framework's source for one injected event stream field.
 *
 * @param <E> the concrete event type
 * @hidden
 */
public final class EventSource<E extends Event> {
    private final Class<E> eventType;
    private final Stream.Lifetime lifetime = new Stream.Lifetime();
    private final List<Stream.Link<E>> links = new ArrayList<>();
    private final EventStream<E> stream;
    private boolean closed;

    public EventSource(Class<E> eventType, AppContext context) {
        this.eventType = eventType;
        this.stream = new Stream<>(this::attach, Set.of(lifetime), context);
    }

    public EventStream<E> stream() {
        return stream;
    }

    private void attach(Stream.Link<E> link) {
        synchronized (this) {
            if (closed || link.isClosed()) return;
            links.add(link);
        }
        link.onClose(() -> detach(link));
    }

    private synchronized void detach(Stream.Link<E> link) {
        links.remove(link);
    }

    public synchronized void collectDeliveries(Event event, List<Runnable> deliveries) {
        if (event.getClass() != eventType) return;
        E value = eventType.cast(event);
        for (Stream.Link<E> link : links) {
            deliveries.add(() -> link.dispatch(() -> link.next(value), false));
        }
    }

    /**
     * Marks subscribers cancelled now and defers cleanup until the container lock is released.
     */
    public synchronized void closeInto(List<Runnable> cleanup) {
        closed = true;
        links.clear();
        lifetime.closeInto(cleanup);
    }
}
