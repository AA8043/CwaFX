package org.a8043.cwaFX.components;

import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ObjectProperty;
import javafx.css.*;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.Skin;
import javafx.util.Duration;

import java.util.List;

/**
 * A ProgressBar with Material motion and coalesced, smoothly animated progress updates.
 * The inherited progress property always contains the requested value, independently of
 * the animated display. Construct and use on the JavaFX application thread.
 */
public class MaterialProgressBar extends ProgressBar {
    static final Duration DEFAULT_ANIMATION_DURATION = Duration.millis(200);
    private static final String USER_AGENT_STYLESHEET = MaterialProgressBar.class
        .getResource("/defaultStyles/material-progress-bar.css").toExternalForm();
    private static final StyleablePropertyFactory<MaterialProgressBar> CSS_FACTORY =
        new StyleablePropertyFactory<>(ProgressBar.getClassCssMetaData());
    private static final CssMetaData<MaterialProgressBar, Boolean> ANIMATED_META =
        CSS_FACTORY.createBooleanCssMetaData("-fx-progress-animated", bar -> bar.animated, true, false);
    private static final CssMetaData<MaterialProgressBar, Duration> ANIMATION_DURATION_META =
        CSS_FACTORY.createDurationCssMetaData("-fx-progress-animation-duration", bar -> bar.animationDuration,
            DEFAULT_ANIMATION_DURATION, false);

    private final StyleableBooleanProperty animated = new SimpleStyleableBooleanProperty(
        ANIMATED_META, this, "animated", true);
    private final StyleableObjectProperty<Duration> animationDuration = new SimpleStyleableObjectProperty<>(
        ANIMATION_DURATION_META, this, "animationDuration", DEFAULT_ANIMATION_DURATION);

    /**
     * Creates an indeterminate progress bar.
     */
    public MaterialProgressBar() {
        this(INDETERMINATE_PROGRESS);
    }

    /**
     * Creates a progress bar initialized to the supplied value without an entrance animation.
     *
     * @param progress a fraction from zero to one, or a negative value for indeterminate progress
     */
    public MaterialProgressBar(double progress) {
        super(progress);
        getStyleClass().add("material-progress-bar");
    }

    /**
     * {@return whether motion is enabled; the default is true}
     */
    public final boolean isAnimated() {
        return animated.get();
    }

    /**
     * Enables motion, or immediately settles progress and shows a static indeterminate indicator.
     *
     * @param value whether motion is enabled
     */
    public final void setAnimated(boolean value) {
        animated.set(value);
    }

    /**
     * {@return the bindable, CSS-styleable animation switch}
     */
    public final BooleanProperty animatedProperty() {
        return animated;
    }

    /**
     * {@return the configured duration of a determinate progress interpolation}
     */
    public final Duration getAnimationDuration() {
        return animationDuration.get();
    }

    /**
     * Sets the duration for determinate progress changes. Zero settles immediately;
     * null, negative, unknown, and infinite durations use the default of 200 milliseconds.
     *
     * @param value the duration of an interpolation
     */
    public final void setAnimationDuration(Duration value) {
        animationDuration.set(value);
    }

    /**
     * {@return the bindable, CSS-styleable interpolation duration}
     */
    public final ObjectProperty<Duration> animationDurationProperty() {
        return animationDuration;
    }

    double effectiveAnimationMillis() {
        Duration value = getAnimationDuration();
        double millis = value == null ? Double.NaN : value.toMillis();
        return Double.isFinite(millis) && millis >= 0 ? millis : DEFAULT_ANIMATION_DURATION.toMillis();
    }

    @Override
    protected Skin<?> createDefaultSkin() {
        return new MaterialProgressBarSkin(this);
    }

    @Override
    public String getUserAgentStylesheet() {
        return USER_AGENT_STYLESHEET;
    }

    /**
     * {@return CSS metadata including the inherited ProgressBar properties}
     */
    public static List<CssMetaData<? extends Styleable, ?>> getClassCssMetaData() {
        return CSS_FACTORY.getCssMetaData();
    }

    @Override
    public List<CssMetaData<? extends Styleable, ?>> getControlCssMetaData() {
        return getClassCssMetaData();
    }
}
