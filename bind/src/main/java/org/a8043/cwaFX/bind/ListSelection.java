package org.a8043.cwaFX.bind;

import javafx.beans.Observable;
import javafx.beans.value.ObservableValue;

import java.util.*;
import java.util.function.*;

/**
 * A list binding with operations over ordered elements. A null list is treated as empty by these operations.
 *
 * @param <E> the element type
 * @param <L> the concrete list type
 */
public interface ListSelection<E, L extends List<E>> extends SelectionBuilder<L> {
    /**
     * Observes dependencies extracted from each non-null element, using JavaFX's extractor convention.
     *
     * @param extractor the function selecting the dependencies of an element
     * @return a list binding that also invalidates when an element's dependencies change
     */
    default ListSelection<E, L> observeElements(Function<? super E, ? extends Observable[]> extractor) {
        return new ListValue<>(new ElementValue<>(this, extractor, Arrays::asList, (list, dependencies) -> list), false);
    }

    /**
     * Creates an immutable snapshot of mapped elements, including any null results.
     *
     * @param mapper the function applied to each element
     * @param <R>    the mapped element type
     * @return a binding that produces the snapshot
     */
    default <R> ListSelection<R, List<R>> mapElements(Function<? super E, ? extends R> mapper) {
        Objects.requireNonNull(mapper, "mapper");
        return new ListValue<>(ValueBindings.compute(this, () -> mapList(elements(), mapper)), false);
    }

    /**
     * Observes each selected element value and maps the list to an immutable snapshot of their values.
     *
     * @param selector the function selecting an observable value for each non-null element
     * @param <R>      the selected value type
     * @return a binding that produces the snapshot
     */
    default <R> ListSelection<R, List<R>> mapObservableElements(
        Function<? super E, ? extends ObservableValue<? extends R>> selector) {
        return new ListValue<>(new ElementValue<>(this, selector, List::of,
            (list, observables) -> mapList(orEmpty(list), item -> {
                ObservableValue<? extends R> observable = observables.apply(item);
                return observable == null ? null : observable.getValue();
            })), false);
    }

    /**
     * Creates an immutable snapshot containing the elements accepted by the predicate, in list order.
     *
     * @param predicate the test for retaining an element
     * @return a binding that produces the filtered snapshot
     */
    default ListSelection<E, List<E>> filterElements(Predicate<? super E> predicate) {
        Objects.requireNonNull(predicate, "predicate");
        return new ListValue<>(ValueBindings.compute(this, () -> {
            List<E> result = new ArrayList<>();
            for (E item : elements()) {
                if (predicate.test(item)) result.add(item);
            }
            return Collections.unmodifiableList(result);
        }), false);
    }

    /**
     * Tests whether every element matches, including when the list is empty.
     *
     * @param predicate the test applied to each element
     * @return a binding to the test result
     */
    default SelectionBuilder<Boolean> allMatch(Predicate<? super E> predicate) {
        Objects.requireNonNull(predicate, "predicate");
        return ValueBindings.compute(this, () -> elements().stream().allMatch(predicate));
    }

    /**
     * Tests whether at least one element matches.
     *
     * @param predicate the test applied to each element
     * @return a binding to the test result
     */
    default SelectionBuilder<Boolean> anyMatch(Predicate<? super E> predicate) {
        Objects.requireNonNull(predicate, "predicate");
        return ValueBindings.compute(this, () -> elements().stream().anyMatch(predicate));
    }

    /**
     * Tests whether no element matches.
     *
     * @param predicate the test applied to each element
     * @return a binding to the test result
     */
    default SelectionBuilder<Boolean> noneMatch(Predicate<? super E> predicate) {
        Objects.requireNonNull(predicate, "predicate");
        return ValueBindings.compute(this, () -> elements().stream().noneMatch(predicate));
    }

    /**
     * Reduces from the first element in list order, returning null for an empty list.
     *
     * @param reducer the function combining the current result with the next element
     * @return a binding to the reduced value
     */
    default SelectionBuilder<E> reduce(BinaryOperator<E> reducer) {
        Objects.requireNonNull(reducer, "reducer");
        return ValueBindings.compute(this, () -> {
            var iterator = elements().iterator();
            if (!iterator.hasNext()) return null;
            E result = iterator.next();
            while (iterator.hasNext()) result = reducer.apply(result, iterator.next());
            return result;
        });
    }

    /**
     * Folds in list order, requesting a fresh initial value for each evaluation.
     *
     * @param seed        the initial value factory
     * @param accumulator the function combining the accumulated result with the next element
     * @param <R>         the result type
     * @return a binding to the accumulated result
     */
    default <R> SelectionBuilder<R> fold(Supplier<? extends R> seed,
                                         BiFunction<? super R, ? super E, ? extends R> accumulator) {
        Objects.requireNonNull(seed, "seed");
        Objects.requireNonNull(accumulator, "accumulator");
        return ValueBindings.compute(this, () -> {
            R result = seed.get();
            for (E item : elements()) result = accumulator.apply(result, item);
            return result;
        });
    }

    private List<E> elements() {
        return orEmpty(getValue());
    }

    private static <E> List<E> orEmpty(List<E> list) {
        return list == null ? List.of() : list;
    }

    private static <E, R> List<R> mapList(List<E> list, Function<? super E, ? extends R> mapper) {
        List<R> result = new ArrayList<>(list.size());
        for (E item : list) result.add(mapper.apply(item));
        return Collections.unmodifiableList(result);
    }
}
