package org.a8043.cwaFX.annotationHandlers;

import org.a8043.cwaFX.AppContext;
import org.a8043.cwaFX.CwaFX;
import org.a8043.cwaFX.events.Event;

import java.lang.annotation.Annotation;
import java.util.ServiceLoader;
import java.util.Set;

/**
 * Handles framework events for class-level annotations found during CwaFX package scanning.
 * CwaFX discovers implementations registered as {@link ServiceLoader} providers of this interface.
 *
 * @param <T> the annotation type handled by this extension
 * @see CwaFX#notifyEvent(Event)
 */
public interface AnnotationHandler<T extends Annotation> {
    /**
     * Handles a matching event for one annotation on a scanned class.
     * CwaFX invokes this method synchronously during event dispatch, in unspecified order
     * relative to other annotation callbacks.
     *
     * @param clazz      the scanned class carrying the annotation
     * @param annotation the matching annotation instance on {@code clazz}
     * @param event      the framework event being dispatched
     * @param context    the application context for the dispatch
     */
    void onEvent(Class<?> clazz, T annotation, Event event, AppContext context);

    /**
     * Declares the annotation type used to select callbacks. An annotation matches if its type
     * is assignable to the returned type.
     *
     * @return the annotation type handled by this extension
     */
    Class<T> getType();

    /**
     * Declares the event types handled by this extension, including their subclasses.
     * An event matches if its runtime class is assignable to any type in the returned set.
     * The framework may cache the matches for each runtime event class.
     *
     * @return the handled event types, or an empty set to receive no events. The default set
     *         contains only {@code Event.class}, which matches all framework events.
     */
    default Set<Class<? extends Event>> getEventTypes() {
        return Set.of(Event.class);
    }
}
