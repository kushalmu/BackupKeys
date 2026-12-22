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
import kotlin.math.sqrt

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

    // V2 Shake state: 3D gravity low-pass + Schmitt trigger + axis reversal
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
    private var lastShakeFireMs = 0L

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
        gravityInit = false
        armedForPeak = true
        peakActive = false
        firstPeakMs = 0L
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
            if (!gravityInit) {
                gx = x
                gy = y
                gz = z
                gravityInit = true
            } else {
                val alpha = 0.80f
                gx = alpha * gx + (1f - alpha) * x
                gy = alpha * gy + (1f - alpha) * y
                gz = alpha * gz + (1f - alpha) * z

                val lx = x - gx
                val ly = y - gy
                val lz = z - gz
                val linearMag = sqrt(lx * lx + ly * ly + lz * lz)

                val threshold = shakeThreshold(prefs.shakeSensitivity)
                val rearmThreshold = threshold * 0.55f

                // Re-arm once acceleration settles back down (prevents continuous timer resets).
                if (linearMag < rearmThreshold) {
                    armedForPeak = true
                    peakActive = false
                }

                // Clear stale first peak after 900ms.
                if (firstPeakMs > 0L && now - firstPeakMs > 900L) {
                    firstPeakMs = 0L
                }

                val cooldownOk = now - lastShakeFireMs > prefs.shakeCooldownMs

                if (prefs.shakeMode == ShakeMode.QUICK) {
                    val quickThreshold = threshold * 1.15f
                    if (armedForPeak && linearMag > quickThreshold && cooldownOk) {
                        armedForPeak = false
                        firstPeakMs = 0L
                        lastShakeFireMs = now
                        ActionExecutor.run(context, prefs.shakeAction, haptic = true)
                    }
                } else {
                    // STRICT: require 2 distinct swings in roughly opposite directions.
                    if (armedForPeak && !peakActive && linearMag > threshold && cooldownOk) {
                        peakActive = true
                        armedForPeak = false
                        if (firstPeakMs > 0L && now - firstPeakMs in 80L..850L) {
                            val dot = (lx * firstPeakX) + (ly * firstPeakY) + (lz * firstPeakZ)
                            // Negative dot product confirms a real back-and-forth shake (not a table bump).
                            if (dot <= 0f) {
                                firstPeakMs = 0L
                                lastShakeFireMs = now
                                ActionExecutor.run(context, prefs.shakeAction, haptic = true)
                            } else {
                                // Same direction impulse: treat this as the fresh starting peak.
                                firstPeakMs = now
                                firstPeakX = lx
                                firstPeakY = ly
                                firstPeakZ = lz
                            }
                        } else {
                            firstPeakMs = now
                            firstPeakX = lx
                            firstPeakY = ly
                            firstPeakZ = lz
                        }
                    }
                }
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
        /**
         * Maps sensitivity (1..10) to linear acceleration threshold in m/s^2.
         * 10 (most sensitive) -> ~5.5 m/s^2; 5 (balanced) -> ~10.0 m/s^2; 1 (firm) -> ~13.6 m/s^2.
         */
        fun shakeThreshold(sensitivity: Int): Float =
            14.5f - (sensitivity.coerceIn(1, 10) * 0.9f)
    }
}
