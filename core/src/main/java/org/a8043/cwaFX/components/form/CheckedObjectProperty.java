package org.a8043.cwaFX.components.form;

import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.beans.value.WeakChangeListener;

import java.util.Objects;
import java.util.function.Consumer;

/**
 * Validates proposed values before publishing them. An invalid update from a bound source removes the binding and
 * preserves the last valid value.
 *
 * @param <T> the property value type
 */
final class CheckedObjectProperty<T> extends SimpleObjectProperty<T> {
    private final Consumer<T> check;
    private ObservableValue<? extends T> source;
    private boolean updating;
    private final ChangeListener<T> sourceListener = (_, _, value) -> {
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

    /**
     * Sets a value after running the configured check.
     *
     * @param value the proposed value
     * @throws IllegalStateException if the property is bound
     */
    @Override public void set(T value) {
        if (isBound()) throw new IllegalStateException("A bound property cannot be set");
        check.accept(value);
        super.set(value);
    }

    /**
     * Binds the property after checking the source's current value.
     *
     * @param observable the source to observe
     * @throws NullPointerException if {@code observable} is {@code null}
     */
    @Override public void bind(ObservableValue<? extends T> observable) {
        Objects.requireNonNull(observable, "observable");
        if (source == observable) return;
        check.accept(observable.getValue());
        unbind();
        update(observable.getValue());
        source = observable;
        source.addListener(weakSourceListener);
    }

    /**
     * Detaches the bound source and retains the current value.
     */
    @Override public void unbind() {
        if (source != null) source.removeListener(weakSourceListener);
        source = null;
    }

    /** {@return whether this property has a bound source, except while applying a source update} */
    @Override public boolean isBound() { return source != null && !updating; }

    private void update(T value) {
        updating = true;
        try { set(value); }
        finally { updating = false; }
    }
}
