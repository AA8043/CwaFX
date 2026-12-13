package org.a8043.cwaFX.components.form;

import javafx.scene.Node;
import org.a8043.cwaFX.components.MaterialTextField;

/**
 * A single-line text field that masks its input. The submitted value is the entered string.
 */
public class PasswordFormItem extends TextFormItem {
    @Override
    protected Node createControl(String label, String helperText) {
        MaterialTextField field = (MaterialTextField) super.createControl(label, helperText);
        field.setType(MaterialTextField.Type.PASSWORD);
        return field;
    }
}
