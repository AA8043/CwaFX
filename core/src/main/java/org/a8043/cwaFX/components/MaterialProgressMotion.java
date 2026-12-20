package org.a8043.cwaFX.components;

/**
 * Time-based animation state, independent of pulses, layout, and the JavaFX toolkit.
 */
final class MaterialProgressMotion {
    static final double CYCLE_MILLIS = 1800;
    static final double RETARGET_MILLIS = 50;
    static final double CROSSFADE_MILLIS = 150;

    private boolean indeterminate;
    private double displayed;
    private double from;
    private double target;
    private double segmentStart;
    private double segmentDuration;
    private boolean moving;
    private double determinateOpacity;
    private double indeterminateOpacity;
    private double determinateFrom;
    private double indeterminateFrom;
    private double fadeStart;
    private boolean fading;
    private double phase;
    private double lastTick = Double.NaN;

    MaterialProgressMotion(double progress) {
        settle(progress);
    }

    void tick(double now, double progress, double duration) {
        advanceProgress(now);
        advanceFade(now);

        boolean nextIndeterminate = progress < 0;
        boolean modeChanged = nextIndeterminate != indeterminate;
        if (modeChanged) {
            // Reset only while the determinate bar is completely transparent.
            if (!nextIndeterminate && determinateOpacity == 0) displayed = 0;
            indeterminate = nextIndeterminate;
            determinateFrom = determinateOpacity;
            indeterminateFrom = indeterminateOpacity;
            fadeStart = now;
            fading = true;
        }

        if (!indeterminate) {
            double latest = normalize(progress);
            if (duration == 0) {
                displayed = target = latest;
                moving = false;
            } else if ((latest != target || modeChanged || (moving && duration != segmentDuration))
                       && (modeChanged || !moving || now - segmentStart >= RETARGET_MILLIS)) {
                // There is only one segment. Updates between these points are read from the
                // latest progress property, never retained as queued animations or callbacks.
                from = displayed;
                target = latest;
                segmentStart = now;
                segmentDuration = duration;
                moving = from != target;
            }
        }

        if (!Double.isNaN(lastTick) && (indeterminate || indeterminateOpacity > 0)) {
            phase = (phase + Math.max(0, now - lastTick) / CYCLE_MILLIS) % 1;
        }
        lastTick = now;
    }

    private void advanceProgress(double now) {
        if (!moving) return;
        double fraction = (now - segmentStart) / segmentDuration;
        displayed = MaterialEasing.interpolate(MaterialEasing.STANDARD, from, target, fraction);
        if (fraction >= 1) moving = false;
    }

    private void advanceFade(double now) {
        if (!fading) return;
        double fraction = (now - fadeStart) / CROSSFADE_MILLIS;
        determinateOpacity = MaterialEasing.interpolate(indeterminate
                ? MaterialEasing.STANDARD_ACCELERATE : MaterialEasing.STANDARD_DECELERATE,
            determinateFrom, indeterminate ? 0 : 1, fraction);
        indeterminateOpacity = MaterialEasing.interpolate(indeterminate
                ? MaterialEasing.STANDARD_DECELERATE : MaterialEasing.STANDARD_ACCELERATE,
            indeterminateFrom, indeterminate ? 1 : 0, fraction);
        if (fraction >= 1) fading = false;
    }

    void settle(double progress) {
        indeterminate = progress < 0;
        displayed = target = normalize(progress);
        determinateOpacity = indeterminate ? 0 : 1;
        indeterminateOpacity = indeterminate ? 1 : 0;
        moving = fading = false;
        resetClock();
    }

    void resetClock() {
        lastTick = Double.NaN;
    }

    boolean isActive() {
        return indeterminate || moving || fading;
    }

    double displayed() {
        return displayed;
    }

    double determinateOpacity() {
        return determinateOpacity;
    }

    double indeterminateOpacity() {
        return indeterminateOpacity;
    }

    double phase() {
        return phase;
    }

    static double normalize(double progress) {
        return Double.isNaN(progress) ? 0 : Math.clamp(progress, 0, 1);
    }

    /**
     * The head leads the tail by 300ms. Both endpoints travel beyond the clip before
     * wrapping, so neither endpoint's reset can be seen. Applying the same monotonic
     * token to delayed endpoints keeps their order and produces growth, then shrinkage.
     */
    static Segment segment(double phase) {
        double time = (phase - Math.floor(phase)) * CYCLE_MILLIS;
        double head = MaterialEasing.interpolate(MaterialEasing.STANDARD, -0.05, 1.05, time / 1500);
        double tail = MaterialEasing.interpolate(MaterialEasing.STANDARD, -0.05, 1.05, (time - 300) / 1500);
        return new Segment(tail, head);
    }

    record Segment(double tail, double head) {
    }
}
