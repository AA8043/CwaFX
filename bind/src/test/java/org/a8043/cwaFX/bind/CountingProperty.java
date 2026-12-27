package org.a8043.cwaFX.bind;

import javafx.beans.InvalidationListener;
import javafx.beans.property.SimpleObjectProperty;

final class CountingProperty<T> extends SimpleObjectProperty<T> {
    private int listeners;

    CountingProperty(T value) {
        super(value);
    }

    @Override
    public void addListener(InvalidationListener listener) {
        super.addListener(listener);
        listeners++;
    }

    @Override
    public void removeListener(InvalidationListener listener) {
        super.removeListener(listener);
        listeners--;
    }

    int listeners() {
        return listeners;
    }
}
