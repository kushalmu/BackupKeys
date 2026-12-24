package com.backupkeys.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShakeDetectorTest {

    private fun settleGravity(d: ShakeDetector, x: Float = 0f, y: Float = 0f, z: Float = 9.81f, startMs: Long = 0L): Long {
        var t = startMs
        repeat(20) {
            assertFalse(d.onSample(x, y, z, t, sensitivity = 5, mode = ShakeMode.STRICT, cooldownMs = 1500L))
            t += 60L
        }
        return t
    }

    @Test
    fun thresholdScalesMonotonically() {
        assertTrue(ShakeDetector.thresholdFor(10) < ShakeDetector.thresholdFor(5))
        assertTrue(ShakeDetector.thresholdFor(5) < ShakeDetector.thresholdFor(1))
        assertEquals(10.0f, ShakeDetector.thresholdFor(5), 0.01f)
    }

    @Test
    fun strictModeDetectsBackAndForthShake() {
        val d = ShakeDetector()
        var t = settleGravity(d)

        // First swing right (+X)
        assertFalse(d.onSample(15f, 0f, 9.81f, t, 5, ShakeMode.STRICT, 1500L))
        t += 60L
        // Return toward center so Schmitt trigger re-arms
        assertFalse(d.onSample(0f, 0f, 9.81f, t, 5, ShakeMode.STRICT, 1500L))
        t += 60L
        assertFalse(d.onSample(0f, 0f, 9.81f, t, 5, ShakeMode.STRICT, 1500L))
        t += 60L
        // Second swing left (-X, opposite direction)
        assertTrue(d.onSample(-16f, 0f, 9.81f, t, 5, ShakeMode.STRICT, 1500L))
    }

    @Test
    fun strictModeIgnoresSameDirectionDoubleBump() {
        val d = ShakeDetector()
        var t = settleGravity(d)

        assertFalse(d.onSample(15f, 0f, 9.81f, t, 5, ShakeMode.STRICT, 1500L))
        t += 60L
        assertFalse(d.onSample(0f, 0f, 9.81f, t, 5, ShakeMode.STRICT, 1500L))
        t += 60L
        assertFalse(d.onSample(0f, 0f, 9.81f, t, 5, ShakeMode.STRICT, 1500L))
        t += 60L
        // Same direction (+X again) should NOT fire in STRICT mode
        assertFalse(d.onSample(15f, 0f, 9.81f, t, 5, ShakeMode.STRICT, 1500L))
    }

    @Test
    fun strictModeEnforcesCooldown() {
        val d = ShakeDetector()
        var t = settleGravity(d)

        // First valid shake
        assertFalse(d.onSample(16f, 0f, 9.81f, t, 5, ShakeMode.STRICT, 1500L)); t += 60L
        assertFalse(d.onSample(0f, 0f, 9.81f, t, 5, ShakeMode.STRICT, 1500L)); t += 60L
        assertFalse(d.onSample(0f, 0f, 9.81f, t, 5, ShakeMode.STRICT, 1500L)); t += 60L
        assertTrue(d.onSample(-16f, 0f, 9.81f, t, 5, ShakeMode.STRICT, 1500L)); t += 180L

        // Immediate follow-up shake within cooldown must NOT fire
        assertFalse(d.onSample(16f, 0f, 9.81f, t, 5, ShakeMode.STRICT, 1500L)); t += 60L
        assertFalse(d.onSample(0f, 0f, 9.81f, t, 5, ShakeMode.STRICT, 1500L)); t += 60L
        assertFalse(d.onSample(-16f, 0f, 9.81f, t, 5, ShakeMode.STRICT, 1500L))
    }

    @Test
    fun quickModeFiresOnSingleFirmFlick() {
        val d = ShakeDetector()
        val t = settleGravity(d)
        assertTrue(d.onSample(17f, 0f, 9.81f, t, 5, ShakeMode.QUICK, 1500L))
    }

    @Test
    fun ignoresGentleWalkingNoise() {
        val d = ShakeDetector()
        var t = settleGravity(d)
        repeat(40) { i ->
            val sway = if (i % 2 == 0) 2.8f else -2.8f
            assertFalse(d.onSample(sway, 1.5f, 9.81f, t, 5, ShakeMode.STRICT, 1500L))
            t += 60L
        }
    }

    @Test
    fun staleFirstPeakExpiresAfter900ms() {
        val d = ShakeDetector()
        var t = settleGravity(d)

        assertFalse(d.onSample(16f, 0f, 9.81f, t, 5, ShakeMode.STRICT, 1500L))
        // Settle quietly for > 900ms
        t = settleGravity(d, startMs = t + 60L)
        // Single opposite swing long after should NOT pair with the expired peak
        assertFalse(d.onSample(-16f, 0f, 9.81f, t, 5, ShakeMode.STRICT, 1500L))
    }

    @Test
    fun quickModeEnforcesCooldown() {
        val d = ShakeDetector()
        var t = settleGravity(d)
        assertTrue(d.onSample(18f, 0f, 9.81f, t, 5, ShakeMode.QUICK, 1500L)); t += 180L
        assertFalse(d.onSample(0f, 0f, 9.81f, t, 5, ShakeMode.QUICK, 1500L)); t += 120L
        assertFalse(d.onSample(-18f, 0f, 9.81f, t, 5, ShakeMode.QUICK, 1500L))
    }

    @Test
    fun resetClearsPendingPeakAndCooldown() {
        val d = ShakeDetector()
        var t = settleGravity(d)
        assertTrue(d.onSample(18f, 0f, 9.81f, t, 5, ShakeMode.QUICK, 5000L))
        d.reset()
        t = settleGravity(d, startMs = t + 100L)
        assertTrue(d.onSample(18f, 0f, 9.81f, t, 5, ShakeMode.QUICK, 5000L))
    }

    @Test
    fun sensitivityClampsSafelyToBounds() {
        assertEquals(ShakeDetector.thresholdFor(1), ShakeDetector.thresholdFor(-5), 0.001f)
        assertEquals(ShakeDetector.thresholdFor(10), ShakeDetector.thresholdFor(99), 0.001f)
    }

    @Test
    fun ignoresContinuousSingleSideJitter() {
        val d = ShakeDetector()
        var t = settleGravity(d)
        // Hold a steady high value without returning below hysteresis threshold
        var fires = 0
        repeat(15) {
            if (d.onSample(16f, 0f, 9.81f, t, 5, ShakeMode.STRICT, 1500L)) fires++
            t += 60L
        }
        assertEquals(0, fires)
    }
}
