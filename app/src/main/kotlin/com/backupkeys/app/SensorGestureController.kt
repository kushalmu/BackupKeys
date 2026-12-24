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
        if (!screenInteractive) {
            unregisterAll()
            return
        }
        val needAccel = prefs.shakeEnabled || prefs.flipEnabled || prefs.backTapEnabled
        val needProx = prefs.proxEnabled

        if (needAccel && accelSensor != null) {
            // V2: use SENSOR_DELAY_UI (~16 Hz) when Shake or Back-Tap is active so fast swings aren't missed.
            val desiredDelay = if (prefs.shakeEnabled || prefs.backTapEnabled) {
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

        // 1. V2 Shake detector (3D linear accel + Schmitt hysteresis + axis reversal)
        if (prefs.shakeEnabled && prefs.shakeAction != BackupAction.NONE) {
            val fired = shakeDetector.onSample(
                x = x,
                y = y,
                z = z,
                nowMs = now,
                sensitivity = prefs.shakeSensitivity,
                mode = prefs.shakeMode,
                cooldownMs = prefs.shakeCooldownMs
            )
            if (fired) {
                ActionExecutor.run(context, prefs.shakeAction, haptic = true)
            }
        }

        // 2. Flip face-down detector
        if (prefs.flipEnabled && prefs.flipAction != BackupAction.NONE) {
            smoothedZ = smoothedZ * 0.72f + z * 0.28f
            if (smoothedZ > 4.5f) {
                sawFaceUp = true
                faceDownSinceMs = 0L
            } else if (sawFaceUp && smoothedZ < -7.2f) {
                if (faceDownSinceMs == 0L) {
                    faceDownSinceMs = now
                } else if (now - faceDownSinceMs > 380L && now - lastFlipFireMs > prefs.flipCooldownMs) {
                    sawFaceUp = false
                    faceDownSinceMs = 0L
                    lastFlipFireMs = now
                    ActionExecutor.run(context, prefs.flipAction, haptic = true)
                }
            } else {
                faceDownSinceMs = 0L
            }
        }

        // 3. Back double-tap detector (experimental Z-axis sharp impulse pair)
        if (prefs.backTapEnabled && prefs.backTapAction != BackupAction.NONE) {
            if (!zInitialized) {
                prevZ = z
                zInitialized = true
            } else {
                val dz = abs(z - prevZ)
                prevZ = z
                val tapThreshold = 13.0f - (prefs.backTapSensitivity * 0.9f)
                if (dz > tapThreshold && now - lastBackTapFireMs > prefs.backTapCooldownMs) {
                    if (firstTapSpikeMs > 0L && now - firstTapSpikeMs in 130L..480L) {
                        firstTapSpikeMs = 0L
                        lastBackTapFireMs = now
                        ActionExecutor.run(context, prefs.backTapAction, haptic = true)
                    } else if (now - firstTapSpikeMs > 480L) {
                        firstTapSpikeMs = now
                    }
                }
            }
        }
    }

    private fun handleProximity(distance: Float, maxRange: Float, now: Long) {
        if (!prefs.proxEnabled || prefs.proxAction == BackupAction.NONE) return
        if (audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION) return

        val near = distance < maxRange && distance < 4.0f
        if (near && !proxIsNear) {
            proxIsNear = true
            proxNearSinceMs = now
        } else if (!near && proxIsNear) {
            proxIsNear = false
            val heldMs = now - proxNearSinceMs
            if (heldMs in 60L..1100L && now - lastProxFireMs > prefs.proxCooldownMs) {
                lastProxFireMs = now
                ActionExecutor.run(context, prefs.proxAction, haptic = true)
            }
        }
    }

    companion object {
        fun shakeThreshold(sensitivity: Int): Float =
            ShakeDetector.thresholdFor(sensitivity)
    }
}
