package org.a8043.cwaFX.components.form;

import javafx.event.Event;
import javafx.event.EventTarget;
import javafx.event.EventType;

import java.util.Map;

/**
 * JavaFX event carrying a snapshot of the field values accepted by a synchronous form submission.
 */
public class FormSubmitEvent extends Event {
    /** The event type dispatched when synchronous form validation succeeds. */
    public static final EventType<FormSubmitEvent> FORM_SUBMIT = new EventType<>(Event.ANY, "FORM_SUBMIT");
    private final FormSnapshot snapshot;

    /**
     * Creates a submission event containing unnamed values in the supplied order.
     *
     * @param source the event source
     * @param target the event target
     * @param values the submitted values, or {@code null} for an empty snapshot
     */
    public FormSubmitEvent(Object source, EventTarget target, Object[] values) {
        super(source, target, FORM_SUBMIT);
        this.snapshot = FormSnapshot.of(values);
    }

    // Different arity keeps the existing constructor unambiguous for a null array.
    FormSubmitEvent(Form source, FormSnapshot snapshot) {
        super(source, source, FORM_SUBMIT);
        this.snapshot = snapshot;
    }

    /** {@return the snapshot associated with this event} */
    public FormSnapshot getSnapshot() { return snapshot;
    }

    /** {@return a new array of submitted values in item order} */
    public Object[] getValues() { return snapshot.getValues();
    }

    /** {@return an unmodifiable map of submitted values for the named fields} */
    public Map<String, Object> getNamedValues() {
        return snapshot.getNamedValues();
    }

    /**
     * {@return the submitted value of the named field, which may be {@code null}}
     *
     * @param name the field name
     * @throws IllegalArgumentException if there is no field with that name
     */
    public Object getValue(String name) { return snapshot.getValue(name);
    }

    /**
     * {@return the submitted value at the specified index, which may be {@code null}}
     *
     * @param index the zero-based field index
     * @throws IndexOutOfBoundsException if the index is outside the snapshot
     */
    public Object getValue(int index) {
        return snapshot.getValue(index);
    }
}
