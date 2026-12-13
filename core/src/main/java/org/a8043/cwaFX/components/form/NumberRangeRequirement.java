package org.a8043.cwaFX.components.form;

import javafx.beans.property.DoubleProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;

/**
 * Checks a number against inclusive bounds. By default, the bounds are negative and positive infinity.
 */
public class NumberRangeRequirement implements Requirement {
    private final DoubleProperty min = new SimpleDoubleProperty(this, "min", Double.NEGATIVE_INFINITY);
    private final DoubleProperty max = new SimpleDoubleProperty(this, "max", Double.POSITIVE_INFINITY);
    private final StringProperty messageKey = new SimpleStringProperty(this, "messageKey", "");

    /**
     * Checks the number's {@code double} value against the configured bounds.
     *
     * @param value the {@link Number} to validate
     * @return success or a validation error with the lower and upper bounds as message arguments
     * @throws IllegalArgumentException if {@code value} is not a {@link Number}
     * @throws IllegalStateException if either bound is NaN or the lower bound exceeds the upper bound
     */
    @Override
    public ValidationResult validate(Object value) {
        if (!(value instanceof Number number)) {
            throw new IllegalArgumentException("NumberRangeRequirement requires a Number value");
        }
        if (Double.isNaN(min.get()) || Double.isNaN(max.get()) || min.get() > max.get()) {
            throw new IllegalStateException("Invalid number range");
        }
        double numberValue = number.doubleValue();
        if (numberValue >= min.get() && numberValue <= max.get()) {
            return ValidationResult.success();
        }
        return ValidationResult.invalid(resolveMessageKey(), min.get(), max.get());
    }

    /**
     * Indicates whether this requirement accepts a form item's value type.
     *
     * @param valueType the declared form value type
     * @return whether the type is {@link Number} or one of its subclasses
     */
    @Override
    public boolean supports(Class<?> valueType) {
        return Number.class.isAssignableFrom(valueType);
    }

    private String resolveMessageKey() {
        if (!messageKey.get().isBlank()) {
            return messageKey.get();
        }
        if (Double.isInfinite(min.get())) {
            return "form.validation.number-range.max";
        }
        if (Double.isInfinite(max.get())) {
            return "form.validation.number-range.min";
        }
        return "form.validation.number-range";
    }

    /** {@return the property for the inclusive lower bound} */
    public DoubleProperty minProperty() {
        return min;
    }

    /** {@return the inclusive lower bound} */
    public double getMin() {
        return min.get();
    }

    /**
     * Sets the inclusive lower bound.
     *
     * @param min the lower bound, which may be negative infinity
     */
    public void setMin(double min) {
        this.min.set(min);
    }

    /** {@return the property for the inclusive upper bound} */
    public DoubleProperty maxProperty() {
        return max;
    }

    /** {@return the inclusive upper bound} */
    public double getMax() {
        return max.get();
    }

    /**
     * Sets the inclusive upper bound.
     *
     * @param max the upper bound, which may be positive infinity
     */
    public void setMax(double max) {
        this.max.set(max);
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
