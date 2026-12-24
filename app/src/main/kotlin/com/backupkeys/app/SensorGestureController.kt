package com.backupkeys.app

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioManager
import android.os.PowerManager
import android.os.SystemClock
import kotlin.math.abs

/**
 * Battery-conscious sensor gesture controller.
 *
 * Caches all active configuration fields in primitive properties during [applyConfig]
 * so [onSensorChanged] performs zero SharedPreferences lookups and zero allocations.
 */
class SensorGestureController(
    private val context: Context,
    private val prefs: Prefs
) : SensorEventListener {

    private val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val accelSensor: Sensor? = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val proxSensor: Sensor? = sm.getDefaultSensor(Sensor.TYPE_PROXIMITY)

    private var screenInteractive = true
    private var accelRegistered = false
    private var currentAccelDelay = -1
    private var proxRegistered = false

    // Cached config (refreshed only on applyConfig() — zero hot-path overhead)
    private var cShakeEnabled = false
    private var cShakeSens = 5
    private var cShakeMode = ShakeMode.STRICT
    private var cShakeCooldown = 1500L
    private var cShakeAction = BackupAction.VOLUME_BAR

    private var cProxEnabled = false
    private var cProxCooldown = 1500L
    private var cProxAction = BackupAction.LOCK_SCREEN

    private var cFlipEnabled = false
    private var cFlipCooldown = 2000L
    private var cFlipAction = BackupAction.LOCK_SCREEN

    private var cBackTapEnabled = false
    private var cBackTapThreshold = 8.5f
    private var cBackTapCooldown = 1500L
    private var cBackTapAction = BackupAction.VOLUME_BAR

    // V2.1 Shake engine (pure Kotlin, unit-tested)
    private val shakeDetector = ShakeDetector()

    // Proximity wave state
    private var proxIsNear = false
    private var proxNearSinceMs = 0L
    private var lastProxFireMs = 0L

    // Flip face-down state
    private var smoothedZ = 9.8f
    private var sawFaceUp = false
    private var faceDownSinceMs = 0L
    private var lastFlipFireMs = 0L

    // Back double-tap state (experimental high-pass Z jerk)
    private var prevZ = 0f
    private var zInitialized = false
    private var firstTapSpikeMs = 0L
    private var lastBackTapFireMs = 0L

    init {
        screenInteractive = pm.isInteractive
    }

    fun setScreenInteractive(interactive: Boolean) {
        if (screenInteractive == interactive) return
        screenInteractive = interactive
        if (!interactive) {
            unregisterAll()
            resetDetectors()
        } else {
            applyConfig()
        }
    }

    fun applyConfig() {
        // Refresh cached primitives regardless of screen state.
        cShakeEnabled = prefs.shakeEnabled && prefs.shakeAction != BackupAction.NONE
        cShakeSens = prefs.shakeSensitivity
        cShakeMode = prefs.shakeMode
        cShakeCooldown = prefs.shakeCooldownMs
        cShakeAction = prefs.shakeAction

        cProxEnabled = prefs.proxEnabled && prefs.proxAction != BackupAction.NONE
        cProxCooldown = prefs.proxCooldownMs
        cProxAction = prefs.proxAction

        cFlipEnabled = prefs.flipEnabled && prefs.flipAction != BackupAction.NONE
        cFlipCooldown = prefs.flipCooldownMs
        cFlipAction = prefs.flipAction

        cBackTapEnabled = prefs.backTapEnabled && prefs.backTapAction != BackupAction.NONE
        cBackTapThreshold = 13.0f - (prefs.backTapSensitivity * 0.9f)
        cBackTapCooldown = prefs.backTapCooldownMs
        cBackTapAction = prefs.backTapAction

        if (!screenInteractive) {
            unregisterAll()
            return
        }

        val needAccel = cShakeEnabled || cFlipEnabled || cBackTapEnabled
        val needProx = cProxEnabled

        if (needAccel && accelSensor != null) {
            val desiredDelay = if (cShakeEnabled || cBackTapEnabled) {
                SensorManager.SENSOR_DELAY_UI
            } else {
                SensorManager.SENSOR_DELAY_NORMAL
            }
            if (!accelRegistered || currentAccelDelay != desiredDelay) {
                if (accelRegistered) {
                    sm.unregisterListener(this, accelSensor)
                }
                sm.registerListener(this, accelSensor, desiredDelay)
                accelRegistered = true
                currentAccelDelay = desiredDelay
            }
        } else if (accelRegistered) {
            if (accelSensor != null) {
                sm.unregisterListener(this, accelSensor)
            }
            accelRegistered = false
            currentAccelDelay = -1
        }

        if (needProx && proxSensor != null && !proxRegistered) {
            sm.registerListener(this, proxSensor, SensorManager.SENSOR_DELAY_NORMAL)
            proxRegistered = true
        } else if (!needProx && proxRegistered) {
            if (proxSensor != null) {
                sm.unregisterListener(this, proxSensor)
            }
            proxRegistered = false
        }
    }

    fun release() {
        unregisterAll()
        resetDetectors()
    }

    private fun unregisterAll() {
        if (accelRegistered || proxRegistered) {
            sm.unregisterListener(this)
            accelRegistered = false
            currentAccelDelay = -1
            proxRegistered = false
        }
    }

    private fun resetDetectors() {
        shakeDetector.reset()
        proxIsNear = false
        proxNearSinceMs = 0L
        sawFaceUp = false
        faceDownSinceMs = 0L
        zInitialized = false
        firstTapSpikeMs = 0L
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun onSensorChanged(event: SensorEvent) {
        if (!screenInteractive) return
        val now = SystemClock.elapsedRealtime()
        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> handleAccel(event.values, now)
            Sensor.TYPE_PROXIMITY -> handleProximity(event.values[0], event.sensor.maximumRange, now)
        }
    }

    private fun handleAccel(values: FloatArray, now: Long) {
        val x = values[0]
        val y = values[1]
        val z = values[2]

        if (cShakeEnabled) {
            if (shakeDetector.onSample(x, y, z, now, cShakeSens, cShakeMode, cShakeCooldown)) {
                ActionExecutor.run(context, cShakeAction, haptic = true)
            }
        }

        if (cFlipEnabled) {
            smoothedZ = smoothedZ * 0.72f + z * 0.28f
            if (smoothedZ > 4.5f) {
                sawFaceUp = true
                faceDownSinceMs = 0L
            } else if (sawFaceUp && smoothedZ < -7.2f) {
                if (faceDownSinceMs == 0L) {
                    faceDownSinceMs = now
                } else if (now - faceDownSinceMs > 380L && now - lastFlipFireMs > cFlipCooldown) {
                    sawFaceUp = false
                    faceDownSinceMs = 0L
                    lastFlipFireMs = now
                    ActionExecutor.run(context, cFlipAction, haptic = true)
                }
            } else {
                faceDownSinceMs = 0L
            }
        }

        if (cBackTapEnabled) {
            if (!zInitialized) {
                prevZ = z
                zInitialized = true
            } else {
                val dz = abs(z - prevZ)
                prevZ = z
                if (dz > cBackTapThreshold && now - lastBackTapFireMs > cBackTapCooldown) {
                    if (firstTapSpikeMs > 0L && now - firstTapSpikeMs in 130L..480L) {
                        firstTapSpikeMs = 0L
                        lastBackTapFireMs = now
                        ActionExecutor.run(context, cBackTapAction, haptic = true)
                    } else if (now - firstTapSpikeMs > 480L) {
                        firstTapSpikeMs = now
                    }
                }
            }
        }
    }

    private fun handleProximity(distance: Float, maxRange: Float, now: Long) {
        if (!cProxEnabled) return
        if (audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION) return

        val near = distance < maxRange && distance < 4.0f
        if (near && !proxIsNear) {
            proxIsNear = true
            proxNearSinceMs = now
        } else if (!near && proxIsNear) {
            proxIsNear = false
            val heldMs = now - proxNearSinceMs
            if (heldMs in 60L..1100L && now - lastProxFireMs > cProxCooldown) {
                lastProxFireMs = now
                ActionExecutor.run(context, cProxAction, haptic = true)
            }
        }
    }

    companion object {
        fun shakeThreshold(sensitivity: Int): Float =
            ShakeDetector.thresholdFor(sensitivity)
    }
}
