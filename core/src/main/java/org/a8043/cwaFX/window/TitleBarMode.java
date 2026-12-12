package org.a8043.cwaFX.window;

/**
 * Title bar rendering and interaction mode, fixed when a window is created.
 * NATIVE and CUSTOM currently require Windows 10/11 and JavaFX 21 internal access.
 * Unsupported explicit choices fail rather than falling back to SYSTEM.
 *
 * @see WindowOptions
 * @see WindowCreator#getTitleBarCapabilities()
 */
public enum TitleBarMode {
    /**
     * Platform-default JavaFX decorations, without native title bar integration.
     */
    SYSTEM,
    /**
     * System-drawn title bar whose supported appearance attributes can be configured.
     */
    NATIVE,
    /**
     * JavaFX caption content with Windows-rendered minimize, maximize/restore and close buttons.
     * Native dragging, resizing and system menus are retained; JavaFX content is styled through CSS.
     */
    CUSTOM
}
