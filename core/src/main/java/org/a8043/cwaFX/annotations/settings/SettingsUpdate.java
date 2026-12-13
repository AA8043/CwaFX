package org.a8043.cwaFX.annotations.settings;

/**
 * Commits an already parsed and validated settings value to the existing bean.
 * Capture only independent data and publish it with a single state assignment.
 * Perform all operations that might fail before returning the update.
 *
 * @param <T> the settings bean type
 */
@FunctionalInterface
public interface SettingsUpdate<T> {
    /**
     * Publishes the validated configuration to the settings bean.
     *
     * @param bean the registered settings bean
     */
    void apply(T bean);
}
