package org.a8043.cwaFX.components.form;

import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.beans.value.WeakChangeListener;

import java.util.Objects;
import java.util.function.Consumer;

/** Configuration setters must validate before publishing, including property.set calls. */
final class CheckedObjectProperty<T> extends SimpleObjectProperty<T> {
    private final Consumer<T> check;
    private ObservableValue<? extends T> source;
    private boolean updating;
    private final ChangeListener<T> sourceListener = (observable, oldValue, value) -> {
        try {
            update(value);
        } catch (RuntimeException failure) {
            // Keep the last valid value, rather than expose an illegal bound configuration.
            unbind();
            throw failure;
        }
    };
    private final WeakChangeListener<T> weakSourceListener = new WeakChangeListener<>(sourceListener);

    CheckedObjectProperty(Object bean, String name, Consumer<T> check) {
        super(bean, name);
        this.check = check;
    }

    @Override public void set(T value) {
        if (isBound()) throw new IllegalStateException("A bound property cannot be set");
        check.accept(value);
        super.set(value);
    }

    @Override public void bind(ObservableValue<? extends T> observable) {
        Objects.requireNonNull(observable, "observable");
        if (source == observable) return;
        check.accept(observable.getValue());
        unbind();
        update(observable.getValue());
        source = observable;
        source.addListener(weakSourceListener);
    }

    @Override public void unbind() {
        if (source != null) source.removeListener(weakSourceListener);
        source = null;
    }

    @Override public boolean isBound() { return source != null && !updating; }

    private void update(T value) {
        updating = true;
        try { set(value); }
        finally { updating = false; }
    }
}
