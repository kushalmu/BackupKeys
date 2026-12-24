package com.backupkeys.app

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Pure-Kotlin deterministic Back-Tap detector (zero Android imports, fully JVM unit-testable).
 *
 * Combines 7 physics checks to maximize both accuracy and precision without ML bloat:
 *  1. High-pass linear acceleration baseline (works in any phone orientation)
 *  2. Z-axis dominance over horizontal X/Y motion (rejects walking & side bumps)
 *  3. Optional gyroscope veto (rejects picking up, tilting, or shaking the phone)
 *  4. Quiet-before gate (prevents phantom chains during ongoing motion)
 *  5. Peak-and-settle hysteresis (prevents a single firm tap from double-counting)
 *  6. Same-polarity check (ignores single-tap rebound ring-down)
 *  7. Drop ceiling & tap-amplitude similarity matching
 */
class BackTapDetector {

    enum class Outcome(val label: String) {
        IDLE("Quiet"),
        TOO_WEAK("Too weak"),
        GYRO_MOTION("Rotation veto"),
        XY_MOTION("XY bump"),
        TOO_STRONG("Drop/slam"),
        UNSTABLE("Ongoing motion"),
        REBOUND("Rebound"),
        TOO_FAST("Too fast"),
        SIZE_MISMATCH("Uneven taps"),
        TAP_RECORDED("Tap ✓"),
        FIRED("TRIGGERED ✓")
    }

    data class SampleResult(
        val fired: Boolean,
        val outcome: Outcome,
        val zImpulse: Float,
        val xyImpulse: Float,
        val tapCount: Int
    )

    private var baselineInit = false
    private var bx = 0f
    private var by = 0f
    private var bz = 0f

    private var armed = true
    private var tapCount = 0
    private var lastTapMs = 0L
    private var lastTapSign = 0
    private var lastTapAmp = 0f
    private var lastMotionMs = Long.MIN_VALUE / 4
    private var lastFireMs = Long.MIN_VALUE / 4

    fun reset() {
        baselineInit = false
        bx = 0f; by = 0f; bz = 0f
        armed = true
        tapCount = 0
        lastTapMs = 0L
        lastTapSign = 0
        lastTapAmp = 0f
        lastMotionMs = Long.MIN_VALUE / 4
        lastFireMs = Long.MIN_VALUE / 4
    }

    fun onSample(
        x: Float,
        y: Float,
        z: Float,
        gyroMagRadPerSec: Float,
        hasGyro: Boolean,
        nowMs: Long,
        threshold: Float,
        strictness: BackTapStrictness,
        requiredTaps: Int,
        cooldownMs: Long
    ): SampleResult {
        if (!baselineInit) {
            bx = x; by = y; bz = z
            baselineInit = true
            return SampleResult(false, Outcome.IDLE, 0f, 0f, 0)
        }

        // High-pass linear impulse relative to slowly-tracked gravity/orientation baseline.
        val lx = x - bx
        val ly = y - by
        val lz = z - bz

        // Update baseline slowly when calm so sharp tap impulses aren't absorbed.
        val alpha = if (abs(lz) > threshold * 0.5f) 0.94f else 0.72f
        bx = alpha * bx + (1f - alpha) * x
        by = alpha * by + (1f - alpha) * y
        bz = alpha * bz + (1f - alpha) * z

        val absZ = abs(lz)
        val xyMax = max(abs(lx), abs(ly))
        val totalLin = sqrt(lx * lx + ly * ly + lz * lz)

        // Reset stale tap sequence after 560ms window.
        if (tapCount > 0 && nowMs - lastTapMs > MAX_TAP_GAP_MS) {
            tapCount = 0
            lastTapSign = 0
            lastTapAmp = 0f
        }

        // Track ongoing ambient motion for the quiet-before gate (only when no sequence started).
        val quietLimit = threshold * strictness.quietLimitRatio
        if (tapCount == 0 && totalLin > quietLimit && absZ < threshold) {
            lastMotionMs = nowMs
        }

        // Re-arm once Z impulse settles back below hysteresis.
        if (absZ < threshold * 0.48f) {
            armed = true
        }

        if (absZ < threshold) {
            return SampleResult(false, Outcome.IDLE, absZ, xyMax, tapCount)
        }

        // Respect cooldown.
        if (nowMs - lastFireMs <= cooldownMs) {
            return SampleResult(false, Outcome.IDLE, absZ, xyMax, tapCount)
        }

        // Require settle between taps to kill single-tap ring-down.
        if (!armed) {
            return SampleResult(false, Outcome.REBOUND, absZ, xyMax, tapCount)
        }

        // Drop / table slam ceiling.
        if (totalLin > DROP_CEILING_MS2) {
            armed = false
            tapCount = 0
            lastMotionMs = nowMs
            return SampleResult(false, Outcome.TOO_STRONG, absZ, xyMax, 0)
        }

        // Optional gyroscope rotation veto (kills pickups, tilts, swings).
        if (hasGyro && gyroMagRadPerSec > strictness.maxGyroRadPerSec) {
            armed = false
            tapCount = 0
            lastMotionMs = nowMs
            return SampleResult(false, Outcome.GYRO_MOTION, absZ, xyMax, 0)
        }

        // Z-axis dominance check (kills lateral shakes & side bumps).
        if (xyMax > 0.1f && absZ < xyMax * strictness.zDominanceRatio) {
            armed = false
            if (tapCount == 0) lastMotionMs = nowMs
            return SampleResult(false, Outcome.XY_MOTION, absZ, xyMax, tapCount)
        }

        // Quiet-before gate before tap #1.
        if (tapCount == 0 && nowMs - lastMotionMs < strictness.quietWindowMs) {
            armed = false
            return SampleResult(false, Outcome.UNSTABLE, absZ, xyMax, 0)
        }

        val sign = if (lz >= 0f) 1 else -1

        if (tapCount == 0) {
            armed = false
            tapCount = 1
            lastTapMs = nowMs
            lastTapSign = sign
            lastTapAmp = absZ
            return SampleResult(false, Outcome.TAP_RECORDED, absZ, xyMax, 1)
        }

        val gap = nowMs - lastTapMs
        if (gap < MIN_TAP_GAP_MS) {
            return SampleResult(false, Outcome.TOO_FAST, absZ, xyMax, tapCount)
        }

        // Same polarity rejects opposite-direction rebound after tap #1.
        if (sign != lastTapSign) {
            return SampleResult(false, Outcome.REBOUND, absZ, xyMax, tapCount)
        }

        // Similar tap amplitude (0.4x .. 2.6x) rejects bump + table rattle pairs.
        val ratio = absZ / lastTapAmp.coerceAtLeast(0.1f)
        if (ratio < 0.40f || ratio > 2.60f) {
            armed = false
            tapCount = 0
            return SampleResult(false, Outcome.SIZE_MISMATCH, absZ, xyMax, 0)
        }

        // Valid subsequent tap!
        armed = false
        tapCount += 1
        lastTapMs = nowMs
        lastTapAmp = absZ

        return if (tapCount >= requiredTaps.coerceIn(2, 3)) {
            val doneCount = tapCount
            tapCount = 0
            lastTapSign = 0
            lastTapAmp = 0f
            lastFireMs = nowMs
            SampleResult(true, Outcome.FIRED, absZ, xyMax, doneCount)
        } else {
            SampleResult(false, Outcome.TAP_RECORDED, absZ, xyMax, tapCount)
        }
    }

    companion object {
        const val MIN_TAP_GAP_MS = 140L
        const val MAX_TAP_GAP_MS = 560L
        const val DROP_CEILING_MS2 = 28.0f

        /**
         * Maps sensitivity (1..10) to Z-impulse threshold in m/s^2.
         * 10 (most sensitive, thick case) -> ~4.2 m/s^2
         * 5 (balanced) -> ~7.7 m/s^2
         * 1 (firm bare-glass taps) -> ~10.5 m/s^2
         */
        fun thresholdFor(sensitivity: Int, customThreshold: Float = 0f): Float {
            if (customThreshold > 0.5f) return customThreshold.coerceIn(3.5f, 22.0f)
            return 11.2f - (sensitivity.coerceIn(1, 10) * 0.7f)
        }
    }
}
