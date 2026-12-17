package org.a8043.cwaFX.tray;

import java.util.Objects;

/**
 * An application-defined tray menu item.
 *
 * @param label the displayed menu label
 * @param action the action to run on the JavaFX application thread
 */
public record TrayMenuItem(String label, Runnable action) {
    /**
     * Creates a menu item with a label and action.
     *
     * @param label the displayed menu label
     * @param action the action to run when selected
     * @throws NullPointerException if either argument is {@code null}
     */
    public TrayMenuItem {
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(action, "action");
    }
}
