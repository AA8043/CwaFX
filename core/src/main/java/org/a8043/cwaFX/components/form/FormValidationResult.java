package org.a8043.cwaFX.components.form;

import java.util.*;

/** Localizable errors associated with named fields and/or the whole form. */
public final class FormValidationResult {
    private final Map<String, ValidationResult> fieldErrors;
    private final List<ValidationResult> formErrors;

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

    public static FormValidationResult success() { return new FormValidationResult(Map.of(), List.of()); }
    public static FormValidationResult fieldError(String name, String key, Object... arguments) {
        return new FormValidationResult(Map.of(name, ValidationResult.invalid(key, arguments)), List.of());
    }
    public static FormValidationResult formError(String key, Object... arguments) {
        return new FormValidationResult(Map.of(), List.of(ValidationResult.invalid(key, arguments)));
    }
    public boolean isValid() { return fieldErrors.isEmpty() && formErrors.isEmpty(); }
    public Map<String, ValidationResult> getFieldErrors() { return fieldErrors; }
    public List<ValidationResult> getFormErrors() { return formErrors; }
}
