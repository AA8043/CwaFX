package org.a8043.cwaFX.window;

/**
 * Selects whether CwaFX configures the appearance of the system title bar.
 * NATIVE requires Windows 10/11 and JavaFX internal access.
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
    NATIVE
}
