package org.a8043.cwaFX.components.form;

/** Synchronous cross-field validation, invoked on FX after every individual field is valid. */
@FunctionalInterface
public interface FormValidator {
    FormValidationResult validate(FormSnapshot snapshot);
}
