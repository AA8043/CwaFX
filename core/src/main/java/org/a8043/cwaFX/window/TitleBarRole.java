package org.a8043.cwaFX.window;

import javafx.scene.Node;

import java.util.Objects;

/**
 * Native mouse hit-test roles for nodes in a CUSTOM title bar.
 * Interactive controls default to CLIENT; labels and layouts inherit their parent's role.
 * The title bar's unmarked background defaults to CAPTION. Explicit roles override these defaults.
 *
 * <p>Hit regions use layout rectangles, visibility, disabled state, mouse transparency,
 * clipping bounds and view order, rather than per-pixel shapes. Native edge resizing takes
 * precedence. MINIMIZE, MAXIMIZE and CLOSE are legacy values treated as CLIENT;
 * Windows owns the actual window buttons.
 */
public enum TitleBarRole {
    /**
     * Ordinary JavaFX input, without caption dragging or system button behavior.
     */
    CLIENT(1),
    /**
     * System dragging, double-click maximize/restore and right-click system menu.
     */
    CAPTION(2),
    /**
     * System icon region used to open the window's system menu.
     */
    SYSTEM_MENU(3),
    /**
     * Legacy role treated as CLIENT; does not minimize the window.
     */
    MINIMIZE(8),
    /**
     * Legacy role treated as CLIENT; does not maximize or restore the window.
     */
    MAXIMIZE(9),
    /**
     * Legacy role treated as CLIENT; does not close the window.
     */
    CLOSE(20);

    static final String KEY = TitleBarRole.class.getName();
    final int hit;

    TitleBarRole(int hit) {
        this.hit = hit;
    }

    /**
     * Sets a node's explicit role on the FX thread. Changes are reflected after a layout pulse.
     *
     * @param node the non-null node to mark
     * @param role the explicit role, or {@code null} to restore default/inherited behavior
     * @throws NullPointerException  if {@code node} is {@code null}
     * @throws IllegalStateException if called outside the FX thread
     */
    public static void set(Node node, TitleBarRole role) {
        Window.requireFxThread();
        Objects.requireNonNull(node, "node");
        if (role == null) node.getProperties().remove(KEY);
        else node.getProperties().put(KEY, role);
    }

    /**
     * Reads a node's explicit role; this does not resolve inherited or default behavior.
     * Read attached scene graph nodes on the FX thread.
     *
     * @param node the non-null node to inspect
     * @return the explicitly assigned role, or {@code null} if no role is assigned
     * @throws NullPointerException if {@code node} is {@code null}
     */
    public static TitleBarRole get(Node node) {
        return (TitleBarRole) Objects.requireNonNull(node, "node").getProperties().get(KEY);
    }
}
