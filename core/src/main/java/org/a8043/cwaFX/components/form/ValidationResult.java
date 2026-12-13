package org.a8043.cwaFX.components.form;

import lombok.Value;

import java.util.Objects;

/**
 * The outcome of a validation check, with a localization key and message arguments for an error.
 */
@Value
public class ValidationResult {
    /** {@return whether validation succeeded} */
    boolean valid;
    /** {@return the localization key, or {@code null} if the result has no message} */
    String messageKey;
    Object[] arguments;

    /**
     * Creates a validation result and copies the message argument array.
     *
     * @param valid whether validation succeeded
     * @param messageKey the message localization key, required when validation fails
     * @param arguments the message arguments, or {@code null} to use an empty array
     * @throws NullPointerException if validation failed and the message key is {@code null}
     */
    public ValidationResult(boolean valid, String messageKey, Object[] arguments) {
        if (!valid) {
            Objects.requireNonNull(messageKey, "messageKey must not be null for a failed validation");
        }
        arguments = arguments == null ? new Object[0] : arguments.clone();
        this.valid = valid;
        this.messageKey = messageKey;
        this.arguments = arguments;
    }

    /** {@return a successful result with no message} */
    public static ValidationResult success() {
        return new ValidationResult(true, null, new Object[0]);
    }

    /** {@return a copy of the array of localization arguments} */
    public Object[] getArguments() { return arguments.clone();
    }

    /**
     * Creates a failed validation result.
     *
     * @param messageKey the non-null error localization key
     * @param arguments the values used when formatting the message
     * @return the failed result
     * @throws NullPointerException if {@code messageKey} is {@code null}
     */
    public static ValidationResult invalid(String messageKey, Object... arguments) {
        return new ValidationResult(false, messageKey, arguments);
    }
}
