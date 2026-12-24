package com.backupkeys.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackTapDetectorTest {

    private fun settle(
        d: BackTapDetector,
        startMs: Long = 0L,
        steps: Int = 20,
        thr: Float = 7.7f
    ): Long {
        var t = startMs
        repeat(steps) {
            d.onSample(0f, 0f, 9.81f, gyroMagRadPerSec = 0.05f, hasGyro = true, nowMs = t, threshold = thr, strictness = BackTapStrictness.BALANCED, requiredTaps = 2, cooldownMs = 1500L)
            t += 20L
        }
        return t
    }

    @Test
    fun detectsCleanDoubleTap() {
        val d = BackTapDetector()
        var t = settle(d)

        // Tap 1 (+Z impulse)
        val r1 = d.onSample(0.4f, 0.3f, 20.0f, 0.3f, true, t, 7.7f, BackTapStrictness.BALANCED, 2, 1500L)
        assertFalse(r1.fired)
        assertEquals(BackTapDetector.Outcome.TAP_RECORDED, r1.outcome)
        t += 20L

        // Settle back down (~200ms gap)
        t = settle(d, startMs = t, steps = 9)

        // Tap 2 (+Z impulse, similar amplitude)
        val r2 = d.onSample(0.2f, 0.4f, 20.5f, 0.25f, true, t, 7.7f, BackTapStrictness.BALANCED, 2, 1500L)
        assertTrue(r2.fired)
        assertEquals(BackTapDetector.Outcome.FIRED, r2.outcome)
    }

    @Test
    fun detectsCleanTripleTap() {
        val d = BackTapDetector()
        var t = settle(d)

        assertEquals(BackTapDetector.Outcome.TAP_RECORDED, d.onSample(0f, 0f, 20f, 0.2f, true, t, 7.7f, BackTapStrictness.BALANCED, 3, 1500L).outcome)
        t = settle(d, startMs = t + 20L, steps = 9)
        val r2 = d.onSample(0f, 0f, 20f, 0.2f, true, t, 7.7f, BackTapStrictness.BALANCED, 3, 1500L)
        assertFalse(r2.fired)
        assertEquals(2, r2.tapCount)
        t = settle(d, startMs = t + 20L, steps = 9)
        val r3 = d.onSample(0f, 0f, 19.5f, 0.2f, true, t, 7.7f, BackTapStrictness.BALANCED, 3, 1500L)
        assertTrue(r3.fired)
    }

    @Test
    fun rejectsSingleTapRebound() {
        val d = BackTapDetector()
        var t = settle(d)

        // Tap 1 (+Z)
        assertEquals(BackTapDetector.Outcome.TAP_RECORDED, d.onSample(0f, 0f, 20f, 0.2f, true, t, 7.7f, BackTapStrictness.BALANCED, 2, 1500L).outcome)
        t = settle(d, startMs = t + 20L, steps = 8)
        // Rebound (-Z opposite polarity) must NOT fire!
        val rebound = d.onSample(0f, 0f, -0.5f, 0.2f, true, t, 7.7f, BackTapStrictness.BALANCED, 2, 1500L)
        assertFalse(rebound.fired)
        assertEquals(BackTapDetector.Outcome.REBOUND, rebound.outcome)
    }

    @Test
    fun rejectsWhenGyroDetectsRotation() {
        val d = BackTapDetector()
        val t = settle(d)
        val res = d.onSample(0f, 0f, 20f, 4.0f, true, t, 7.7f, BackTapStrictness.BALANCED, 2, 1500L)
        assertFalse(res.fired)
        assertEquals(BackTapDetector.Outcome.GYRO_MOTION, res.outcome)
    }

    @Test
    fun rejectsLateralXYBump() {
        val d = BackTapDetector()
        val t = settle(d)
        val res = d.onSample(14f, 0f, 20f, 0.2f, true, t, 7.7f, BackTapStrictness.BALANCED, 2, 1500L)
        assertFalse(res.fired)
        assertEquals(BackTapDetector.Outcome.XY_MOTION, res.outcome)
    }

    @Test
    fun rejectsDropSlamAboveCeiling() {
        val d = BackTapDetector()
        val t = settle(d)
        val res = d.onSample(0f, 0f, 42f, 0.2f, true, t, 7.7f, BackTapStrictness.BALANCED, 2, 1500L)
        assertFalse(res.fired)
        assertEquals(BackTapDetector.Outcome.TOO_STRONG, res.outcome)
    }

    @Test
    fun rejectsDuringAmbientMotionQuietGate() {
        val d = BackTapDetector()
        var t = settle(d)
        // Ongoing moderate motion right before tap #1
        d.onSample(3.0f, 3.0f, 12.8f, 0.2f, true, t, 7.7f, BackTapStrictness.BALANCED, 2, 1500L)
        t += 40L
        val res = d.onSample(0f, 0f, 20f, 0.2f, true, t, 7.7f, BackTapStrictness.BALANCED, 2, 1500L)
        assertFalse(res.fired)
        assertEquals(BackTapDetector.Outcome.UNSTABLE, res.outcome)
    }

    @Test
    fun rejectsMismatchedTapAmplitudes() {
        val d = BackTapDetector()
        var t = settle(d)
        assertEquals(BackTapDetector.Outcome.TAP_RECORDED, d.onSample(0f, 0f, 18.0f, 0.2f, true, t, 7.7f, BackTapStrictness.BALANCED, 2, 1500L).outcome)
        t = settle(d, startMs = t + 20L, steps = 9)
        // Huge second spike (> 2.6x tap 1) should be rejected
        val r2 = d.onSample(0f, 0f, 33.5f, 0.2f, true, t, 7.7f, BackTapStrictness.BALANCED, 2, 1500L)
        assertFalse(r2.fired)
        assertEquals(BackTapDetector.Outcome.SIZE_MISMATCH, r2.outcome)
    }

    @Test
    fun customCalibratedThresholdOverridesSlider() {
        assertEquals(6.25f, BackTapDetector.thresholdFor(sensitivity = 2, customThreshold = 6.25f), 0.001f)
        assertEquals(7.7f, BackTapDetector.thresholdFor(sensitivity = 5, customThreshold = 0f), 0.01f)
    }
}
