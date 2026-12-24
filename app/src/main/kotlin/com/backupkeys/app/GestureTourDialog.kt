package com.backupkeys.app

import android.annotation.SuppressLint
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
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

/**
 * Interactive OLED Try-It Tour & live testers for:
 * - Assistive Ball (Tap, Double-tap, Long-press)
 * - Edge Swipe Strip (Swipe inward, Slide up/down)
 * - Proximity Wave (live hardware NEAR -> FAR)
 * - Flip Face-Down (live Z-axis orientation)
 *
 * Zero extra Activities, zero dependencies, unregisters sensors cleanly on dismiss/step change.
 */
object GestureTourDialog {

    fun show(activity: Activity, prefs: Prefs, startStep: Int = 0) {
        val sm = activity.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val proxSensor = sm.getDefaultSensor(Sensor.TYPE_PROXIMITY)
        val accelSensor = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val reduce = UiTheme.shouldReduceEffects(activity, prefs)
        val p = UiTheme.palette(prefs, reduce)
        val theme = prefs.accentTheme
        val handler = Handler(Looper.getMainLooper())

        val dialog = Dialog(activity)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        var step = startStep.coerceIn(0, 3)
        var activeListener: SensorEventListener? = null
        val contentSlot = FrameLayout(activity)
        val eyebrow = TextView(activity)
        val title = TextView(activity)
        val subtitle = TextView(activity)
        val nextBtn = TextView(activity)
        val backBtn = TextView(activity)

        fun stopSensors() {
            activeListener?.let { sm.unregisterListener(it) }
            activeListener = null
            handler.removeCallbacksAndMessages(null)
        }

        fun makeBadge(text: String, color: Int): TextView = TextView(activity).apply {
            this.text = text
            gravity = Gravity.CENTER
            setTextColor(color)
            textSize = 10.5f
            letterSpacing = 0.08f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            background = UiTheme.pillDrawable(
                activity,
                Color.argb(28, Color.red(color), Color.green(color), Color.blue(color)),
                Color.argb(72, Color.red(color), Color.green(color), Color.blue(color)),
                99f
            )
            setPadding(dp(activity, 12f), dp(activity, 6f), dp(activity, 12f), dp(activity, 6f))
        }

        fun updateBadge(badge: TextView, text: String, color: Int) {
            badge.text = text
            badge.setTextColor(color)
            badge.background = UiTheme.pillDrawable(
                activity,
                Color.argb(28, Color.red(color), Color.green(color), Color.blue(color)),
                Color.argb(72, Color.red(color), Color.green(color), Color.blue(color)),
                99f
            )
        }

        fun makeCheckPill(label: String): TextView = TextView(activity).apply {
            text = "○  $label"
            gravity = Gravity.CENTER
            setTextColor(UiTheme.INK_SECONDARY)
            textSize = 11f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            background = UiTheme.pillDrawable(activity, UiTheme.SURFACE_ELEVATED, UiTheme.CARD_BORDER, 12f)
            setPadding(dp(activity, 10f), dp(activity, 7f), dp(activity, 10f), dp(activity, 7f))
        }

        fun markCheckDone(pill: TextView, label: String) {
            pill.text = "✓  $label"
            pill.setTextColor(UiTheme.MINT)
            pill.background = UiTheme.pillDrawable(
                activity,
                Color.argb(26, 46, 229, 157),
                Color.argb(76, 46, 229, 157),
                12f
            )
        }

        @SuppressLint("ClickableViewAccessibility")
        fun buildBallStep(): View {
            eyebrow.text = "PRACTICE  ·  1 OF 4"
            title.text = "Assistive Ball"
            subtitle.text = "Try tapping, double-tapping, and holding the dot below."

            val tapPill = makeCheckPill("Tap")
            val dblPill = makeCheckPill("Double")
            val holdPill = makeCheckPill("Hold")
            val badge = makeBadge("TRY ANY GESTURE", theme.accentColor)

            var lastTapMs = 0L
            var pendingTap: Runnable? = null
            var pendingHold: Runnable? = null
            var holdFired = false
            val longPressMs = ViewConfiguration.getLongPressTimeout().toLong()

            val ball = View(activity).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.argb(220, 12, 13, 16))
                    setStroke(dp(activity, 2f), theme.accentColor)
                }
                setOnTouchListener { v, ev ->
                    when (ev.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            holdFired = false
                            if (!reduce) v.animate().scaleX(0.90f).scaleY(0.90f).setDuration(70L).start()
                            pendingHold = Runnable {
                                holdFired = true
                                markCheckDone(holdPill, "Hold")
                                updateBadge(badge, "LONG PRESS ✓", UiTheme.MINT)
                                ActionExecutor.tick(activity)
                            }
                            handler.postDelayed(pendingHold!!, longPressMs)
                            true
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                            pendingHold?.let { handler.removeCallbacks(it) }
                            if (!reduce) v.animate().scaleX(1f).scaleY(1f).setDuration(100L).start()
                            if (!holdFired && ev.actionMasked == MotionEvent.ACTION_UP) {
                                val now = SystemClock.elapsedRealtime()
                                if (now - lastTapMs <= 250L) {
                                    lastTapMs = 0L
                                    pendingTap?.let { handler.removeCallbacks(it) }
                                    markCheckDone(dblPill, "Double")
                                    updateBadge(badge, "DOUBLE-TAP ✓", UiTheme.MINT)
                                    ActionExecutor.tick(activity)
                                } else {
                                    lastTapMs = now
                                    pendingTap = Runnable {
                                        lastTapMs = 0L
                                        markCheckDone(tapPill, "Tap")
                                        updateBadge(badge, "SINGLE TAP ✓", UiTheme.MINT)
                                        ActionExecutor.tick(activity)
                                    }
                                    handler.postDelayed(pendingTap!!, 250L)
                                }
                            }
                            true
                        }
                        else -> false
                    }
                }
            }

            val stage = FrameLayout(activity).apply {
                background = UiTheme.pillDrawable(activity, Color.parseColor("#07080A"), Color.parseColor("#1B1F27"), 18f)
                addView(ball, FrameLayout.LayoutParams(dp(activity, 56f), dp(activity, 56f), Gravity.CENTER))
            }

            return LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                addView(stage, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 96f)).apply {
                    bottomMargin = dp(activity, 12f)
                })
                addView(LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    addView(tapPill, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(activity, 6f) })
                    addView(dblPill, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(activity, 6f) })
                    addView(holdPill, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(activity, 10f)
                })
                addView(badge, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
        }

        @SuppressLint("ClickableViewAccessibility")
        fun buildEdgeStep(): View {
            eyebrow.text = "PRACTICE  ·  2 OF 4"
            title.text = "Edge Swipe Strip"
            subtitle.text = "Swipe left from the glowing strip, or drag up/down along it."

            val swipePill = makeCheckPill("Swipe inward")
            val slidePill = makeCheckPill("Slide up / down")
            val badge = makeBadge("TRY THE RIGHT EDGE", theme.accentColor)

            var downX = 0f
            var downY = 0f
            var firedSwipe = false
            var firedSlide = false
            val slop = dp(activity, 20f).toFloat()

            val strip = View(activity).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    val r = DisplayUtils.dpF(activity, 10f)
                    cornerRadii = floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r)
                    setColor(Color.argb(140, Color.red(theme.accentColor), Color.green(theme.accentColor), Color.blue(theme.accentColor)))
                }
            }

            val stage = FrameLayout(activity).apply {
                background = UiTheme.pillDrawable(activity, Color.parseColor("#07080A"), Color.parseColor("#1B1F27"), 18f)
                addView(TextView(activity).apply {
                    text = "← swipe   |   ↕ slide"
                    setTextColor(UiTheme.INK_MUTED)
                    textSize = 11.5f
                }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
                addView(strip, FrameLayout.LayoutParams(dp(activity, 34f), dp(activity, 92f), Gravity.END or Gravity.CENTER_VERTICAL))

                setOnTouchListener { _, ev ->
                    when (ev.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            downX = ev.rawX; downY = ev.rawY
                            firedSwipe = false; firedSlide = false
                            true
                        }
                        MotionEvent.ACTION_MOVE -> {
                            val dx = downX - ev.rawX // inward from right edge
                            val dy = ev.rawY - downY
                            if (!firedSwipe && dx > slop && abs(dx) > abs(dy) * 1.1f) {
                                firedSwipe = true
                                markCheckDone(swipePill, "Swipe inward")
                                updateBadge(badge, "SWIPE INWARD ✓", UiTheme.MINT)
                                ActionExecutor.tick(activity)
                            } else if (!firedSlide && abs(dy) > slop && abs(dy) > abs(dx) * 1.1f) {
                                firedSlide = true
                                markCheckDone(slidePill, "Slide up / down")
                                updateBadge(badge, "SLIDE VOLUME ✓", UiTheme.MINT)
                                ActionExecutor.tick(activity)
                            }
                            true
                        }
                        else -> true
                    }
                }
            }

            return LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                addView(stage, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 112f)).apply {
                    bottomMargin = dp(activity, 12f)
                })
                addView(LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    addView(swipePill, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(activity, 8f) })
                    addView(slidePill, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(activity, 10f)
                })
                addView(badge, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
        }

        fun buildProximityStep(): View {
            eyebrow.text = "PRACTICE  ·  3 OF 4"
            title.text = "Proximity Wave"
            subtitle.text = if (proxSensor != null) {
                "Wave your hand briefly near the top earpiece sensor to find its exact spot."
            } else {
                "This phone does not report a proximity sensor."
            }

            val readout = TextView(activity).apply {
                text = if (proxSensor != null) "Distance: waiting…" else "Sensor unavailable"
                setTextColor(UiTheme.INK_SECONDARY)
                textSize = 12f
                fontFeatureSettings = "tnum"
                gravity = Gravity.CENTER
            }
            val badge = makeBadge(if (proxSensor != null) "FAR  ·  WAVE NEAR EARPIECE" else "UNAVAILABLE", if (proxSensor != null) theme.accentColor else UiTheme.AMBER)
            var near = false
            var nearSince = 0L
            var waves = 0

            if (proxSensor != null) {
                val listener = object : SensorEventListener {
                    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
                    override fun onSensorChanged(event: SensorEvent) {
                        val now = SystemClock.elapsedRealtime()
                        val d = event.values[0]
                        val maxR = event.sensor.maximumRange
                        val isNear = d < maxR && d < 4.0f
                        val d10 = (d * 10f).toInt()
                        readout.text = "Distance: ${d10 / 10}.${d10 % 10} cm  ·  Waves detected: $waves"
                        if (isNear && !near) {
                            near = true
                            nearSince = now
                            updateBadge(badge, "NEAR — LIFT HAND", UiTheme.AMBER)
                        } else if (!isNear && near) {
                            near = false
                            val held = now - nearSince
                            if (held in 60L..1100L) {
                                waves++
                                ActionExecutor.tick(activity)
                                updateBadge(badge, "WAVE DETECTED ✓ ($waves)", UiTheme.MINT)
                            } else {
                                updateBadge(badge, "HELD TOO LONG (${held}ms)", UiTheme.AMBER)
                            }
                        }
                    }
                }
                activeListener = listener
                sm.registerListener(listener, proxSensor, SensorManager.SENSOR_DELAY_UI)
            }

            return LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                addView(FrameLayout(activity).apply {
                    background = UiTheme.pillDrawable(activity, Color.parseColor("#07080A"), Color.parseColor("#1B1F27"), 18f)
                    setPadding(dp(activity, 14f), dp(activity, 20f), dp(activity, 14f), dp(activity, 20f))
                    addView(readout, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(activity, 12f)
                })
                addView(badge, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
        }

        fun buildFlipStep(): View {
            eyebrow.text = "PRACTICE  ·  4 OF 4"
            title.text = "Flip Face-Down"
            subtitle.text = "Turn your phone face-down gently and flip it back up to see detection."

            val meterTrack = FrameLayout(activity).apply {
                background = UiTheme.pillDrawable(activity, Color.parseColor("#14171D"), Color.parseColor("#232732"), 99f)
            }
            val meterFill = View(activity).apply {
                background = UiTheme.pillDrawable(activity, UiTheme.INK_PRIMARY, UiTheme.INK_PRIMARY, 99f)
                pivotX = 0f
                scaleX = 0.5f
            }
            meterTrack.addView(meterFill, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

            val readout = TextView(activity).apply {
                text = "Z-axis: 0.0 m/s²  ·  waiting…"
                setTextColor(UiTheme.INK_SECONDARY)
                textSize = 11.5f
                fontFeatureSettings = "tnum"
                gravity = Gravity.CENTER
            }
            val badge = makeBadge("HOLD FACE UP, THEN FLIP", theme.accentColor)

            var smoothedZ = 9.8f
            var sawUp = false
            var downSince = 0L
            var flips = 0

            if (accelSensor != null) {
                val listener = object : SensorEventListener {
                    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
                    override fun onSensorChanged(event: SensorEvent) {
                        val now = SystemClock.elapsedRealtime()
                        smoothedZ = smoothedZ * 0.72f + event.values[2] * 0.28f
                        // Normalize -10..+10 to 0..1
                        val norm = ((smoothedZ + 10f) / 20f).coerceIn(0f, 1f)
                        meterFill.pivotX = 0f
                        meterFill.scaleX = norm
                        val z10 = (abs(smoothedZ) * 10f).toInt()
                        val sign = if (smoothedZ < 0f) "-" else "+"
                        readout.text = "Z-axis: $sign${z10 / 10}.${z10 % 10} m/s²  ·  Flips: $flips"

                        if (smoothedZ > 4.5f) {
                            sawUp = true
                            downSince = 0L
                            if (flips == 0) updateBadge(badge, "FACE UP — NOW FLIP DOWN", theme.accentColor)
                        } else if (sawUp && smoothedZ < -7.2f) {
                            if (downSince == 0L) {
                                downSince = now
                            } else if (now - downSince > 380L) {
                                sawUp = false
                                downSince = 0L
                                flips++
                                ActionExecutor.tick(activity)
                                updateBadge(badge, "FLIP DETECTED ✓ ($flips)", UiTheme.MINT)
                            }
                        } else {
                            downSince = 0L
                        }
                    }
                }
                activeListener = listener
                sm.registerListener(listener, accelSensor, SensorManager.SENSOR_DELAY_UI)
            }

            return LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                addView(meterTrack, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 9f)).apply {
                    bottomMargin = dp(activity, 8f)
                })
                addView(readout, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(activity, 12f)
                })
                addView(badge, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
        }

        fun renderStep() {
            stopSensors()
            contentSlot.removeAllViews()
            val body = when (step) {
                0 -> buildBallStep()
                1 -> buildEdgeStep()
                2 -> buildProximityStep()
                else -> buildFlipStep()
            }
            contentSlot.addView(body)
            backBtn.text = if (step == 0) "Close" else "← Back"
            nextBtn.text = if (step == 3) "Done" else "Next  →"
        }

        val card = UiTheme.makeCard(activity, Color.parseColor("#2A2E38")).apply {
            background = UiTheme.pillDrawable(
                activity,
                if (p.style == UiStyle.GLOSSY_DREAMY) Color.rgb(18, 16, 30) else Color.parseColor("#111113"),
                p.popupBorder,
                p.sheetRadiusDp
            )
            eyebrow.apply {
                setTextColor(UiTheme.INK_MUTED)
                textSize = 10f
                letterSpacing = 0.16f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            }
            addView(eyebrow)

            title.apply {
                setTextColor(UiTheme.INK_PRIMARY)
                textSize = 21f
                letterSpacing = -0.02f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setPadding(0, dp(activity, 6f), 0, dp(activity, 4f))
            }
            addView(title)

            subtitle.apply {
                setTextColor(UiTheme.INK_SECONDARY)
                textSize = 12.5f
                setPadding(0, 0, 0, dp(activity, 14f))
            }
            addView(subtitle)

            addView(contentSlot, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(activity, 16f)
            })

            addView(LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                backBtn.apply {
                    gravity = Gravity.CENTER
                    setTextColor(UiTheme.INK_SECONDARY)
                    textSize = 12.5f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    background = UiTheme.pillDrawable(activity, UiTheme.SURFACE_ELEVATED, UiTheme.CARD_BORDER, 14f)
                    setOnClickListener {
                        if (step == 0) dialog.dismiss() else {
                            step--
                            renderStep()
                        }
                    }
                }
                addView(backBtn, LinearLayout.LayoutParams(0, dp(activity, 42f), 1f).apply { marginEnd = dp(activity, 8f) })

                nextBtn.apply {
                    gravity = Gravity.CENTER
                    setTextColor(theme.onAccentColor)
                    textSize = 12.5f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    background = UiTheme.pillDrawable(activity, theme.accentColor, theme.accentColor, 14f)
                    setOnClickListener {
                        if (step >= 3) dialog.dismiss() else {
                            step++
                            renderStep()
                        }
                    }
                }
                addView(nextBtn, LinearLayout.LayoutParams(0, dp(activity, 42f), 1.3f))
            })
        }

        val wrapper = FrameLayout(activity).apply {
            setPadding(dp(activity, 16f), 0, dp(activity, 16f), 0)
            addView(card, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        }
        dialog.setContentView(wrapper)
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.setOnDismissListener { stopSensors() }

        renderStep()
        dialog.show()
    }

    private fun dp(context: Context, value: Float): Int = DisplayUtils.dp(context, value)
}
