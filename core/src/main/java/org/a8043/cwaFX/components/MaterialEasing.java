package org.a8043.cwaFX.components;

import javafx.animation.Interpolator;

/**
 * Material 3 motion easing tokens shared by component animations.
 */
final class MaterialEasing {
    static final Interpolator STANDARD = Interpolator.ofSpline(0.2, 0, 0, 1);
    static final Interpolator STANDARD_ACCELERATE = Interpolator.ofSpline(0.3, 0, 1, 1);
    static final Interpolator STANDARD_DECELERATE = Interpolator.ofSpline(0, 0, 0, 1);

    private MaterialEasing() {
    }

    static double interpolate(Interpolator token, double from, double to, double fraction) {
        return token.interpolate(from, to, Math.clamp(fraction, 0, 1));
    }
}
