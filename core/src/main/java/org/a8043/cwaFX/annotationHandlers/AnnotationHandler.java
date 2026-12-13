package org.a8043.cwaFX.annotationHandlers;

import org.a8043.cwaFX.AppContext;
import org.a8043.cwaFX.events.Event;

import java.lang.annotation.Annotation;
import java.util.Set;

public interface AnnotationHandler<T extends Annotation> {
    void onEvent(Class<?> clazz, T annotation, Event event, AppContext context);

    Class<T> getType();

    /** Declares the event types handled by this extension, including their subclasses. */
    default Set<Class<? extends Event>> getEventTypes() {
        return Set.of(Event.class);
    }
}
