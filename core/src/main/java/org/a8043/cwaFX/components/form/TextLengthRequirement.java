package org.a8043.cwaFX.components.form;

import javafx.beans.property.IntegerProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;

/**
 * Checks a string's {@link String#length() length} against inclusive bounds.
 */
public class TextLengthRequirement implements Requirement {
    private final IntegerProperty minLength = new SimpleIntegerProperty(this, "minLength", 0);
    private final IntegerProperty maxLength = new SimpleIntegerProperty(this, "maxLength", Integer.MAX_VALUE);
    private final StringProperty messageKey = new SimpleStringProperty(this, "messageKey", "");

    /**
     * Checks the text length against the configured bounds.
     *
     * @param value the {@link String} to validate
     * @return success or a validation error with the lower and upper bounds as message arguments
     * @throws IllegalArgumentException if {@code value} is not a {@link String}
     * @throws IllegalStateException if the minimum is negative or exceeds the maximum
     */
    @Override
    public ValidationResult validate(Object value) {
        if (!(value instanceof String text)) {
            throw new IllegalArgumentException("TextLengthRequirement requires a String value");
        }
        if (minLength.get() < 0 || maxLength.get() < minLength.get()) {
            throw new IllegalStateException("Invalid text length range");
        }
        int length = text.length();
        if (length >= minLength.get() && length <= maxLength.get()) {
            return ValidationResult.success();
        }
        return ValidationResult.invalid(resolveMessageKey(), minLength.get(), maxLength.get());
    }

    /**
     * Indicates whether this requirement accepts a form item's value type.
     *
     * @param valueType the declared form value type
     * @return whether the type is {@link String}
     */
    @Override
    public boolean supports(Class<?> valueType) {
        return valueType == String.class;
    }

    private String resolveMessageKey() {
        if (!messageKey.get().isBlank()) {
            return messageKey.get();
        }
        if (minLength.get() == 0) {
            return "form.validation.text-length.max";
        }
        if (maxLength.get() == Integer.MAX_VALUE) {
            return "form.validation.text-length.min";
        }
        return "form.validation.text-length";
    }

    /** {@return the property for the inclusive minimum length} */
    public IntegerProperty minLengthProperty() {
        return minLength;
    }

    /** {@return the inclusive minimum length} */
    public int getMinLength() {
        return minLength.get();
    }

    /**
     * Sets the inclusive minimum length.
     *
     * @param minLength the minimum number of UTF-16 code units
     */
    public void setMinLength(int minLength) {
        this.minLength.set(minLength);
    }

    /** {@return the property for the inclusive maximum length} */
    public IntegerProperty maxLengthProperty() {
        return maxLength;
    }

    /** {@return the inclusive maximum length} */
    public int getMaxLength() {
        return maxLength.get();
    }

    /**
     * Sets the inclusive maximum length.
     *
     * @param maxLength the maximum number of UTF-16 code units
     */
    public void setMaxLength(int maxLength) {
        this.maxLength.set(maxLength);
    }

    /** {@return the property for the localization key for validation failures} */
    public StringProperty messageKeyProperty() {
        return messageKey;
    }

    /** {@return the configured key, or an empty string to choose a built-in key} */
    public String getMessageKey() {
        return messageKey.get();
    }

    /**
     * Sets the localization key for out-of-range values.
     *
     * @param messageKey the key, or {@code null} or blank to choose a built-in key
     */
    public void setMessageKey(String messageKey) {
        this.messageKey.set(messageKey == null ? "" : messageKey);
    }
}
