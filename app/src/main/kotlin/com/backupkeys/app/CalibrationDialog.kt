package com.backupkeys.app

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Lightweight OLED interactive calibration & verification modal.
 * Zero extra Activities, zero dependencies, unregisters sensors cleanly on dismiss.
 */
object CalibrationDialog {

    fun showBackTap(activity: Activity, prefs: Prefs, onDone: () -> Unit) {
        val sm = activity.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val accel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val gyro = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        val hasGyro = gyro != null
        val reduce = UiTheme.shouldReduceEffects(activity, prefs)
        val p = UiTheme.palette(prefs, reduce)
        val theme = prefs.accentTheme

        val dialog = Dialog(activity)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        var verifying = false
        val samples = mutableListOf<Float>()
        val targetSamples = 3
        var calibratedThr = BackTapDetector.thresholdFor(prefs.backTapSensitivity, prefs.backTapCustomThreshold)
        var latestGyro = 0f
        var baselineInit = false
        var bx = 0f; var by = 0f; var bz = 0f
        var armedSample = true
        var lastSampleMs = 0L
        var peakZ = 0f
        var firedCount = 0

        val verifyDetector = BackTapDetector()

        // UI refs
        val eyebrow = TextView(activity)
        val title = TextView(activity)
        val subtitle = TextView(activity)
        val statusBadge = TextView(activity)
        val meterFill = View(activity)
        val meterMarker = View(activity)
        val meterTrack = FrameLayout(activity)
        val readout = TextView(activity)
        val dotsRow = LinearLayout(activity)
        val dots = (0 until targetSamples).map { View(activity) }
        val primaryBtn = TextView(activity)

        fun updateDots() {
            dots.forEachIndexed { idx, v ->
                val filled = idx < samples.size
                v.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (filled) UiTheme.MINT else Color.parseColor("#232732"))
                }
            }
        }

        fun setStatus(text: String, color: Int) {
            statusBadge.text = text
            statusBadge.setTextColor(color)
            statusBadge.background = UiTheme.pillDrawable(
                activity,
                Color.argb(28, Color.red(color), Color.green(color), Color.blue(color)),
                Color.argb(72, Color.red(color), Color.green(color), Color.blue(color)),
                99f
            )
        }

        fun enterVerifyPhase() {
            verifying = true
            verifyDetector.reset()
            firedCount = 0
            val sorted = samples.sorted()
            val median = sorted[sorted.size / 2]
            calibratedThr = (median * 0.65f).coerceIn(3.8f, 16.0f)
            // Also keep the slider roughly synced for readability.
            val approxSens = ((11.2f - calibratedThr) / 0.7f).toInt().coerceIn(1, 10)
            prefs.backTapSensitivity = approxSens
            prefs.backTapCustomThreshold = calibratedThr
            prefs.backTapEnabled = true
            BackupKeysService.instance?.applyConfig()

            eyebrow.text = "STEP 2 OF 2  ·  VERIFY"
            title.text = "Test ${prefs.backTapCount.label.lowercase()}"
            val t10 = (calibratedThr * 10f).toInt()
            subtitle.text = "Calibrated threshold: ${t10 / 10}.${t10 % 10} m/s² (${prefs.backTapStrictness.label}).\nNow ${prefs.backTapCount.label.lowercase()} the back of your phone to verify."
            dotsRow.visibility = View.GONE
            setStatus("WAITING FOR ${prefs.backTapCount.label.uppercase()}", theme.accentColor)
            primaryBtn.text = "Done"
        }

        val listener = object : SensorEventListener {
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            override fun onSensorChanged(event: SensorEvent) {
                val now = SystemClock.elapsedRealtime()
                if (event.sensor.type == Sensor.TYPE_GYROSCOPE) {
                    val wx = event.values[0]; val wy = event.values[1]; val wz = event.values[2]
                    latestGyro = sqrt(wx * wx + wy * wy + wz * wz)
                    return
                }
                val x = event.values[0]; val y = event.values[1]; val z = event.values[2]

                if (!verifying) {
                    // Calibration sampling phase: capture 3 clean, firm Z-dominant taps.
                    if (!baselineInit) {
                        bx = x; by = y; bz = z; baselineInit = true; return
                    }
                    val lx = x - bx; val ly = y - by; val lz = z - bz
                    val a = if (abs(lz) > 2.2f) 0.94f else 0.72f
                    bx = a * bx + (1f - a) * x
                    by = a * by + (1f - a) * y
                    bz = a * bz + (1f - a) * z

                    val absZ = abs(lz)
                    val xyMax = max(abs(lx), abs(ly))
                    if (absZ > peakZ) peakZ = absZ
                    if (absZ < 1.8f) armedSample = true

                    val w = meterTrack.width
                    if (w > 0) {
                        meterFill.pivotX = 0f
                        meterFill.scaleX = (absZ / 20f).coerceIn(0f, 1f)
                        meterMarker.translationX = ((3.5f / 20f) * w).coerceIn(0f, (w - dp(activity, 2f)).toFloat())
                    }
                    readout.text = "Z: ${fmt1(absZ)} m/s²  ·  XY: ${fmt1(xyMax)}  ·  Peak: ${fmt1(peakZ)}"

                    if (armedSample && absZ >= 3.5f && now - lastSampleMs > 320L) {
                        if (hasGyro && latestGyro > 2.8f) {
                            setStatus("ROTATION VETO — HOLD STEADY", UiTheme.AMBER)
                            armedSample = false
                        } else if (xyMax > 0.1f && absZ < xyMax * 1.15f) {
                            setStatus("SIDE BUMP — TAP FLAT ON BACK", UiTheme.AMBER)
                            armedSample = false
                        } else {
                            armedSample = false
                            lastSampleMs = now
                            samples.add(absZ)
                            updateDots()
                            ActionExecutor.tick(activity)
                            setStatus("TAP ${samples.size}/$targetSamples CAPTURED (${fmt1(absZ)})", UiTheme.MINT)
                            if (samples.size >= targetSamples) {
                                enterVerifyPhase()
                            }
                        }
                    }
                } else {
                    val res = verifyDetector.onSample(
                        x = x, y = y, z = z,
                        gyroMagRadPerSec = latestGyro,
                        hasGyro = hasGyro,
                        nowMs = now,
                        threshold = calibratedThr,
                        strictness = prefs.backTapStrictness,
                        requiredTaps = prefs.backTapCount.requiredTaps,
                        cooldownMs = 700L
                    )
                    val w = meterTrack.width
                    if (w > 0) {
                        meterFill.pivotX = 0f
                        meterFill.scaleX = (res.zImpulse / 20f).coerceIn(0f, 1f)
                        meterMarker.translationX = ((calibratedThr / 20f) * w).coerceIn(0f, (w - dp(activity, 2f)).toFloat())
                        (meterFill.background as? GradientDrawable)?.setColor(
                            if (res.fired) UiTheme.MINT else UiTheme.INK_PRIMARY
                        )
                    }
                    readout.text = "Z: ${fmt1(res.zImpulse)}  ·  XY: ${fmt1(res.xyImpulse)}  ·  Gyro: ${fmt1(latestGyro)} rad/s"

                    if (res.fired) {
                        firedCount++
                        ActionExecutor.tick(activity)
                        setStatus("DETECTED ✓ ($firedCount)", UiTheme.MINT)
                    } else if (res.outcome != BackTapDetector.Outcome.IDLE) {
                        val color = when (res.outcome) {
                            BackTapDetector.Outcome.TAP_RECORDED -> theme.accentColor
                            else -> UiTheme.AMBER
                        }
                        setStatus(res.outcome.label.uppercase(), color)
                    }
                }
            }
        }

        val card = UiTheme.makeCard(activity, Color.parseColor("#2A2E38")).apply {
            background = UiTheme.pillDrawable(
                activity,
                if (p.style == UiStyle.GLOSSY_DREAMY) Color.rgb(18, 16, 30) else Color.parseColor("#111113"),
                p.popupBorder,
                p.sheetRadiusDp
            )
            eyebrow.apply {
                text = "STEP 1 OF 2  ·  ${if (hasGyro) "GYRO VETO ON" else "ACCEL ONLY"}"
                setTextColor(UiTheme.INK_MUTED)
                textSize = 10f
                letterSpacing = 0.16f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            }
            addView(eyebrow)

            title.apply {
                text = "Tap the back 3 times"
                setTextColor(UiTheme.INK_PRIMARY)
                textSize = 21f
                letterSpacing = -0.02f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setPadding(0, dp(activity, 6f), 0, dp(activity, 4f))
            }
            addView(title)

            subtitle.apply {
                text = "Hold your phone normally and tap the back glass firmly 3 times (about 0.5s apart) so BackupKeys learns your phone & case."
                setTextColor(UiTheme.INK_SECONDARY)
                textSize = 12.5f
                setPadding(0, 0, 0, dp(activity, 14f))
            }
            addView(subtitle)

            // Progress dots
            dotsRow.apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                dots.forEachIndexed { idx, d ->
                    addView(d, LinearLayout.LayoutParams(dp(activity, 12f), dp(activity, 12f)).apply {
                        if (idx < dots.lastIndex) marginEnd = dp(activity, 12f)
                    })
                }
            }
            updateDots()
            addView(dotsRow, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(activity, 14f) })

            // Live Z meter
            meterTrack.background = UiTheme.pillDrawable(activity, Color.parseColor("#14171D"), Color.parseColor("#232732"), 99f)
            meterFill.background = UiTheme.pillDrawable(activity, UiTheme.INK_PRIMARY, UiTheme.INK_PRIMARY, 99f)
            meterFill.pivotX = 0f
            meterFill.scaleX = 0f
            meterMarker.setBackgroundColor(UiTheme.AMBER)
            meterTrack.addView(meterFill, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            meterTrack.addView(meterMarker, FrameLayout.LayoutParams(dp(activity, 2f), ViewGroup.LayoutParams.MATCH_PARENT))
            addView(meterTrack, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 9f)).apply {
                bottomMargin = dp(activity, 8f)
            })

            readout.apply {
                text = "Z: 0.0 m/s²  ·  waiting…"
                setTextColor(UiTheme.INK_SECONDARY)
                textSize = 11f
                fontFeatureSettings = "tnum"
            }
            addView(readout, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(activity, 12f)
            })

            // Live status pill
            statusBadge.apply {
                gravity = Gravity.CENTER
                textSize = 10.5f
                letterSpacing = 0.08f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setPadding(dp(activity, 12f), dp(activity, 6f), dp(activity, 12f), dp(activity, 6f))
            }
            setStatus("READY — TAP BACK", theme.accentColor)
            addView(statusBadge, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(activity, 16f)
            })

            // Buttons row
            addView(LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(UiTheme.makeButton(activity, "Reset", UiTheme.INK_SECONDARY, UiTheme.SURFACE_ELEVATED, UiTheme.CARD_BORDER, reduce) {
                    samples.clear()
                    verifying = false
                    peakZ = 0f
                    firedCount = 0
                    baselineInit = false
                    verifyDetector.reset()
                    eyebrow.text = "STEP 1 OF 2  ·  ${if (hasGyro) "GYRO VETO ON" else "ACCEL ONLY"}"
                    title.text = "Tap the back 3 times"
                    subtitle.text = "Hold your phone normally and tap the back glass firmly 3 times."
                    dotsRow.visibility = View.VISIBLE
                    updateDots()
                    setStatus("READY — TAP BACK", theme.accentColor)
                    primaryBtn.text = "Close"
                }, LinearLayout.LayoutParams(0, dp(activity, 42f), 1f).apply { marginEnd = dp(activity, 8f) })

                primaryBtn.apply {
                    text = "Close"
                    gravity = Gravity.CENTER
                    setTextColor(theme.onAccentColor)
                    textSize = 12.5f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    background = UiTheme.pillDrawable(activity, theme.accentColor, theme.accentColor, 14f)
                    setOnClickListener { dialog.dismiss() }
                }
                addView(primaryBtn, LinearLayout.LayoutParams(0, dp(activity, 42f), 1.3f))
            })
        }

        val wrapper = FrameLayout(activity).apply {
            setPadding(dp(activity, 16f), 0, dp(activity, 16f), 0)
            addView(card, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        }
        dialog.setContentView(wrapper)
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

        dialog.setOnDismissListener {
            sm.unregisterListener(listener)
            onDone()
        }

        if (accel != null) {
            sm.registerListener(listener, accel, SensorManager.SENSOR_DELAY_GAME)
        }
        if (gyro != null) {
            sm.registerListener(listener, gyro, SensorManager.SENSOR_DELAY_GAME)
        }
        dialog.show()
    }

    fun showShake(activity: Activity, prefs: Prefs, onDone: () -> Unit) {
        val sm = activity.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val accel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val reduce = UiTheme.shouldReduceEffects(activity, prefs)
        val p = UiTheme.palette(prefs, reduce)
        val theme = prefs.accentTheme

        val dialog = Dialog(activity)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        var verifying = false
        var baselineInit = false
        var gx = 0f; var gy = 0f; var gz = 0f
        var windowStartMs = 0L
        var bestPeak = 0f
        val testDetector = ShakeDetector()

        val title = TextView(activity)
        val subtitle = TextView(activity)
        val statusBadge = TextView(activity)
        val meterFill = View(activity)
        val meterMarker = View(activity)
        val meterTrack = FrameLayout(activity)
        val readout = TextView(activity)
        val primaryBtn = TextView(activity)

        fun setStatus(text: String, color: Int) {
            statusBadge.text = text
            statusBadge.setTextColor(color)
            statusBadge.background = UiTheme.pillDrawable(
                activity,
                Color.argb(28, Color.red(color), Color.green(color), Color.blue(color)),
                Color.argb(72, Color.red(color), Color.green(color), Color.blue(color)),
                99f
            )
        }

        val listener = object : SensorEventListener {
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            override fun onSensorChanged(event: SensorEvent) {
                val now = SystemClock.elapsedRealtime()
                val x = event.values[0]; val y = event.values[1]; val z = event.values[2]
                if (!baselineInit) {
                    gx = x; gy = y; gz = z; baselineInit = true; return
                }
                gx = 0.80f * gx + 0.20f * x
                gy = 0.80f * gy + 0.20f * y
                gz = 0.80f * gz + 0.20f * z
                val lx = x - gx; val ly = y - gy; val lz = z - gz
                val mag = sqrt(lx * lx + ly * ly + lz * lz)

                val thr = ShakeDetector.thresholdFor(prefs.shakeSensitivity)
                val w = meterTrack.width
                if (w > 0) {
                    meterFill.pivotX = 0f
                    meterFill.scaleX = (mag / 20f).coerceIn(0f, 1f)
                    meterMarker.translationX = ((thr / 20f) * w).coerceIn(0f, (w - dp(activity, 2f)).toFloat())
                }
                readout.text = "Force: ${fmt1(mag)} m/s²  ·  Peak: ${fmt1(bestPeak)}"

                if (!verifying) {
                    if (mag > 6.0f && windowStartMs == 0L) {
                        windowStartMs = now
                        bestPeak = mag
                        setStatus("MEASURING SHAKE…", theme.accentColor)
                    } else if (windowStartMs > 0L) {
                        if (mag > bestPeak) bestPeak = mag
                        if (now - windowStartMs > 900L) {
                            val targetThr = (bestPeak * 0.70f).coerceIn(5.5f, 13.6f)
                            val sens = ((14.5f - targetThr) / 0.9f).toInt().coerceIn(1, 10)
                            prefs.shakeSensitivity = sens
                            prefs.shakeEnabled = true
                            BackupKeysService.instance?.applyConfig()
                            verifying = true
                            testDetector.reset()
                            title.text = "Shake again to verify"
                            subtitle.text = "Auto-set sensitivity to $sens / 10 (peak ${fmt1(bestPeak)} m/s²)."
                            setStatus("TRY A SHAKE NOW", theme.accentColor)
                            primaryBtn.text = "Done"
                        }
                    }
                } else {
                    if (testDetector.onSample(x, y, z, now, prefs.shakeSensitivity, prefs.shakeMode, 700L)) {
                        ActionExecutor.tick(activity)
                        setStatus("SHAKE DETECTED ✓", UiTheme.MINT)
                    }
                }
            }
        }

        val card = UiTheme.makeCard(activity, Color.parseColor("#2A2E38")).apply {
            background = UiTheme.pillDrawable(
                activity,
                if (p.style == UiStyle.GLOSSY_DREAMY) Color.rgb(18, 16, 30) else Color.parseColor("#111113"),
                p.popupBorder,
                p.sheetRadiusDp
            )
            title.apply {
                text = "Shake your phone once"
                setTextColor(UiTheme.INK_PRIMARY)
                textSize = 21f
                letterSpacing = -0.02f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            }
            addView(title)

            subtitle.apply {
                text = "Give your phone your natural back-and-forth shake to auto-tune sensitivity."
                setTextColor(UiTheme.INK_SECONDARY)
                textSize = 12.5f
                setPadding(0, dp(activity, 4f), 0, dp(activity, 14f))
            }
            addView(subtitle)

            meterTrack.background = UiTheme.pillDrawable(activity, Color.parseColor("#14171D"), Color.parseColor("#232732"), 99f)
            meterFill.background = UiTheme.pillDrawable(activity, UiTheme.INK_PRIMARY, UiTheme.INK_PRIMARY, 99f)
            meterFill.pivotX = 0f
            meterFill.scaleX = 0f
            meterMarker.setBackgroundColor(UiTheme.AMBER)
            meterTrack.addView(meterFill, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            meterTrack.addView(meterMarker, FrameLayout.LayoutParams(dp(activity, 2f), ViewGroup.LayoutParams.MATCH_PARENT))
            addView(meterTrack, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 9f)).apply {
                bottomMargin = dp(activity, 8f)
            })

            readout.apply {
                text = "Force: 0.0 m/s²  ·  waiting…"
                setTextColor(UiTheme.INK_SECONDARY)
                textSize = 11f
                fontFeatureSettings = "tnum"
            }
            addView(readout, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(activity, 12f)
            })

            statusBadge.apply {
                gravity = Gravity.CENTER
                textSize = 10.5f
                letterSpacing = 0.08f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setPadding(dp(activity, 12f), dp(activity, 6f), dp(activity, 12f), dp(activity, 6f))
            }
            setStatus("READY — SHAKE PHONE", theme.accentColor)
            addView(statusBadge, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(activity, 16f)
            })

            primaryBtn.apply {
                text = "Close"
                gravity = Gravity.CENTER
                setTextColor(theme.onAccentColor)
                textSize = 12.5f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                background = UiTheme.pillDrawable(activity, theme.accentColor, theme.accentColor, 14f)
                setOnClickListener { dialog.dismiss() }
            }
            addView(primaryBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 42f)))
        }

        val wrapper = FrameLayout(activity).apply {
            setPadding(dp(activity, 16f), 0, dp(activity, 16f), 0)
            addView(card, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        }
        dialog.setContentView(wrapper)
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

        dialog.setOnDismissListener {
            sm.unregisterListener(listener)
            onDone()
        }
        if (accel != null) {
            sm.registerListener(listener, accel, SensorManager.SENSOR_DELAY_UI)
        }
        dialog.show()
    }

    private fun fmt1(v: Float): String {
        val tenths = (v * 10f).toInt()
        return "${tenths / 10}.${tenths % 10}"
    }

    private fun dp(context: Context, value: Float): Int = DisplayUtils.dp(context, value)
}
