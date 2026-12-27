package org.a8043.cwaFX.bind;

import javafx.beans.Observable;
import javafx.beans.value.ObservableValue;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

final class ValueBindings {
    private ValueBindings() {
    }

    static <T> SelectionBuilder<T> compute(Observable input, Supplier<? extends T> calculation) {
        return compute(List.of(input), calculation);
    }

    static <T> SelectionBuilder<T> compute(List<? extends Observable> inputs, Supplier<? extends T> calculation) {
        return new DerivedValue<>() {
            @Override
            protected T computeValue() {
                return calculation.get();
            }

            @Override
            protected void startObserving() {
                watch(inputs);
            }
        };
    }

    static <T> SelectionBuilder<T> filter(ObservableValue<T> source, Predicate<? super T> predicate) {
        Objects.requireNonNull(predicate, "predicate");
        DerivedValue<T> filtered = new DerivedValue<>() {
            private T accepted;

            @Override
            protected T computeValue() {
                return accepted;
            }

            @Override
            protected void startObserving() {
                watch(List.of(source));
                dependencyInvalidated(source);
            }

            @Override
            protected void dependencyInvalidated(Observable ignored) {
                T candidate = source.getValue();
                if (candidate != null && predicate.test(candidate)) {
                    accepted = candidate;
                    invalidate();
                }
            }

            @Override
            protected void stopObserving() {
                accepted = null;
            }
        };
        filtered.holdObservation();
        return filtered;
    }

    static <T> SelectionBuilder<T> distinct(ObservableValue<T> source) {
        return new DerivedValue<>() {
            private T previous;

            @Override
            protected T computeValue() {
                return isObserving() ? previous : source.getValue();
            }

            @Override
            protected void startObserving() {
                watch(List.of(source));
                previous = source.getValue();
            }

            @Override
            protected void dependencyInvalidated(Observable ignored) {
                T current = source.getValue();
                if (!Objects.equals(previous, current)) {
                    previous = current;
                    invalidate();
                }
            }

            @Override
            protected void stopObserving() {
                previous = null;
            }
        };
    }

    static <T> SelectionBuilder<T> tap(ObservableValue<T> source, Consumer<? super T> action) {
        Objects.requireNonNull(action, "action");
        return new DerivedValue<>() {
            private T previous;

            @Override
            protected T computeValue() {
                return source.getValue();
            }

            @Override
            protected void startObserving() {
                watch(List.of(source));
                previous = source.getValue();
            }

            @Override
            protected void dependencyInvalidated(Observable ignored) {
                try {
                    T current = source.getValue();
                    T before = previous;
                    previous = current;
                    if (current != null && !Objects.equals(current, before)) action.accept(current);
                } finally {
                    invalidate();
                }
            }

            @Override
            protected void stopObserving() {
                previous = null;
            }
        };
    }
}
