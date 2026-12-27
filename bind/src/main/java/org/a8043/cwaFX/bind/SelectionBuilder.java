package org.a8043.cwaFX.bind;

import javafx.beans.binding.Binding;
import javafx.beans.property.Property;
import javafx.beans.value.ObservableValue;
import javafx.collections.ObservableList;
import javafx.collections.ObservableMap;
import javafx.collections.ObservableSet;
import javafx.util.Subscription;

import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.function.*;

/**
 * A JavaFX binding that can be observed directly and composed into another binding.
 *
 * @param <T> the value type
 */
public interface SelectionBuilder<T> extends Binding<T>, AutoCloseable {
    /** Releases this binding in the same way as {@link #dispose()}. */
    @Override
    default void close() {
        dispose();
    }
    @Override
    default <R> SelectionBuilder<R> map(Function<? super T, ? extends R> mapper) {
        Objects.requireNonNull(mapper, "mapper");
        return ValueBindings.compute(this, () -> {
            T value = getValue();
            return value == null ? null : mapper.apply(value);
        });
    }

    /**
     * Evaluates a predicate for each non-null input.
     *
     * @param mapper the predicate to evaluate
     * @return a binding to the boxed boolean result, or null for a null input
     */
    default SelectionBuilder<Boolean> mapToBoolean(Predicate<? super T> mapper) {
        Objects.requireNonNull(mapper, "mapper");
        return map(mapper::test);
    }

    /**
     * Maps a non-null input to an integer.
     *
     * @param mapper the integer transformation
     * @return a binding to the boxed integer result, or null for a null input
     */
    default SelectionBuilder<Integer> mapToInt(ToIntFunction<? super T> mapper) {
        Objects.requireNonNull(mapper, "mapper");
        return map(mapper::applyAsInt);
    }

    /**
     * Maps a non-null input to a boxed long, or returns null for a null input.
     *
     * @param mapper the long transformation
     * @return a binding to the transformed value
     */
    default SelectionBuilder<Long> mapToLong(ToLongFunction<? super T> mapper) {
        Objects.requireNonNull(mapper, "mapper");
        return map(mapper::applyAsLong);
    }

    /**
     * Maps a non-null input to a boxed double, or returns null for a null input.
     *
     * @param mapper the double transformation
     * @return a binding to the transformed value
     */
    default SelectionBuilder<Double> mapToDouble(ToDoubleFunction<? super T> mapper) {
        Objects.requireNonNull(mapper, "mapper");
        return map(mapper::applyAsDouble);
    }

    /**
     * Casts each non-null value, throwing when an evaluated value does not match the type.
     *
     * @param valueType the target reference type
     * @param <R> the target type
     * @return a binding that checks its values against the target type
     */
    default <R> SelectionBuilder<R> cast(Class<R> valueType) {
        Objects.requireNonNull(valueType, "valueType");
        return map(valueType::cast);
    }

    /**
     * Maps a non-null input to a string.
     *
     * @param mapper the string transformation
     * @return a binding to the mapped string, or null for a null input
     */
    default SelectionBuilder<String> mapToString(Function<? super T, String> mapper) {
        return map(mapper);
    }

    /**
     * Uses each non-null input's string representation.
     *
     * @return a binding to the string representation, or null for a null input
     */
    default SelectionBuilder<String> mapToString() {
        return map(Object::toString);
    }

    /**
     * Retains the last non-null value accepted by the predicate, starting at construction.
     *
     * @param predicate the test for accepting an input
     * @return a binding that returns null until it accepts its first value
     */
    default SelectionBuilder<T> filter(Predicate<? super T> predicate) {
        return ValueBindings.filter(this, predicate);
    }

    /**
     * Retains the most recent non-null value, starting at construction.
     *
     * @return a binding to the last non-null value
     */
    default SelectionBuilder<T> filterNotNull() {
        return filter(value -> true);
    }

    /**
     * Passes through this value and acts on subsequent non-null changes during observation.
     *
     * @param action the callback for new non-null values
     * @return a binding to the original value
     */
    default SelectionBuilder<T> tap(Consumer<? super T> action) {
        return ValueBindings.tap(this, action);
    }

    /**
     * An alias for {@link #tap(Consumer)}.
     *
     * @param action the callback for new non-null values
     * @return a binding to the original value
     */
    default SelectionBuilder<T> peek(Consumer<? super T> action) {
        return tap(action);
    }

    /**
     * Subscribes to subsequent value changes, including changes to null.
     *
     * @param action the callback for each new value
     * @return the subscription used to remove the callback
     */
    default Subscription onChange(Consumer<? super T> action) {
        Objects.requireNonNull(action, "action");
        return subscribe((before, after) -> action.accept(after));
    }

    /**
     * Suppresses invalidations for successive equal values.
     *
     * @return a binding that invalidates when the value changes according to {@link Objects#equals}
     */
    default SelectionBuilder<T> distinctUntilChanged() {
        return ValueBindings.distinct(this);
    }

    @Override
    default SelectionBuilder<T> orElse(T fallback) {
        return orElseGet(() -> fallback);
    }

    /**
     * Supplies a fallback each time a null input is evaluated.
     *
     * @param fallback the fallback factory
     * @return a binding to the input or the supplied fallback
     */
    default SelectionBuilder<T> orElseGet(Supplier<? extends T> fallback) {
        Objects.requireNonNull(fallback, "fallback");
        return ValueBindings.compute(this, () -> {
            T value = getValue();
            return value == null ? fallback.get() : value;
        });
    }

    /**
     * Throws {@link NoSuchElementException} when a null value is evaluated.
     *
     * @return a binding that requires a non-null value
     */
    default SelectionBuilder<T> orElseThrow() {
        return orElseThrow(NoSuchElementException::new);
    }

    /**
     * Throws the supplied unchecked exception when a null value is evaluated.
     *
     * @param exception the exception factory, called when the input is null
     * @return a binding that requires a non-null value
     */
    default SelectionBuilder<T> orElseThrow(Supplier<? extends RuntimeException> exception) {
        Objects.requireNonNull(exception, "exception");
        return orElseGet(() -> {
            throw exception.get();
        });
    }

    /**
     * An alias for {@link #orElse(Object)}.
     *
     * @param fallback the value to use for null inputs
     * @return a binding to the input or the fallback
     */
    default SelectionBuilder<T> defaultIfNull(T fallback) {
        return orElse(fallback);
    }

    @Override
    default <R> SelectionBuilder<R> flatMap(
        Function<? super T, ? extends ObservableValue<? extends R>> selector) {
        return selectObject(selector);
    }

    /**
     * Follows the observable selected from each non-null input.
     *
     * @param selector the function selecting the inner observable
     * @param <R>      the inner value type
     * @return a binding to the active inner value, or null when the path is absent
     */
    default <R> SelectionBuilder<R> selectObject(
        Function<? super T, ? extends ObservableValue<? extends R>> selector) {
        return new SwitchingValue<>(this, selector, false);
    }

    /**
     * An alias for {@link #selectObject(Function)}.
     *
     * @param selector the function selecting the inner observable
     * @param <R>      the inner value type
     * @return a binding to the active inner value
     */
    default <R> SelectionBuilder<R> then(Function<? super T, ? extends ObservableValue<? extends R>> selector) {
        return selectObject(selector);
    }

    /**
     * Follows a writable JavaFX property selected from each non-null input.
     *
     * @param selector the function selecting the inner property
     * @param <R>      the inner value type
     * @return a property that forwards writes to the active inner property
     */
    default <R> SelectedProperty<R> selectProperty(Function<? super T, ? extends Property<R>> selector) {
        return new WritableSelection<>(this, selector, null);
    }

    /**
     * Follows a writable property and checks non-null writes against {@code valueType}.
     *
     * @param valueType the reference type used to check writes
     * @param selector  the function selecting the inner property
     * @param <R>       the inner value type
     * @return a checked property that forwards writes to the active inner property
     */
    default <R> SelectedProperty<R> selectProperty(Class<R> valueType,
                                                   Function<? super T, ? extends Property<R>> selector) {
        return new WritableSelection<>(this, selector, Objects.requireNonNull(valueType, "valueType"));
    }

    /**
     * Tracks the selected list reference and its contents.
     *
     * @param selector the function selecting the observable list reference
     * @param <E>      the element type
     * @return a list binding that follows the current path
     */
    default <E> ListSelection<E, ObservableList<E>> selectList(
        Function<? super T, ? extends ObservableValue<? extends ObservableList<E>>> selector) {
        return new ListValue<>(new SwitchingValue<>(this, selector, true), false);
    }

    /**
     * Follows a writable list property and observes its current contents.
     *
     * @param selector the function selecting the list property for each non-null input
     * @param <E> the element type
     * @return a writable binding that follows the selected list property
     */
    default <E> SelectedListProperty<E> selectListProperty(
        Function<? super T, ? extends Property<ObservableList<E>>> selector) {
        return new WritableListSelection<>(this, selector);
    }

    /**
     * Tracks the selected set reference and its contents.
     *
     * @param selector the function selecting the observable set reference
     * @param <E>      the element type
     * @return a set-valued binding that follows the current path
     */
    default <E> SelectionBuilder<ObservableSet<E>> selectSet(
        Function<? super T, ? extends ObservableValue<? extends ObservableSet<E>>> selector) {
        return new SwitchingValue<>(this, selector, true);
    }

    /**
     * Tracks the selected map reference and its contents.
     *
     * @param selector the function selecting the observable map reference
     * @param <K>      the map key type
     * @param <V>      the map value type
     * @return a map-valued binding that follows the current path
     */
    default <K, V> SelectionBuilder<ObservableMap<K, V>> selectMap(
        Function<? super T, ? extends ObservableValue<? extends ObservableMap<K, V>>> selector) {
        return new SwitchingValue<>(this, selector, true);
    }

    @Override
    default SelectionBuilder<T> when(ObservableValue<Boolean> condition) {
        return CwaBind.select(Binding.super.when(condition));
    }

    /**
     * Uses this value when the condition is true and the alternate source otherwise.
     *
     * @param condition the branch condition, where null selects the alternate
     * @param alternate the false branch
     * @return a binding to the active branch
     */
    default SelectionBuilder<T> when(ObservableValue<Boolean> condition, ObservableValue<? extends T> alternate) {
        return CwaBind.when(condition, this, alternate);
    }

    /**
     * An alias for the two-argument {@link #when(ObservableValue, ObservableValue)}.
     *
     * @param condition the branch condition
     * @param alternate the false branch
     * @return a binding to the active branch
     */
    default SelectionBuilder<T> selectByCondition(ObservableValue<Boolean> condition,
                                                  ObservableValue<? extends T> alternate) {
        return when(condition, alternate);
    }

    /**
     * Combines two values whenever both are non-null.
     *
     * @param other    the source for the second argument
     * @param combiner the function applied to this value and the other value
     * @param <U>      the type of the other value
     * @param <R>      the result type
     * @return a binding whose value is null if either input is null
     */
    default <U, R> SelectionBuilder<R> combine(ObservableValue<? extends U> other,
                                               BiFunction<? super T, ? super U, ? extends R> combiner) {
        return CwaBind.combine(this, other, combiner);
    }

    /**
     * Uses the first non-null value, preferring this source.
     *
     * @param other the alternate source
     * @return a binding to the first available value
     */
    default SelectionBuilder<T> merge(ObservableValue<? extends T> other) {
        return CwaBind.merge(this, other);
    }

    /**
     * Combines two values whenever both are non-null.
     *
     * @param other the second input
     * @param combiner the function applied to both values
     * @param <U> the second input type
     * @param <R> the result type
     * @return a binding to the result
     */
    default <U, R> SelectionBuilder<R> zip(ObservableValue<? extends U> other,
                                          BiFunction<? super T, ? super U, ? extends R> combiner) {
        return combine(other, combiner);
    }

    /**
     * Combines this value with two further inputs whenever all three are non-null.
     *
     * @param second the second input
     * @param third the third input
     * @param combiner the function applied to the three values
     * @param <U> the second input type
     * @param <V> the third input type
     * @param <R> the result type
     * @return a binding to the result
     */
    default <U, V, R> SelectionBuilder<R> combine(ObservableValue<? extends U> second,
                                                 ObservableValue<? extends V> third,
                                                 TriFunction<? super T, ? super U, ? super V, ? extends R> combiner) {
        return CwaBind.combine(this, second, third, combiner);
    }

    /**
     * Combines this value and the remaining inputs in order once every input is non-null.
     *
     * @param others the sources that follow this value
     * @param combiner the function applied to the immutable list of current values
     * @param <R> the result type
     * @return a binding to the result
     */
    default <R> SelectionBuilder<R> combine(List<? extends ObservableValue<? extends T>> others,
                                            Function<? super List<T>, ? extends R> combiner) {
        List<ObservableValue<? extends T>> inputs = new ArrayList<>();
        inputs.add(this);
        inputs.addAll(others);
        return CwaBind.combine(inputs, combiner);
    }

    /**
     * An alias for {@link #combine(ObservableValue, BiFunction)}.
     *
     * @param other    the source for the second argument
     * @param combiner the function applied to the two values
     * @param <U>      the type of the other value
     * @param <R>      the result type
     * @return a binding to the combined result
     */
    default <U, R> SelectionBuilder<R> combineLatest(ObservableValue<? extends U> other,
                                                     BiFunction<? super T, ? super U, ? extends R> combiner) {
        return combine(other, combiner);
    }
}
