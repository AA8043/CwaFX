package org.a8043.cwaFX.components.form;

/** Synchronous cross-field validation, invoked on FX after every individual field is valid. */
@FunctionalInterface
public interface FormValidator {
    /**
     * Validates related fields or the form as a whole on the JavaFX application thread.
     *
     * @param snapshot the current form snapshot after individual fields have passed validation
     * @return a non-null result containing validation errors, if any
     */
    FormValidationResult validate(FormSnapshot snapshot);
}
