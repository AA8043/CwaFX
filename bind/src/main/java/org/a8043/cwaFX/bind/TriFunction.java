package org.a8043.cwaFX.bind;

/**
 * A function of three arguments.
 *
 * @param <A> the first argument type
 * @param <B> the second argument type
 * @param <C> the third argument type
 * @param <R> the result type
 */
@FunctionalInterface
public interface TriFunction<A, B, C, R> {
    /**
     * Applies the function to the arguments in order.
     * @param first the first argument
     * @param second the second argument
     * @param third the third argument
     * @return the function result
     */
    R apply(A first, B second, C third);
}
