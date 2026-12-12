package org.a8043.cwaFX.window;

import lombok.Value;

import java.util.Set;

/**
 * Immutable snapshot of title bar modes and features supported by the operating system.
 * This describes OS support independently of JavaFX module access or native call success.
 * Unsupported explicit requests fail rather than silently falling back.
 *
 * <p>The current backend supports enhanced modes on Windows 10/11 and reports the
 * documented appearance features on Windows 11 build 22000 and later. Other platforms
 * support SYSTEM mode only. Obtain the current snapshot with
 * {@link WindowCreator#getTitleBarCapabilities()}.
 */
@Value
public class TitleBarCapabilities {
    /**
     * Supported rendering modes.
     *
     * @return an unmodifiable set of modes
     */
    Set<TitleBarMode> modes;
    /**
     * Supported native features; availability can also depend on the selected mode.
     *
     * @return an unmodifiable set of features
     */
    Set<Feature> features;

    /**
     * Native capabilities that can be queried independently of window creation.
     */
    public enum Feature {
        /**
         * Explicit native light/dark appearance.
         */
        THEME,
        /**
         * Native caption background color in NATIVE mode.
         */
        CAPTION_COLOR,
        /**
         * Native caption text color in NATIVE mode.
         */
        TEXT_COLOR,
        /**
         * Native window border color.
         */
        BORDER_COLOR,
        /**
         * Native corner preferences, subject to window state and system policy.
         */
        CORNERS,
        /**
         * Windows 11 Snap layouts; system settings and window constraints still apply.
         */
        SNAP_LAYOUTS
    }

    /**
     * Creates a snapshot by defensively copying both sets.
     *
     * @param modes    the non-null supported modes, without null elements
     * @param features the non-null supported features, without null elements
     * @throws NullPointerException if either set or any element is {@code null}
     */
    public TitleBarCapabilities(Set<TitleBarMode> modes, Set<Feature> features) {
        this.modes = Set.copyOf(modes);
        this.features = Set.copyOf(features);
    }

    /**
     * Tests whether the OS supports a title bar mode without creating a window.
     *
     * @param mode the non-null mode to test
     * @return whether the mode is supported; JavaFX access is checked separately at creation
     */
    public boolean supports(TitleBarMode mode) {
        return modes.contains(mode);
    }

    /**
     * Tests OS support for a native feature. A supported feature need not apply to every mode;
     * for example, caption and text colors are valid only in NATIVE mode.
     *
     * @param feature the non-null feature to test
     * @return whether the OS supports the feature, subject to system settings and window state
     */
    public boolean supports(Feature feature) {
        return features.contains(feature);
    }

    void validate(TitleBarMode mode, TitleBarAppearance appearance) {
        if (!supports(mode)) throw new UnsupportedOperationException("Title bar mode is unavailable: " + mode);
        if (mode == TitleBarMode.CUSTOM && (appearance.getCaptionColor() != null || appearance.getTextColor() != null)) {
            throw new IllegalArgumentException("Style CUSTOM caption/text with CSS; native colors only apply to NATIVE mode.");
        }
        if (appearance.getTheme() != TitleBarAppearance.Theme.SYSTEM) require(Feature.THEME);
        if (appearance.getCaptionColor() != null) require(Feature.CAPTION_COLOR);
        if (appearance.getTextColor() != null) require(Feature.TEXT_COLOR);
        if (appearance.getBorderColor() != null) require(Feature.BORDER_COLOR);
        if (appearance.getCorners() != TitleBarAppearance.Corners.SYSTEM) require(Feature.CORNERS);
    }

    private void require(Feature feature) {
        if (!supports(feature))
            throw new UnsupportedOperationException("Native title bar feature is unavailable: " + feature);
    }
}
