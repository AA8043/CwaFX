package org.a8043.cwaFX.annotations.bean;

import org.a8043.cwaFX.userEvent.Event;
import org.a8043.cwaFX.userEvent.EventStream;

import java.lang.annotation.*;

/**
 * Injects an {@link EventStream} into a managed bean before its initializer runs.
 * Place this annotation on a non-static, non-final field declared directly in the bean.
 * The field's type argument must be the specified event class or one of its
 * {@link Event} superclasses. The stream delivers events matching the specified concrete
 * class after ordinary {@link OnEvent} handlers have run.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface OnEventStream {
    /**
     * @return the concrete event class delivered to the stream
     */
    Class<? extends Event> value();
}
