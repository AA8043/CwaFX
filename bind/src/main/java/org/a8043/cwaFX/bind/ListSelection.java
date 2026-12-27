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
     * Binds to the number of elements in the current list.
     *
     * @return the list size binding
     */
    default SelectionBuilder<Integer> size() {
        return ValueBindings.compute(this, () -> elements().size());
    }

    /**
     * Binds to whether the current list is empty.
     *
     * @return the emptiness binding
     */
    default SelectionBuilder<Boolean> isEmpty() {
        return ValueBindings.compute(this, () -> elements().isEmpty());
    }

    /**
     * Binds to the first element, or null when the list is empty.
     *
     * @return the first element binding
     */
    default SelectionBuilder<E> first() {
        return elementAt(0);
    }

    /**
     * Binds to the last element, or null when the list is empty.
     *
     * @return the last element binding
     */
    default SelectionBuilder<E> last() {
        return ValueBindings.compute(this, () -> {
            List<E> list = elements();
            return list.isEmpty() ? null : list.getLast();
        });
    }

    /**
     * Binds to the first matching element, or null when the search finds no element.
     *
     * @param predicate the test applied in list order
     * @return the first matching element binding
     */
    default SelectionBuilder<E> findFirst(Predicate<? super E> predicate) {
        Objects.requireNonNull(predicate, "predicate");
        return ValueBindings.compute(this, () -> {
            for (E item : elements()) {
                if (predicate.test(item)) return item;
            }
            return null;
        });
    }

    /**
     * Binds to whether the current list contains the supplied value.
     *
     * @param value the element to look for
     * @return the containment binding
     */
    default SelectionBuilder<Boolean> contains(Object value) {
        return indexOf(value).map(index -> index >= 0);
    }

    /**
     * Binds to the first index of the value, or -1 when it is absent.
     *
     * @param value the element to look for
     * @return the index binding
     */
    default SelectionBuilder<Integer> indexOf(Object value) {
        return ValueBindings.compute(this, () -> {
            int index = 0;
            for (E item : elements()) {
                if (Objects.equals(value, item)) return index;
                index++;
            }
            return -1;
        });
    }

    /**
     * Binds to the element at the requested index, or null when the index is out of bounds.
     *
     * @param index the zero-based index
     * @return the element binding
     */
    default SelectionBuilder<E> elementAt(int index) {
        return ValueBindings.compute(this, () -> {
            List<E> list = elements();
            return index < 0 || index >= list.size() ? null : list.get(index);
        });
    }

    /**
     * Sorts comparable elements in natural order with nulls last.
     *
     * @return a binding to the sorted snapshot
     */
    default ListSelection<E, List<E>> sorted() {
        return sorted(Comparator.nullsLast(ListSelection::compareNaturally));
    }

    /**
     * Produces a stably sorted snapshot using the supplied comparator.
     *
     * @param comparator the order to apply
     * @return a binding to the sorted snapshot
     */
    default ListSelection<E, List<E>> sorted(Comparator<? super E> comparator) {
        Objects.requireNonNull(comparator, "comparator");
        return snapshot(() -> {
            List<E> result = new ArrayList<>(elements());
            result.sort(comparator);
            return result;
        });
    }

    /**
     * Sorts by the extracted keys in natural order with null keys last.
     *
     * @param keyMapper the function extracting each element's sort key
     * @param <K> the key type
     * @return a binding to the sorted snapshot
     */
    default <K extends Comparable<? super K>> ListSelection<E, List<E>> sortedBy(
        Function<? super E, ? extends K> keyMapper) {
        return sorted(Comparator.comparing(keyMapper, Comparator.nullsLast(Comparator.naturalOrder())));
    }

    /**
     * Retains the first occurrence of each distinct element in list order.
     *
     * @return a binding to the snapshot of distinct elements
     */
    default ListSelection<E, List<E>> distinct() {
        return snapshot(() -> new ArrayList<>(new LinkedHashSet<>(elements())));
    }

    /**
     * Retains at most the first count elements.
     *
     * @param count the maximum number of elements to retain
     * @return a binding to the snapshot of the prefix
     * @throws IllegalArgumentException if count is negative
     */
    default ListSelection<E, List<E>> take(int count) {
        requireNonNegative(count);
        return snapshot(() -> {
            List<E> list = elements();
            return new ArrayList<>(list.subList(0, Math.min(count, list.size())));
        });
    }

    /**
     * Skips the first count elements, or all elements when the list is shorter.
     *
     * @param count the number of elements to skip
     * @return a binding to the snapshot of the remaining elements
     * @throws IllegalArgumentException if count is negative
     */
    default ListSelection<E, List<E>> skip(int count) {
        requireNonNegative(count);
        return snapshot(() -> {
            List<E> list = elements();
            return new ArrayList<>(list.subList(Math.min(count, list.size()), list.size()));
        });
    }

    /**
     * Flattens the mapped iterables in order, treating a null iterable as empty.
     *
     * @param mapper the function mapping each element to an iterable
     * @param <R> the output element type
     * @return a binding to the flattened snapshot
     */
    default <R> ListSelection<R, List<R>> flatMapElements(
        Function<? super E, ? extends Iterable<? extends R>> mapper) {
        Objects.requireNonNull(mapper, "mapper");
        return snapshot(() -> {
            List<R> result = new ArrayList<>();
            for (E item : elements()) {
                Iterable<? extends R> mapped = mapper.apply(item);
                if (mapped != null) mapped.forEach(result::add);
            }
            return result;
        });
    }

    /**
     * An alias for {@link #flatMapElements(Function)}.
     *
     * @param mapper the function mapping each element to an iterable
     * @param <R> the output element type
     * @return a binding to the flattened snapshot
     */
    default <R> ListSelection<R, List<R>> concatMap(Function<? super E, ? extends Iterable<? extends R>> mapper) {
        return flatMapElements(mapper);
    }

    /**
     * Produces an immutable set snapshot in first occurrence order.
     *
     * @return a binding to the set snapshot
     */
    default SelectionBuilder<Set<E>> toSet() {
        return ValueBindings.compute(this, () -> Collections.unmodifiableSet(new LinkedHashSet<>(elements())));
    }

    /**
     * Produces an immutable map snapshot, throwing when more than one element maps to a key.
     *
     * @param keyMapper the function selecting each key
     * @param valueMapper the function selecting each value
     * @param <K> the key type
     * @param <V> the value type
     * @return a binding to the map snapshot
     * @throws IllegalStateException during evaluation if an input has duplicate keys
     */
    default <K, V> SelectionBuilder<Map<K, V>> toMap(Function<? super E, ? extends K> keyMapper,
                                                    Function<? super E, ? extends V> valueMapper) {
        return toMap(keyMapper, valueMapper, (previous, next) -> {
            throw new IllegalStateException("Duplicate map key");
        });
    }

    /**
     * Produces an immutable map snapshot, resolving repeated keys in encounter order.
     *
     * @param keyMapper the function selecting each key
     * @param valueMapper the function selecting each value
     * @param mergeValues the function combining the previous value with the next value
     * @param <K> the key type
     * @param <V> the value type
     * @return a binding to the map snapshot
     */
    default <K, V> SelectionBuilder<Map<K, V>> toMap(Function<? super E, ? extends K> keyMapper,
                                                    Function<? super E, ? extends V> valueMapper,
                                                    BinaryOperator<V> mergeValues) {
        Objects.requireNonNull(keyMapper, "keyMapper");
        Objects.requireNonNull(valueMapper, "valueMapper");
        Objects.requireNonNull(mergeValues, "mergeValues");
        return ValueBindings.compute(this, () -> {
            Map<K, V> result = new LinkedHashMap<>();
            for (E item : elements()) {
                K key = keyMapper.apply(item);
                V value = valueMapper.apply(item);
                if (result.containsKey(key)) value = mergeValues.apply(result.get(key), value);
                result.put(key, value);
            }
            return Collections.unmodifiableMap(result);
        });
    }

    /**
     * Binds to the least element under the comparator, or null when empty.
     *
     * @param comparator the order used to find the least element
     * @return the minimum element binding
     */
    default SelectionBuilder<E> min(Comparator<? super E> comparator) {
        Objects.requireNonNull(comparator, "comparator");
        return ValueBindings.compute(this, () -> {
            List<E> list = elements();
            return list.isEmpty() ? null : Collections.min(list, comparator);
        });
    }

    /**
     * Binds to the greatest element under the comparator, or null when empty.
     *
     * @param comparator the order used to find the greatest element
     * @return the maximum element binding
     */
    default SelectionBuilder<E> max(Comparator<? super E> comparator) {
        Objects.requireNonNull(comparator, "comparator");
        return min(comparator.reversed());
    }

    /**
     * Binds to the sum of the mapped values, or zero when empty.
     *
     * @param mapper the function selecting a number for each element
     * @return the sum binding
     */
    default SelectionBuilder<Double> sum(ToDoubleFunction<? super E> mapper) {
        Objects.requireNonNull(mapper, "mapper");
        return ValueBindings.compute(this, () -> elements().stream().mapToDouble(mapper).sum());
    }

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

    private <R> ListSelection<R, List<R>> snapshot(Supplier<List<R>> calculation) {
        return new ListValue<>(ValueBindings.compute(this, () -> Collections.unmodifiableList(calculation.get())), false);
    }

    private static void requireNonNegative(int count) {
        if (count < 0) throw new IllegalArgumentException("The count must be non-negative");
    }

    @SuppressWarnings("unchecked")
    private static <E> int compareNaturally(E first, E second) {
        return ((Comparable<? super E>) first).compareTo(second);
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
