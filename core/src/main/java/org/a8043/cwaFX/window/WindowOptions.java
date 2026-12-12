package org.a8043.cwaFX.window;

import lombok.Value;

import java.util.Objects;

/**
 * Immutable title bar configuration for a single window, supplied to
 * {@link WindowCreator#create(String, String, int, int, WindowOptions)}.
 * The native appearance can be changed on the FX thread with
 * {@link Window#setTitleBarAppearance(TitleBarAppearance)}.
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
     * Creates options for the system title bar.
     *
     * @param titleBarMode    the non-null mode
     * @param appearance      the non-null native appearance; must be {@link TitleBarAppearance#DEFAULT}
     *                        or an equal value in SYSTEM mode
     * @throws NullPointerException     if the mode or appearance is {@code null}
     * @throws IllegalArgumentException if SYSTEM mode has a non-default appearance
     */
    public WindowOptions(TitleBarMode titleBarMode, TitleBarAppearance appearance) {
        Objects.requireNonNull(titleBarMode, "titleBarMode");
        Objects.requireNonNull(appearance, "appearance");
        if (titleBarMode == TitleBarMode.SYSTEM && !appearance.equals(TitleBarAppearance.DEFAULT)) {
            throw new IllegalArgumentException("Native appearance requires NATIVE mode.");
        }
        this.titleBarMode = titleBarMode;
        this.appearance = appearance;
    }

    /**
     * Selects the platform's default title bar without native integration.
     *
     * @return new SYSTEM options with the default appearance
     */
    public static WindowOptions system() {
        return new WindowOptions(TitleBarMode.SYSTEM, TitleBarAppearance.DEFAULT);
    }

    /**
     * Selects a system-drawn title bar with native appearance preferences.
     *
     * @param appearance the non-null requested appearance
     * @return new NATIVE options
     * @throws NullPointerException if {@code appearance} is {@code null}
     */
    public static WindowOptions nativeTitleBar(TitleBarAppearance appearance) {
        return new WindowOptions(TitleBarMode.NATIVE, appearance);
    }

    /**
     * Copies these options with a different appearance, retaining the mode.
     *
     * @param value the non-null replacement appearance
     * @return new options; this instance is unchanged
     * @throws NullPointerException     if {@code value} is {@code null}
     * @throws IllegalArgumentException if SYSTEM mode is given a non-default appearance
     */
    public WindowOptions withAppearance(TitleBarAppearance value) {
        return new WindowOptions(titleBarMode, value);
    }
}
