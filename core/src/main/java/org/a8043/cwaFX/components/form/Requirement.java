package org.a8043.cwaFX.components.form;

/**
 * A validation rule applied to a non-empty, converted form value.
 */
public interface Requirement {
    /**
     * Checks a converted value against this rule.
     *
     * @param value the value to check
     * @return a non-null success result or a localizable validation error
     */
    ValidationResult validate(Object value);

    /**
     * Indicates whether this rule can be used with the declared value type of a form item.
     *
     * @param valueType the type reported by {@link FormItem#getValueType()}
     * @return whether this rule accepts the type
     */
    default boolean supports(Class<?> valueType) {
        return true;
    }
}
