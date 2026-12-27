package org.a8043.cwaFX.bind;

import javafx.beans.property.Property;
import javafx.beans.value.ObservableValue;
import javafx.collections.ObservableList;

import java.util.*;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * Factories for composing JavaFX values and properties on their owning thread.
 */
public final class CwaBind {
    private CwaBind() {
    }

    /**
     * Starts a selection from an existing JavaFX observable value.
     *
     * @param source the initial value source
     * @param <T>    the value type
     * @return a binding to the source
     */
    public static <T> SelectionBuilder<T> select(ObservableValue<? extends T> source) {
        Objects.requireNonNull(source, "source");
        return ValueBindings.compute(source, source::getValue);
    }

    /**
     * Creates a binding with a fixed value, which may be null.
     *
     * @param value the constant value
     * @param <T> the value type
     * @return a binding to the constant value
     */
    public static <T> SelectionBuilder<T> constant(T value) {
        return ValueBindings.compute(List.of(), () -> value);
    }

    /**
     * Creates a binding whose value is null.
     *
     * @param <T> the value type
     * @return an empty binding
     */
    public static <T> SelectionBuilder<T> empty() {
        return constant(null);
    }

    /**
     * Wraps an existing property as a writable selection.
     *
     * @param property the property to wrap
     * @param <T> the value type
     * @return a writable binding to the property
     */
    public static <T> SelectedProperty<T> selected(Property<T> property) {
        return new WritableSelection<>(constant(Objects.requireNonNull(property, "property")),
            Function.identity(), null);
    }

    /**
     * Wraps an existing list property as a writable selection that observes list contents.
     *
     * @param property the property to wrap
     * @param <E> the element type
     * @return a writable binding to the list property
     */
    public static <E> SelectedListProperty<E> selectedList(Property<ObservableList<E>> property) {
        return new WritableListSelection<>(constant(Objects.requireNonNull(property, "property")), Function.identity());
    }

    /**
     * Uses the first non-null value in argument order, or null if none exists.
     *
     * @param sources the candidate values in priority order
     * @param <T> the value type
     * @return a binding to the first available value
     */
    @SafeVarargs
    public static <T> SelectionBuilder<T> merge(ObservableValue<? extends T>... sources) {
        List<ObservableValue<? extends T>> inputs = List.of(sources);
        return ValueBindings.compute(inputs, () -> {
            Set<ObservableValue<? extends T>> visited = Collections.newSetFromMap(new IdentityHashMap<>());
            for (ObservableValue<? extends T> input : inputs) {
                if (!visited.add(input)) continue;
                T value = input.getValue();
                if (value != null) return value;
            }
            return null;
        });
    }

    /**
     * Starts a selection from a list that can be mutated in place.
     *
     * @param list the list to observe
     * @param <E>  the element type
     * @return a binding that follows the list contents
     */
    public static <E> ListSelection<E, ObservableList<E>> list(ObservableList<E> list) {
        Objects.requireNonNull(list, "list");
        return new ListValue<>(ValueBindings.compute(List.of(), () -> list), true);
    }

    /**
     * Tracks the supplied list reference and its contents.
     *
     * @param source the observable list reference
     * @param <E>    the element type
     * @return a binding that follows the current list
     */
    public static <E> ListSelection<E, ObservableList<E>> selectList(
        ObservableValue<? extends ObservableList<E>> source) {
        return new ListValue<>(source, true);
    }

    /**
     * Observes the true branch when the condition is true and the false branch otherwise.
     *
     * @param condition the branch condition, where null selects the false branch
     * @param ifTrue    the source for a true condition
     * @param ifFalse   the source for a false or null condition
     * @param <T>       the common result type of the branches
     * @return a binding to the active branch
     */
    public static <T> SelectionBuilder<T> when(ObservableValue<Boolean> condition,
                                               ObservableValue<? extends T> ifTrue,
                                               ObservableValue<? extends T> ifFalse) {
        Objects.requireNonNull(ifTrue, "ifTrue");
        Objects.requireNonNull(ifFalse, "ifFalse");
        return new SwitchingValue<>(condition, value -> Boolean.TRUE.equals(value) ? ifTrue : ifFalse,
            false, true);
    }

    /**
     * An alias for {@link #when(ObservableValue, ObservableValue, ObservableValue)}.
     *
     * @param condition the branch condition
     * @param ifTrue    the true branch
     * @param ifFalse   the false branch
     * @param <T>       the common result type of the branches
     * @return a binding to the active branch
     */
    public static <T> SelectionBuilder<T> selectByCondition(ObservableValue<Boolean> condition,
                                                            ObservableValue<? extends T> ifTrue,
                                                            ObservableValue<? extends T> ifFalse) {
        return when(condition, ifTrue, ifFalse);
    }

    /**
     * Combines two values whenever both are non-null.
     *
     * @param first    the source for the first argument
     * @param second   the source for the second argument
     * @param combiner the function applied to the two values
     * @param <A>      the first input type
     * @param <B>      the second input type
     * @param <R>      the result type
     * @return a binding whose value is null if either input is null
     */
    public static <A, B, R> SelectionBuilder<R> combine(ObservableValue<? extends A> first,
                                                        ObservableValue<? extends B> second,
                                                        BiFunction<? super A, ? super B, ? extends R> combiner) {
        Objects.requireNonNull(combiner, "combiner");
        return ValueBindings.compute(List.of(first, second), () -> {
            A left = first.getValue();
            if (left == null) return null;
            B right = first == second ? sameValue(left) : second.getValue();
            return right == null ? null : combiner.apply(left, right);
        });
    }

    /**
     * Combines two values whenever both are non-null.
     *
     * @param first the first input
     * @param second the second input
     * @param combiner the function applied to both values
     * @param <A> the first input type
     * @param <B> the second input type
     * @param <R> the result type
     * @return a binding to the result
     */
    public static <A, B, R> SelectionBuilder<R> zip(ObservableValue<? extends A> first,
                                                    ObservableValue<? extends B> second,
                                                    BiFunction<? super A, ? super B, ? extends R> combiner) {
        return combine(first, second, combiner);
    }

    /**
     * Combines three values whenever all three are non-null.
     *
     * @param first the first input
     * @param second the second input
     * @param third the third input
     * @param combiner the function applied to the three values
     * @param <A> the first input type
     * @param <B> the second input type
     * @param <C> the third input type
     * @param <R> the result type
     * @return a binding to the result
     */
    public static <A, B, C, R> SelectionBuilder<R> combine(
        ObservableValue<? extends A> first, ObservableValue<? extends B> second, ObservableValue<? extends C> third,
        TriFunction<? super A, ? super B, ? super C, ? extends R> combiner) {
        Objects.requireNonNull(combiner, "combiner");
        return ValueBindings.compute(List.of(first, second, third), () -> {
            A left = first.getValue();
            if (left == null) return null;
            B middle = first == second ? sameValue(left) : second.getValue();
            if (middle == null) return null;
            C right;
            if (third == first) right = sameValue(left);
            else if (third == second) right = sameValue(middle);
            else right = third.getValue();
            return right == null ? null : combiner.apply(left, middle, right);
        });
    }

    /**
     * Combines the inputs in argument order once every input is non-null.
     *
     * @param combiner the function applied to the immutable list of current values
     * @param sources the input sources
     * @param <T> the common input type
     * @param <R> the result type
     * @return a binding to the result
     */
    @SafeVarargs
    public static <T, R> SelectionBuilder<R> combine(Function<? super List<T>, ? extends R> combiner,
                                                     ObservableValue<? extends T>... sources) {
        return combine(List.of(sources), combiner);
    }

    /**
     * Combines an ordered list of values once every input is non-null.
     *
     * @param sources  the sources in argument order, including any repeated sources
     * @param combiner the function applied to the immutable list of current input values
     * @param <T>      the common input type
     * @param <R>      the result type
     * @return a binding whose value is null if any input is null
     */
    public static <T, R> SelectionBuilder<R> combine(List<? extends ObservableValue<? extends T>> sources,
                                                     Function<? super List<T>, ? extends R> combiner) {
        List<? extends ObservableValue<? extends T>> inputs = List.copyOf(sources);
        Objects.requireNonNull(combiner, "combiner");
        return ValueBindings.compute(inputs, () -> {
            List<T> values = new ArrayList<>(inputs.size());
            var valuesByInput = new IdentityHashMap<ObservableValue<? extends T>, T>();
            for (ObservableValue<? extends T> input : inputs) {
                T value = valuesByInput.computeIfAbsent(input, ObservableValue::getValue);
                if (value == null) return null;
                values.add(value);
            }
            return combiner.apply(Collections.unmodifiableList(values));
        });
    }

    /**
     * An alias for {@link #combine(ObservableValue, ObservableValue, BiFunction)}.
     *
     * @param first    the source for the first argument
     * @param second   the source for the second argument
     * @param combiner the function applied to the two values
     * @param <A>      the first input type
     * @param <B>      the second input type
     * @param <R>      the result type
     * @return a binding to the combined result
     */
    public static <A, B, R> SelectionBuilder<R> combineLatest(ObservableValue<? extends A> first,
                                                              ObservableValue<? extends B> second,
                                                              BiFunction<? super A, ? super B, ? extends R> combiner) {
        return combine(first, second, combiner);
    }

    /**
     * An alias for {@link #combine(List, Function)}.
     *
     * @param sources  the sources in argument order
     * @param combiner the function applied to their current values
     * @param <T>      the common input type
     * @param <R>      the result type
     * @return a binding to the combined result
     */
    public static <T, R> SelectionBuilder<R> combineLatest(List<? extends ObservableValue<? extends T>> sources,
                                                           Function<? super List<T>, ? extends R> combiner) {
        return combine(sources, combiner);
    }

    /**
     * Links a selected property to a JavaFX peer with path-aware synchronization.
     *
     * @param selected the selection whose inner property supplies the initial value
     * @param peer     the property to synchronize
     * @param <T>      the property value type
     */
    public static <T> void bindBidirectional(SelectedProperty<T> selected, Property<T> peer) {
        selected.bindBidirectional(peer);
    }

    /**
     * Removes a path-aware link to a JavaFX peer.
     *
     * @param selected the selected property
     * @param peer     the linked property
     * @param <T>      the property value type
     */
    public static <T> void unbindBidirectional(SelectedProperty<T> selected, Property<T> peer) {
        selected.unbindBidirectional(peer);
    }

    @SuppressWarnings("unchecked")
    private static <T> T sameValue(Object value) {
        // The two inputs have the same observable instance, which is a source for both types.
        return (T) value;
    }
}
