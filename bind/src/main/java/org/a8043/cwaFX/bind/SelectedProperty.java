package org.a8043.cwaFX.bind;

import javafx.beans.property.Property;

/**
 * A selection whose writes are forwarded to the property on the current path.
 *
 * @param <T> the property value type
 */
public interface SelectedProperty<T> extends SelectionBuilder<T>, Property<T> {
    /**
     * Reads the property on the current path.
     *
     * @return the current value or null while the path is absent
     */
    @Override
    T getValue();

    /**
     * Writes to the current property.
     *
     * @param value the value to write
     * @throws IllegalStateException when the path is absent, disposed, or bound
     */
    @Override
    void setValue(T value);

    /**
     * Links two selected properties and follows their current paths.
     * @param peer the other selected property
     */
    default void bindBidirectional(SelectedProperty<T> peer) {
        bindBidirectional((Property<T>) peer);
    }
}
