package org.a8043.cwaFX.components.form;

import java.util.Objects;

/** Submission outcome; contains only display-safe, localizable errors, never an exception. */
public final class FormSubmitResult {
    /**
     * The possible outcomes of a submission attempt.
     */
    public enum Status {
        /**
         * The submission completed successfully.
         */
        SUCCESS,
        /**
         * Validation rejected the submission.
         */
        INVALID,
        /**
         * The submission could not start or complete.
         */
        FAILED,
        /**
         * The submission was cancelled.
         */
        CANCELLED
    }
    private final Status status;
    private final FormValidationResult validation;

    private FormSubmitResult(Status status, FormValidationResult validation) {
        this.status = status;
        this.validation = validation;
    }

    /** {@return a successful submission outcome with no validation errors} */
    public static FormSubmitResult success() {
        return new FormSubmitResult(Status.SUCCESS, FormValidationResult.success());
    }

    /**
     * Creates an outcome for a submission rejected by validation.
     *
     * @param validation the non-null validation result containing at least one error
     * @return the invalid submission outcome
     * @throws NullPointerException if {@code validation} is {@code null}
     * @throws IllegalArgumentException if {@code validation} contains no errors
     */
    public static FormSubmitResult invalid(FormValidationResult validation) {
        if (Objects.requireNonNull(validation, "validation").isValid()) {
            throw new IllegalArgumentException("Invalid submission must contain an error");
        }
        return new FormSubmitResult(Status.INVALID, validation);
    }
    /** {@return a failed submission outcome with a generic localizable form error} */
    public static FormSubmitResult failed() {
        return new FormSubmitResult(Status.FAILED, FormValidationResult.formError("form.submit.failed"));
    }
    /** {@return a cancelled submission outcome with a localizable cancellation message} */
    public static FormSubmitResult cancelled() {
        return new FormSubmitResult(Status.CANCELLED, FormValidationResult.formError("form.submit.cancelled"));
    }

    /**
     * {@return the submission status}
     */
    public Status getStatus() {
        return status;
    }
    /** {@return the validation result providing any field-level or form-level messages} */
    public FormValidationResult getValidation() { return validation; }
}
