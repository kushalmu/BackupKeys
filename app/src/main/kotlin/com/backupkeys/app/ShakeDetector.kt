package com.backupkeys.app

import kotlin.math.sqrt

/**
 * Pure-Kotlin 3D Shake Detector with zero Android framework imports so it is
 * directly unit-testable on the JVM.
 *
 * Uses a low-pass gravity filter, Schmitt-trigger hysteresis, and an optional
 * dot-product axis-reversal check to separate real back-and-forth shakes from
 * table bumps, wrist tilts, and continuous jitter.
 */
class ShakeDetector {
    private var gravityInit = false
    private var gx = 0f
    private var gy = 0f
    private var gz = 0f

    private var armedForPeak = true
    private var peakActive = false
    private var firstPeakMs = 0L
    private var firstPeakX = 0f
    private var firstPeakY = 0f
    private var firstPeakZ = 0f
    private var lastFireMs = Long.MIN_VALUE / 4

    fun reset() {
        gravityInit = false
        gx = 0f
        gy = 0f
        gz = 0f
        armedForPeak = true
        peakActive = false
        firstPeakMs = 0L
        firstPeakX = 0f
        firstPeakY = 0f
        firstPeakZ = 0f
        lastFireMs = Long.MIN_VALUE / 4
    }

    /**
     * Feeds one accelerometer sample (x, y, z in m/s^2) at monotonic timestamp [nowMs].
     * Returns true when a shake gesture is detected.
     */
    fun onSample(
        x: Float,
        y: Float,
        z: Float,
        nowMs: Long,
        sensitivity: Int,
        mode: ShakeMode,
        cooldownMs: Long
    ): Boolean {
        if (!gravityInit) {
            gx = x
            gy = y
            gz = z
            gravityInit = true
            return false
        }

        val alpha = 0.80f
        gx = alpha * gx + (1f - alpha) * x
        gy = alpha * gy + (1f - alpha) * y
        gz = alpha * gz + (1f - alpha) * z

        val lx = x - gx
        val ly = y - gy
        val lz = z - gz
        val linearMag = sqrt(lx * lx + ly * ly + lz * lz)

        val threshold = thresholdFor(sensitivity)
        val rearmThreshold = threshold * 0.55f

        if (linearMag < rearmThreshold) {
            armedForPeak = true
            peakActive = false
        }

        if (firstPeakMs > 0L && nowMs - firstPeakMs > 900L) {
            firstPeakMs = 0L
        }

        val cooldownOk = nowMs - lastFireMs > cooldownMs

        if (mode == ShakeMode.QUICK) {
            val quickThreshold = threshold * 1.15f
            if (armedForPeak && linearMag > quickThreshold && cooldownOk) {
                armedForPeak = false
                firstPeakMs = 0L
                lastFireMs = nowMs
                return true
            }
            return false
        }

        // STRICT: require 2 distinct swings in roughly opposite directions.
        if (armedForPeak && !peakActive && linearMag > threshold && cooldownOk) {
            peakActive = true
            armedForPeak = false
            if (firstPeakMs > 0L && nowMs - firstPeakMs in 80L..850L) {
                val dot = (lx * firstPeakX) + (ly * firstPeakY) + (lz * firstPeakZ)
                if (dot <= 0f) {
                    firstPeakMs = 0L
                    lastFireMs = nowMs
                    return true
                } else {
                    firstPeakMs = nowMs
                    firstPeakX = lx
                    firstPeakY = ly
                    firstPeakZ = lz
                }
            } else {
                firstPeakMs = nowMs
                firstPeakX = lx
                firstPeakY = ly
                firstPeakZ = lz
            }
        }
        return false
    }

    companion object {
        /**
         * Maps sensitivity (1..10) to linear acceleration threshold in m/s^2.
         * 10 (most sensitive) -> ~5.5 m/s^2; 5 (balanced) -> ~10.0 m/s^2; 1 (firm) -> ~13.6 m/s^2.
         */
        fun thresholdFor(sensitivity: Int): Float =
            14.5f - (sensitivity.coerceIn(1, 10) * 0.9f)
    }
}
