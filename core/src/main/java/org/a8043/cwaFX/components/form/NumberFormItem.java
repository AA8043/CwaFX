package org.a8043.cwaFX.components.form;

import javafx.scene.Node;
import org.a8043.cwaFX.components.MaterialTextField;

/**
 * A text field that converts input to a finite {@link Double}. Blank input is empty, and invalid numbers produce a
 * conversion error.
 */
public class NumberFormItem extends TextFormItem {
    @Override
    protected Object normalizeValue(Object value) {
        if (value == null) return null;
        if (value instanceof Number number && Double.isFinite(number.doubleValue())) return number.doubleValue();
        throw new IllegalArgumentException("Number form values must be finite numbers");
    }

    /**
     * {@return {@code Double.class}}
     */
    @Override
    public Class<?> getValueType() {
        return Double.class;
    }

    @Override
    protected InputValue readInput(Node control) {
        String text = ((MaterialTextField) control).getText();
        if (text == null || text.isBlank()) {
            return emptyValue();
        }
        try {
            double parsedValue = Double.parseDouble(text);
            return Double.isFinite(parsedValue) ? value(parsedValue) : invalidValue("form.validation.number");
        } catch (NumberFormatException exception) {
            return invalidValue("form.validation.number");
        }
    }

    @Override
    protected Object captureInput(Node control) {
        return ((MaterialTextField) control).getText();
    }
}
