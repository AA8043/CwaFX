package org.a8043.cwaFX.bind;

import javafx.beans.Observable;
import javafx.beans.value.ObservableValue;

import java.util.List;
import java.util.Objects;

final class ListValue<E, L extends List<E>> extends DerivedValue<L> implements ListSelection<E, L> {
    private final ObservableValue<? extends L> source;
    private final boolean trackContents;

    ListValue(ObservableValue<? extends L> source, boolean trackContents) {
        this.source = Objects.requireNonNull(source, "source");
        this.trackContents = trackContents;
    }

    @Override
    protected L computeValue() {
        return source.getValue();
    }

    @Override
    protected void startObserving() {
        watchList();
    }

    @Override
    protected void dependencyInvalidated(Observable input) {
        try {
            if (input == source && trackContents) watchList();
        } finally {
            invalidate();
        }
    }

    private void watchList() {
        Observable contents = trackContents ? SwitchingValue.contentDependency(source) : null;
        watch(contents == null ? List.of(source) : List.of(source, contents));
    }
}
