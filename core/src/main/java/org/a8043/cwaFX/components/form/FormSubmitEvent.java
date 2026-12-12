package org.a8043.cwaFX.components.form;

import javafx.event.Event;
import javafx.event.EventTarget;
import javafx.event.EventType;

import java.util.Map;

public class FormSubmitEvent extends Event {
    public static final EventType<FormSubmitEvent> FORM_SUBMIT = new EventType<>(Event.ANY, "FORM_SUBMIT");
    private final FormSnapshot snapshot;

    public FormSubmitEvent(Object source, EventTarget target, Object[] values) {
        super(source, target, FORM_SUBMIT);
        this.snapshot = FormSnapshot.of(values);
    }

    // Different arity keeps the existing constructor unambiguous for a null array.
    FormSubmitEvent(Form source, FormSnapshot snapshot) {
        super(source, source, FORM_SUBMIT);
        this.snapshot = snapshot;
    }

    public FormSnapshot getSnapshot() { return snapshot; }
    public Object[] getValues() { return snapshot.getValues(); }

    public Map<String, Object> getNamedValues() {
        return snapshot.getNamedValues();
    }
    public Object getValue(String name) { return snapshot.getValue(name); }

    public Object getValue(int index) {
        return snapshot.getValue(index);
    }
}
