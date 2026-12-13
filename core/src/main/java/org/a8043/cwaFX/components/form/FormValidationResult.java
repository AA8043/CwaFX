package org.a8043.cwaFX.components.form;

import java.util.*;

/** Localizable errors associated with named fields and/or the whole form. */
public final class FormValidationResult {
    private final Map<String, ValidationResult> fieldErrors;
    private final List<ValidationResult> formErrors;

    /**
     * Copies the supplied field-level and form-level validation errors.
     *
     * @param fieldErrors the errors keyed by non-blank field names
     * @param formErrors  the errors that apply to the form as a whole
     * @throws NullPointerException     if either collection or any error is {@code null}
     * @throws IllegalArgumentException if a field name is null or blank, or an error represents successful
     *                                  validation
     */
    public FormValidationResult(Map<String, ValidationResult> fieldErrors, List<ValidationResult> formErrors) {
        LinkedHashMap<String, ValidationResult> fields = new LinkedHashMap<>(fieldErrors);
        fields.forEach((name, error) -> {
            if (name == null || name.isBlank()) throw new IllegalArgumentException("Field name must not be blank");
            requireError(error);
        });
        formErrors.forEach(FormValidationResult::requireError);
        this.fieldErrors = Collections.unmodifiableMap(fields);
        this.formErrors = List.copyOf(formErrors);
    }

    private static void requireError(ValidationResult error) {
        if (Objects.requireNonNull(error, "error").isValid()) {
            throw new IllegalArgumentException("An error must be an invalid validation result");
        }
    }

    /** {@return a validation result containing no errors} */
    public static FormValidationResult success() { return new FormValidationResult(Map.of(), List.of());
    }

    /**
     * Creates a validation result with one named field error.
     *
     * @param name the non-blank field name
     * @param key the non-null message localization key
     * @param arguments the values used when formatting the message
     * @return the result containing the named field error
     * @throws NullPointerException if {@code name} or {@code key} is {@code null}
     * @throws IllegalArgumentException if {@code name} is blank
     */
    public static FormValidationResult fieldError(String name, String key, Object... arguments) {
        return new FormValidationResult(Map.of(name, ValidationResult.invalid(key, arguments)), List.of());
    }

    /**
     * Creates a validation result with one form-level error.
     *
     * @param key the non-null message localization key
     * @param arguments the values used when formatting the message
     * @return the result containing the form-level error
     * @throws NullPointerException if {@code key} is {@code null}
     */
    public static FormValidationResult formError(String key, Object... arguments) {
        return new FormValidationResult(Map.of(), List.of(ValidationResult.invalid(key, arguments)));
    }

    /** {@return whether there are no field-level or form-level errors} */
    public boolean isValid() { return fieldErrors.isEmpty() && formErrors.isEmpty();
    }

    /** {@return the unmodifiable map of errors by field name} */
    public Map<String, ValidationResult> getFieldErrors() {
        return fieldErrors;
    }

    /** {@return the unmodifiable list of form-level errors} */
    public List<ValidationResult> getFormErrors() { return formErrors; }
}
