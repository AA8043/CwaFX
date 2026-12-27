package org.a8043.cwaFX.bind;

import javafx.beans.Observable;
import javafx.beans.value.ObservableValue;

import java.util.*;
import java.util.function.BiFunction;
import java.util.function.Function;

final class ElementValue<E, L extends List<E>, D, R> extends DerivedValue<R> {
    private final ObservableValue<L> source;
    private final Function<? super E, ? extends D> selector;
    private final Function<? super D, ? extends List<? extends Observable>> dependencies;
    private final BiFunction<? super L, Function<E, D>, ? extends R> calculation;
    private Map<E, D> selected = new IdentityHashMap<>();

    ElementValue(ObservableValue<L> source, Function<? super E, ? extends D> selector,
                 Function<? super D, ? extends List<? extends Observable>> dependencies,
                 BiFunction<? super L, Function<E, D>, ? extends R> calculation) {
        this.source = source;
        this.selector = Objects.requireNonNull(selector, "selector");
        this.dependencies = dependencies;
        this.calculation = calculation;
    }

    @Override
    protected R computeValue() {
        L list = source.getValue();
        return calculation.apply(list, isObserving() ? selected::get : this::select);
    }

    @Override
    protected void startObserving() {
        watchElements();
    }

    @Override
    protected void stopObserving() {
        selected.clear();
    }

    @Override
    protected void dependencyInvalidated(Observable input) {
        try {
            if (input == source) watchElements();
        } finally {
            invalidate();
        }
    }

    private D select(E item) {
        return item == null ? null : selector.apply(item);
    }

    private void watchElements() {
        List<Observable> inputs = new ArrayList<>();
        inputs.add(source);
        Map<E, D> current = new IdentityHashMap<>();
        try {
            L list = source.getValue();
            if (list != null) {
                for (E item : list) {
                    if (current.containsKey(item)) continue;
                    D dependency = selected.containsKey(item) ? selected.get(item) : select(item);
                    current.put(item, dependency);
                    if (dependency != null) {
                        for (Observable input : dependencies.apply(dependency)) {
                            if (input != null) inputs.add(input);
                        }
                    }
                }
            }
        } finally {
            selected = current;
            watch(inputs);
        }
    }
}
