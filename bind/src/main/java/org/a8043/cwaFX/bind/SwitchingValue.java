package org.a8043.cwaFX.bind;

import javafx.beans.Observable;
import javafx.beans.value.ObservableListValue;
import javafx.beans.value.ObservableMapValue;
import javafx.beans.value.ObservableSetValue;
import javafx.beans.value.ObservableValue;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

final class SwitchingValue<S, T> extends DerivedValue<T> {
    private final ObservableValue<? extends S> root;
    private final Function<? super S, ? extends ObservableValue<? extends T>> selector;
    private final boolean trackContents;
    private final boolean selectOnNull;
    private ObservableValue<? extends T> active;

    SwitchingValue(ObservableValue<? extends S> root,
                   Function<? super S, ? extends ObservableValue<? extends T>> selector,
                   boolean trackContents) {
        this(root, selector, trackContents, false);
    }

    SwitchingValue(ObservableValue<? extends S> root,
                   Function<? super S, ? extends ObservableValue<? extends T>> selector,
                   boolean trackContents, boolean selectOnNull) {
        this.root = Objects.requireNonNull(root, "root");
        this.selector = Objects.requireNonNull(selector, "selector");
        this.trackContents = trackContents;
        this.selectOnNull = selectOnNull;
    }

    @Override
    protected T computeValue() {
        ObservableValue<? extends T> source = isObserving() ? active : selectSource();
        return source == null ? null : source.getValue();
    }

    @Override
    protected void startObserving() {
        active = selectSource();
        watchPath();
    }

    @Override
    protected void stopObserving() {
        active = null;
    }

    @Override
    protected void dependencyInvalidated(Observable source) {
        try {
            if (source == root) {
                active = null;
                try {
                    active = selectSource();
                } finally {
                    watchPath();
                }
            } else if (source == active && trackContents) {
                watchPath();
            }
        } finally {
            invalidate();
        }
    }

    private ObservableValue<? extends T> selectSource() {
        S value = root.getValue();
        return value == null && !selectOnNull ? null : selector.apply(value);
    }

    private void watchPath() {
        List<Observable> inputs = new ArrayList<>(3);
        inputs.add(root);
        if (active != null) {
            inputs.add(active);
            Observable contents = trackContents ? contentDependency(active) : null;
            if (contents != null) inputs.add(contents);
        }
        watch(inputs);
    }

    static Observable contentDependency(ObservableValue<?> source) {
        // JavaFX collection-valued properties already invalidate on content changes.
        if (source instanceof ObservableListValue<?> || source instanceof ObservableSetValue<?>
            || source instanceof ObservableMapValue<?, ?> || source instanceof ListValue<?, ?>
            || source instanceof SelectedListProperty<?>
            || source instanceof SwitchingValue<?, ?> selection && selection.trackContents) return null;
        return source.getValue() instanceof Observable contents ? contents : null;
    }
}
