package org.a8043.cwaFX.components;

import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Skin;

/**
 * An outlined Material combo box with an animated dropdown. Editing is disabled by default.
 * Enable it with {@link #setEditable(boolean)} to enter values through the inherited converter.
 *
 * @param <T> the value and item type
 */
public class MaterialComboBox<T> extends ComboBox<T> {
    static final String STYLESHEET = MaterialComboBox.class
        .getResource("/defaultStyles/material-combo-box.css").toExternalForm();

    /** Creates a combo box with an empty, mutable items list. */
    public MaterialComboBox() {
        this(FXCollections.observableArrayList());
    }

    /**
     * Creates a combo box backed by the supplied items list.
     *
     * @param items the list of options
     */
    public MaterialComboBox(ObservableList<T> items) {
        super(items);
        getStyleClass().add("material-combo-box");
    }

    @Override
    protected Skin<?> createDefaultSkin() {
        return new MaterialComboBoxSkin<>(this);
    }

    @Override
    public String getUserAgentStylesheet() {
        return STYLESHEET;
    }
}
