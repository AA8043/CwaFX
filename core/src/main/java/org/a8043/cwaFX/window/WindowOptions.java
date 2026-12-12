package org.a8043.cwaFX.window;

import javafx.scene.Node;
import lombok.Value;

import java.util.Objects;

/**
 * Immutable title bar configuration for a single window, supplied to
 * {@link WindowCreator#create(String, String, int, int, WindowOptions)}.
 * The mode is fixed at creation; appearance and custom content can subsequently be
 * changed through {@link Window#setTitleBarAppearance(TitleBarAppearance)} and
 * {@link Window#setTitleBarContent(Node)} on the FX thread.
 *
 * <p>A supplied content node is retained by reference, not copied. It must be unattached
 * when the window is created and cannot be shared between windows. Platform capabilities
 * and JavaFX internal access are checked when creating the window, not by these factories.
 */
@Value
public class WindowOptions {
    /**
     * Title bar mode selected for the window.
     *
     * @return the non-null mode
     */
    TitleBarMode titleBarMode;
    /**
     * Requested native frame preferences.
     *
     * @return the non-null appearance
     */
    TitleBarAppearance appearance;
    /**
     * Application-supplied custom content.
     *
     * @return the content node, or {@code null} to select a built-in {@link WindowTitleBar}
     * in CUSTOM mode; always {@code null} in other modes
     */
    Node titleBarContent;

    /**
     * Creates options without creating a window or attaching the content node.
     *
     * @param titleBarMode    the non-null mode
     * @param appearance      the non-null native appearance; must be {@link TitleBarAppearance#DEFAULT}
     *                        or an equal value in SYSTEM mode
     * @param titleBarContent unattached content for CUSTOM mode, or {@code null} for its
     *                        built-in component; must be {@code null} in other modes
     * @throws NullPointerException     if the mode or appearance is {@code null}
     * @throws IllegalArgumentException if custom content is supplied outside CUSTOM mode,
     *                                  or SYSTEM mode has a non-default appearance
     */
    public WindowOptions(TitleBarMode titleBarMode, TitleBarAppearance appearance, Node titleBarContent) {
        Objects.requireNonNull(titleBarMode, "titleBarMode");
        Objects.requireNonNull(appearance, "appearance");
        if (titleBarContent != null && titleBarMode != TitleBarMode.CUSTOM) {
            throw new IllegalArgumentException("A custom title bar requires CUSTOM mode.");
        }
        if (titleBarMode == TitleBarMode.SYSTEM && !appearance.equals(TitleBarAppearance.DEFAULT)) {
            throw new IllegalArgumentException("Native appearance requires NATIVE or CUSTOM mode.");
        }
        this.titleBarMode = titleBarMode;
        this.appearance = appearance;
        this.titleBarContent = titleBarContent;
    }

    /**
     * Selects the platform's default title bar without native integration.
     *
     * @return new SYSTEM options with the default appearance
     */
    public static WindowOptions system() {
        return new WindowOptions(TitleBarMode.SYSTEM, TitleBarAppearance.DEFAULT, null);
    }

    /**
     * Selects a system-drawn title bar with native appearance preferences.
     *
     * @param appearance the non-null requested appearance
     * @return new NATIVE options
     * @throws NullPointerException if {@code appearance} is {@code null}
     */
    public static WindowOptions nativeTitleBar(TitleBarAppearance appearance) {
        return new WindowOptions(TitleBarMode.NATIVE, appearance, null);
    }

    /**
     * Selects a built-in JavaFX title bar with Windows-rendered window buttons.
     *
     * @return new CUSTOM options using the default appearance and built-in content
     */
    public static WindowOptions customTitleBar() {
        return customTitleBar(null);
    }

    /**
     * Selects JavaFX title bar content alongside Windows-rendered window buttons.
     * The framework reserves space for the native buttons and hides the title bar in full screen.
     *
     * @param node an unattached node, or {@code null} to create a built-in {@link WindowTitleBar}
     * @return new CUSTOM options with the default appearance
     * @see TitleBarRole
     */
    public static WindowOptions customTitleBar(Node node) {
        return new WindowOptions(TitleBarMode.CUSTOM, TitleBarAppearance.DEFAULT, node);
    }

    /**
     * Copies these options with a different appearance, retaining the mode and content reference.
     *
     * @param value the non-null replacement appearance
     * @return new options; this instance is unchanged
     * @throws NullPointerException     if {@code value} is {@code null}
     * @throws IllegalArgumentException if SYSTEM mode is given a non-default appearance
     */
    public WindowOptions withAppearance(TitleBarAppearance value) {
        return new WindowOptions(titleBarMode, value, titleBarContent);
    }
}
