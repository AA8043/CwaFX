package org.a8043.cwaFX.window;

import javafx.scene.paint.Color;
import lombok.Value;

import java.util.Objects;

/**
 * Immutable native frame preferences. Null colors restore Windows defaults.
 * Colors must be opaque; caption and text colors apply only to NATIVE mode. In CUSTOM
 * mode, style JavaFX content with CSS and use these preferences for native theme, border
 * and corners. Native window button colors remain under Windows control.
 *
 * <p>Explicit non-default preferences require the corresponding
 * {@link TitleBarCapabilities.Feature}. The current backend exposes these documented DWM
 * appearance attributes on Windows 11 build 22000 and later. Construction checks values;
 * platform support is checked when creating or updating a window.
 */
@Value
public class TitleBarAppearance {
    /**
     * Native theme preference.
     *
     * @return the non-null requested theme
     */
    Theme theme;
    /**
     * Native caption background color, available only in NATIVE mode.
     *
     * @return an opaque color, or {@code null} for the system default
     */
    Color captionColor;
    /**
     * Native caption text color, available only in NATIVE mode.
     *
     * @return an opaque color, or {@code null} for the system default
     */
    Color textColor;
    /**
     * Native window border color.
     *
     * @return an opaque color, or {@code null} for the system default
     */
    Color borderColor;
    /**
     * Native window corner preference.
     *
     * @return the non-null requested corner style
     */
    Corners corners;

    /**
     * Native appearance preference; does not change JavaFX content styles.
     */
    public enum Theme {
        /**
         * Follow the Windows app theme in NATIVE mode. In CUSTOM mode, choose native button
         * contrast from the CSS frame background when possible, otherwise follow Windows.
         */
        SYSTEM,
        /**
         * Request light native appearance, overriding automatic theme selection.
         */
        LIGHT,
        /**
         * Request dark native appearance, overriding automatic theme selection.
         */
        DARK
    }

    /**
     * Corner preferences; Windows may suppress rounding, for example while maximized.
     */
    public enum Corners {
        /**
         * Restore the system's corner preference.
         */
        SYSTEM,
        /**
         * Request square corners.
         */
        SQUARE,
        /**
         * Request standard rounded corners.
         */
        ROUND,
        /**
         * Request rounded corners with a smaller radius.
         */
        ROUND_SMALL
    }

    /**
     * System theme, colors and corner preferences; valid with every title bar mode.
     */
    public static final TitleBarAppearance DEFAULT = new TitleBarAppearance(Theme.SYSTEM, null, null, null, Corners.SYSTEM);

    /**
     * Creates native appearance preferences without accessing a window or checking OS support.
     *
     * @param theme        the non-null native theme preference
     * @param captionColor opaque native caption background, or {@code null} for the system default;
     *                     must be {@code null} in CUSTOM mode
     * @param textColor    opaque native caption text color, or {@code null} for the system default;
     *                     must be {@code null} in CUSTOM mode
     * @param borderColor  opaque native border color, or {@code null} for the system default
     * @param corners      the non-null corner preference
     * @throws NullPointerException     if {@code theme} or {@code corners} is {@code null}
     * @throws IllegalArgumentException if any non-null color is not fully opaque
     */
    public TitleBarAppearance(Theme theme, Color captionColor, Color textColor, Color borderColor, Corners corners) {
        Objects.requireNonNull(theme, "theme");
        Objects.requireNonNull(corners, "corners");
        for (Color color : new Color[]{captionColor, textColor, borderColor}) {
            if (color != null && color.getOpacity() != 1) {
                throw new IllegalArgumentException("Native frame colors must be opaque.");
            }
        }
        this.theme = theme;
        this.captionColor = captionColor;
        this.textColor = textColor;
        this.borderColor = borderColor;
        this.corners = corners;
    }
}
