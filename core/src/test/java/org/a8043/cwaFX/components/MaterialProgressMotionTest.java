package org.a8043.cwaFX.components;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MaterialProgressMotionTest {
    @Test
    void interpolatesForwardAndBackwardAndRetargetsWithoutPositionJumps() {
        MaterialProgressMotion motion = new MaterialProgressMotion(0.2);
        motion.tick(0, 0.8, 200);
        assertEquals(0.2, motion.displayed());
        motion.tick(100, 0.8, 200);
        double midway = motion.displayed();
        assertTrue(midway > 0.2 && midway < 0.8);
        motion.tick(100, 0.1, 200);
        assertEquals(midway, motion.displayed(), 1e-12);
        motion.tick(200, 0.1, 200);
        assertTrue(motion.displayed() < midway && motion.displayed() > 0.1);
        motion.tick(300, 0.1, 200);
        assertEquals(0.1, motion.displayed(), 1e-12);
        assertFalse(motion.isActive());
    }

    @Test
    void throttlesRetargetingAndConvergesAfterThousandsOfLatestValueUpdates() {
        MaterialProgressMotion motion = new MaterialProgressMotion(0);
        motion.tick(0, 0.1, 200);
        motion.tick(20, 0.1, 200);
        double expected = motion.displayed();
        // All targets within this throttle window collapse into the final sample.
        for (int update = 1; update <= 1000; update++) {
            motion.tick(20, update / 1000.0, 200);
            assertEquals(expected, motion.displayed(), 1e-12);
        }
        double previous = motion.displayed();
        for (int millis = 21; millis <= 2000; millis++) {
            motion.tick(millis, 1, 200);
            assertTrue(motion.displayed() >= previous);
            assertTrue(motion.displayed() <= 1);
            previous = motion.displayed();
        }
        assertEquals(1, motion.displayed());
        assertFalse(motion.isActive());

        motion = new MaterialProgressMotion(0);
        for (int millis = 0; millis <= 2000; millis++) {
            motion.tick(millis, millis / 2000.0, 200);
        }
        assertTrue(motion.displayed() > 0.9, "Continuous updates must keep up with a download");
        for (int millis = 2001; millis <= 2250; millis++) motion.tick(millis, 1, 200);
        assertEquals(1, motion.displayed(), 1e-12);
        assertFalse(motion.isActive());
    }

    @Test
    void crossfadesAndCanReverseModesMidTransitionWithoutJumping() {
        MaterialProgressMotion motion = new MaterialProgressMotion(-1);
        motion.tick(0, -1, 200);
        motion.tick(100, 0.7, 200);
        assertEquals(0, motion.displayed());
        assertEquals(0, motion.determinateOpacity());
        assertEquals(1, motion.indeterminateOpacity());
        motion.tick(175, 0.7, 200);
        assertTrue(motion.displayed() > 0 && motion.displayed() < 0.7);
        double determinateOpacity = motion.determinateOpacity();
        double indeterminateOpacity = motion.indeterminateOpacity();
        double displayed = motion.displayed();
        assertTrue(determinateOpacity > 0 && determinateOpacity < 1);
        assertTrue(indeterminateOpacity > 0 && indeterminateOpacity < 1);
        motion.tick(175, -1, 200);
        assertEquals(determinateOpacity, motion.determinateOpacity());
        assertEquals(indeterminateOpacity, motion.indeterminateOpacity());
        assertEquals(displayed, motion.displayed());
        motion.tick(325, -1, 200);
        assertEquals(0, motion.determinateOpacity());
        assertEquals(1, motion.indeterminateOpacity());
        motion.tick(350, 0.3, 200);
        motion.tick(550, 0.3, 200);
        assertEquals(0.3, motion.displayed(), 1e-12);
        assertEquals(1, motion.determinateOpacity());
        assertEquals(0, motion.indeterminateOpacity());
        assertFalse(motion.isActive());
    }

    @Test
    void clippingMakesTheLoopContinuousAndSegmentsGrowThenShrink() {
        double previousTail = 0;
        double previousHead = 0;
        double previousWidth = 0;
        double largestWidth = 0;
        boolean grew = false;
        boolean shrank = false;
        for (int sample = 0; sample <= 1800; sample++) {
            MaterialProgressMotion.Segment segment = MaterialProgressMotion.segment(sample / 1800.0);
            assertTrue(Double.isFinite(segment.head()) && Double.isFinite(segment.tail()));
            assertTrue(segment.head() >= segment.tail());
            double tail = Math.clamp(segment.tail(), 0, 1);
            double head = Math.clamp(segment.head(), 0, 1);
            double width = head - tail;
            grew |= width > previousWidth + 1e-8;
            shrank |= width < previousWidth - 1e-8;
            largestWidth = Math.max(largestWidth, width);
            if (sample > 0 && sample < 1800) {
                assertTrue(tail >= previousTail);
                assertTrue(head >= previousHead);
                assertTrue(Math.abs(width - previousWidth) < 0.02);
            }
            previousWidth = width;
            previousTail = tail;
            previousHead = head;
        }
        assertTrue(grew && shrank);
        assertTrue(largestWidth > 0.2 && largestWidth < 0.95);
        // At each segment's wrap it is fully clipped. The other segment remains
        // visible and continuous across the wrap, for both primary and secondary.
        for (double boundary : new double[]{0, 0.5, 1}) {
            for (double offset : new double[]{0, 0.5}) {
                double before = clippedWidth(MaterialProgressMotion.segment(boundary + offset - 1e-7));
                double after = clippedWidth(MaterialProgressMotion.segment(boundary + offset + 1e-7));
                assertEquals(before, after, 1e-5);
            }
        }
        for (int sample = 0; sample < 1800; sample++) {
            double phase = sample / 1800.0;
            assertTrue(clippedWidth(MaterialProgressMotion.segment(phase))
                       + clippedWidth(MaterialProgressMotion.segment(phase + 0.5)) > 0,
                "A pursuing segment must remain on the track at time " + sample);
        }
    }

    @Test
    void pausePreservesPhaseAndSpecialValuesNeverProduceInvalidGeometry() {
        MaterialProgressMotion motion = new MaterialProgressMotion(-1);
        motion.tick(0, -1, 200);
        motion.tick(500, -1, 200);
        double phase = motion.phase();
        motion.settle(-1);
        motion.tick(100_000, -1, 200);
        assertEquals(phase, motion.phase());
        motion.tick(100_100, -1, 200);
        assertEquals(phase + 100 / 1800.0, motion.phase(), 1e-12);
        for (double progress : new double[]{Double.NaN, Double.NEGATIVE_INFINITY, -0.5, 0, 0.3, 2,
            Double.POSITIVE_INFINITY}) {
            motion.settle(progress);
            assertTrue(Double.isFinite(motion.displayed()));
            assertTrue(motion.displayed() >= 0 && motion.displayed() <= 1);
        }
        motion.settle(0);
        motion.tick(0, 0.8, 0);
        assertEquals(0.8, motion.displayed());
        assertFalse(motion.isActive());
    }

    private static double clippedWidth(MaterialProgressMotion.Segment segment) {
        return Math.clamp(segment.head(), 0, 1) - Math.clamp(segment.tail(), 0, 1);
    }
}
