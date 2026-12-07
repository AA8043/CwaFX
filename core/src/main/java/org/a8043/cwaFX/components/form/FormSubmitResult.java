package org.a8043.cwaFX.components.form;

import java.util.Objects;

/** Submission outcome; contains only display-safe, localizable errors, never an exception. */
public final class FormSubmitResult {
    public enum Status { SUCCESS, INVALID, FAILED, CANCELLED }
    private final Status status;
    private final FormValidationResult validation;

    private FormSubmitResult(Status status, FormValidationResult validation) {
        this.status = status;
        this.validation = validation;
    }

    public static FormSubmitResult success() {
        return new FormSubmitResult(Status.SUCCESS, FormValidationResult.success());
    }
    public static FormSubmitResult invalid(FormValidationResult validation) {
        if (Objects.requireNonNull(validation, "validation").isValid()) {
            throw new IllegalArgumentException("Invalid submission must contain an error");
        }
        return new FormSubmitResult(Status.INVALID, validation);
    }
    public static FormSubmitResult failed() {
        return new FormSubmitResult(Status.FAILED, FormValidationResult.formError("form.submit.failed"));
    }
    public static FormSubmitResult cancelled() {
        return new FormSubmitResult(Status.CANCELLED, FormValidationResult.formError("form.submit.cancelled"));
    }
    public Status getStatus() { return status; }
    public FormValidationResult getValidation() { return validation; }
}
