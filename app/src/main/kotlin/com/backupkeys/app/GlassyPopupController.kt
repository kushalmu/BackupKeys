package com.backupkeys.app

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

class GlassyPopupController(
    private val context: Context,
    private val prefs: Prefs
) {
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val handler = Handler(Looper.getMainLooper())
    private var rootView: View? = null
    private var cardView: View? = null
    private var dismissing = false
    private var volumeFill: View? = null
    private var volumeTrack: View? = null
    private var volumePctText: TextView? = null
    private var streamToggleText: TextView? = null
    private var streamRowView: LinearLayout? = null
    private var streamChips = mutableMapOf<Int, TextView>()
    private var streamsExpanded = false
    private var selectedStream = AudioManager.STREAM_MUSIC
    private var volumeReceiverRegistered = false
    private val autoDismissRunnable = Runnable { dismiss() }

    private val streamOptions = listOf(
        AudioManager.STREAM_MUSIC to "Media",
        AudioManager.STREAM_RING to "Ring",
        AudioManager.STREAM_ALARM to "Alarm",
        AudioManager.STREAM_VOICE_CALL to "Call"
    )

    private val volumeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == "android.media.VOLUME_CHANGED_ACTION") {
                refreshVolumeMeter()
            }
        }
    }

    val isShowing: Boolean
        get() = rootView != null && !dismissing

    fun toggle() {
        if (isShowing) dismiss() else show()
    }

    fun show() {
        if (isShowing) {
            resetAutoDismiss()
            refreshVolumeMeter()
            return
        }
        dismissImmediately()
        streamsExpanded = false
        selectedStream = AudioManager.STREAM_MUSIC

        val reduce = UiTheme.shouldReduceEffects(context, prefs)
        val anchorRight = prefs.ballSideRight
        val blurEnabled = !reduce &&
            prefs.popupBlurEnabled &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            wm.isCrossWindowBlurEnabled

        val scrim = object : FrameLayout(context) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    dismiss()
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }.apply {
            setBackgroundColor(if (blurEnabled) Color.argb(64, 0, 0, 0) else Color.argb(128, 0, 0, 0))
            isFocusableInTouchMode = true
            setOnTouchListener { _, event ->
                if (event.action == MotionEvent.ACTION_DOWN) {
                    dismiss()
                    true
                } else {
                    false
                }
            }
        }

        val card = buildCard(blurEnabled)
        val cardLp = FrameLayout.LayoutParams(
            DisplayUtils.dp(context, 252f),
            FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = (if (anchorRight) Gravity.END else Gravity.START) or Gravity.CENTER_VERTICAL
            marginEnd = if (anchorRight) DisplayUtils.dp(context, 18f) else 0
            marginStart = if (!anchorRight) DisplayUtils.dp(context, 18f) else 0
        }
        scrim.addView(card, cardLp)

        val flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_DIM_BEHIND or
            if (blurEnabled) WindowManager.LayoutParams.FLAG_BLUR_BEHIND else 0

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply {
            dimAmount = if (blurEnabled) 0.22f else 0.36f
            if (blurEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                blurBehindRadius = 42
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        if (reduce) {
            card.alpha = 1f
            card.scaleX = 1f
            card.scaleY = 1f
            card.translationX = 0f
        } else {
            card.alpha = 0f
            card.scaleX = 0.90f
            card.scaleY = 0.90f
            card.translationX = DisplayUtils.dpF(context, if (anchorRight) 18f else -18f)
        }

        try {
            wm.addView(scrim, lp)
            rootView = scrim
            cardView = card
            dismissing = false
            scrim.requestFocus()
            registerVolumeReceiver()
            card.post { refreshVolumeMeter() }
            if (!reduce) {
                card.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .translationX(0f)
                    .setDuration(175L)
                    .setInterpolator(DecelerateInterpolator(2.0f))
                    .start()
            }
            resetAutoDismiss()
        } catch (_: Throwable) {
            rootView = null
            cardView = null
        }
    }

    fun dismiss() {
        handler.removeCallbacks(autoDismissRunnable)
        val view = rootView ?: return
        val card = cardView
        if (dismissing) return
        dismissing = true

        if (card == null || UiTheme.shouldReduceEffects(context, prefs)) {
            dismissImmediately()
            return
        }

        card.animate()
            .alpha(0f)
            .scaleX(0.92f)
            .scaleY(0.92f)
            .setDuration(120L)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction { dismissImmediately() }
            .start()
        view.animate().alpha(0f).setDuration(120L).start()
    }

    private fun dismissImmediately() {
        handler.removeCallbacks(autoDismissRunnable)
        unregisterVolumeReceiver()
        val view = rootView
        rootView = null
        cardView = null
        volumeFill = null
        volumeTrack = null
        volumePctText = null
        streamToggleText = null
        streamRowView = null
        streamChips.clear()
        dismissing = false
        if (view != null) {
            try {
                wm.removeView(view)
            } catch (_: Throwable) {
            }
        }
    }

    private fun registerVolumeReceiver() {
        if (volumeReceiverRegistered) return
        try {
            val filter = IntentFilter("android.media.VOLUME_CHANGED_ACTION")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(volumeReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                context.registerReceiver(volumeReceiver, filter)
            }
            volumeReceiverRegistered = true
        } catch (_: Throwable) {
        }
    }

    private fun unregisterVolumeReceiver() {
        if (!volumeReceiverRegistered) return
        try {
            context.unregisterReceiver(volumeReceiver)
        } catch (_: Throwable) {
        }
        volumeReceiverRegistered = false
    }

    private fun resetAutoDismiss() {
        handler.removeCallbacks(autoDismissRunnable)
        val timeout = prefs.popupAutoDismissMs
        if (timeout > 0L) {
            handler.postDelayed(autoDismissRunnable, timeout)
        }
    }

    private fun adjustSelectedStream(direction: Int) {
        if (prefs.hapticsEnabled) {
            ActionExecutor.tick(context)
        }
        try {
            audio.adjustStreamVolume(selectedStream, direction, AudioManager.FLAG_SHOW_UI)
        } catch (_: Throwable) {
            audio.adjustVolume(direction, AudioManager.FLAG_SHOW_UI)
        }
        handler.postDelayed({ refreshVolumeMeter() }, 60L)
    }

    private fun refreshVolumeMeter() {
        val max = audio.getStreamMaxVolume(selectedStream).coerceAtLeast(1)
        val current = audio.getStreamVolume(selectedStream).coerceIn(0, max)
        val pct = (current * 100) / max
        volumePctText?.text = "$pct%"
        val label = streamOptions.firstOrNull { it.first == selectedStream }?.second ?: "Media"
        streamToggleText?.text = "$label ${if (streamsExpanded) "▴" else "▾"}"

        val fill = volumeFill ?: return
        fill.pivotX = 0f
        fill.scaleX = (pct / 100f).coerceIn(0f, 1f)
        refreshStreamChips()
    }

    private fun refreshStreamChips() {
        val reduce = UiTheme.shouldReduceEffects(context, prefs)
        val p = UiTheme.palette(prefs, reduce)
        for ((streamId, chip) in streamChips) {
            val active = streamId == selectedStream
            chip.setTextColor(if (active) p.ctaInk else p.muted)
            chip.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = DisplayUtils.dpF(context, 10f)
                setColor(if (active) p.ctaFillStart else p.surface2)
                if (!active && p.border != Color.TRANSPARENT) {
                    setStroke(DisplayUtils.dp(context, 1f), p.divider)
                }
            }
        }
    }

    private fun buildCard(blurEnabled: Boolean): LinearLayout {
        val reduce = UiTheme.shouldReduceEffects(context, prefs)
        val p = UiTheme.palette(prefs, reduce)
        val cardBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = DisplayUtils.dpF(context, p.sheetRadiusDp)
            colors = if (blurEnabled) {
                intArrayOf(
                    Color.argb(190, Color.red(p.popupBgStart), Color.green(p.popupBgStart), Color.blue(p.popupBgStart)),
                    Color.argb(180, Color.red(p.popupBgEnd), Color.green(p.popupBgEnd), Color.blue(p.popupBgEnd))
                )
            } else {
                intArrayOf(p.popupBgStart, p.popupBgEnd)
            }
            orientation = GradientDrawable.Orientation.TOP_BOTTOM
            setStroke(DisplayUtils.dp(context, 1f), p.popupBorder)
        }

        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBg
            setPadding(
                DisplayUtils.dp(context, 16f),
                DisplayUtils.dp(context, 14f),
                DisplayUtils.dp(context, 16f),
                DisplayUtils.dp(context, 16f)
            )
            isClickable = true
            isFocusable = true
            setOnTouchListener { _, _ ->
                resetAutoDismiss()
                true
            }

            // Minimal OLED Header + Stream switcher chip + Live Volume %
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                val dot = View(context).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(p.accentDot)
                    }
                }
                addView(dot, LinearLayout.LayoutParams(
                    DisplayUtils.dp(context, 6f),
                    DisplayUtils.dp(context, 6f)
                ))

                val streamPill = TextView(context).apply {
                    text = "Media ▾"
                    setTextColor(p.muted)
                    textSize = 11f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    setPadding(
                        DisplayUtils.dp(context, 8f),
                        DisplayUtils.dp(context, 2f),
                        DisplayUtils.dp(context, 8f),
                        DisplayUtils.dp(context, 2f)
                    )
                    setOnClickListener {
                        resetAutoDismiss()
                        streamsExpanded = !streamsExpanded
                        streamRowView?.visibility = if (streamsExpanded) View.VISIBLE else View.GONE
                        refreshVolumeMeter()
                    }
                }
                streamToggleText = streamPill
                addView(streamPill, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = DisplayUtils.dp(context, 4f) })

                addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))

                val pctTv = TextView(context).apply {
                    text = "0%"
                    setTextColor(p.ink)
                    textSize = 12f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    fontFeatureSettings = "tnum"
                }
                volumePctText = pctTv
                addView(pctTv)
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = DisplayUtils.dp(context, 9f)
            })

            // Expandable Multi-Stream Selector Row (Media / Ring / Alarm / Call)
            val streamsRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                visibility = View.GONE
                streamOptions.forEachIndexed { idx, (streamId, label) ->
                    val chip = TextView(context).apply {
                        text = label
                        gravity = Gravity.CENTER
                        textSize = 10.5f
                        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                        setPadding(0, DisplayUtils.dp(context, 6f), 0, DisplayUtils.dp(context, 6f))
                        setOnClickListener {
                            resetAutoDismiss()
                            selectedStream = streamId
                            refreshVolumeMeter()
                        }
                    }
                    streamChips[streamId] = chip
                    addView(chip, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (idx < streamOptions.lastIndex) marginEnd = DisplayUtils.dp(context, 5f)
                    })
                }
            }
            streamRowView = streamsRow
            addView(streamsRow, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = DisplayUtils.dp(context, 10f)
            })

            // Sleek live volume progress bar
            val track = FrameLayout(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = DisplayUtils.dpF(context, 99f)
                    setColor(p.surface2)
                }
            }
            val fill = View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = DisplayUtils.dpF(context, 99f)
                    setColor(p.ctaFillStart)
                }
            }
            volumeTrack = track
            volumeFill = fill
            track.addView(fill, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ))
            fill.pivotX = 0f
            fill.scaleX = 0f
            addView(track, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                DisplayUtils.dp(context, 4f)
            ).apply {
                bottomMargin = DisplayUtils.dp(context, 14f)
            })

            // Primary Accent CTA: Volume
            addView(buildWideButton(
                iconRes = R.drawable.ic_volume,
                label = "Volume",
                tint = p.ctaInk,
                labelColor = p.ctaInk,
                bg = UiTheme.ctaDrawable(context, p)
            ) {
                dismissImmediately()
                ActionExecutor.run(context, BackupAction.VOLUME_BAR, haptic = true)
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                DisplayUtils.dp(context, 46f)
            ).apply {
                bottomMargin = DisplayUtils.dp(context, 9f)
            })

            // Volume -, Mute, Volume + (bound to selected stream)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(buildIconButton(R.drawable.ic_minus, "Volume down", p) {
                    resetAutoDismiss()
                    adjustSelectedStream(AudioManager.ADJUST_LOWER)
                }, LinearLayout.LayoutParams(0, DisplayUtils.dp(context, 46f), 1f).apply {
                    marginEnd = DisplayUtils.dp(context, 7f)
                })
                addView(buildIconButton(R.drawable.ic_mute, "Toggle mute", p) {
                    resetAutoDismiss()
                    adjustSelectedStream(AudioManager.ADJUST_TOGGLE_MUTE)
                }, LinearLayout.LayoutParams(0, DisplayUtils.dp(context, 46f), 1f).apply {
                    marginEnd = DisplayUtils.dp(context, 7f)
                })
                addView(buildIconButton(R.drawable.ic_plus, "Volume up", p) {
                    resetAutoDismiss()
                    adjustSelectedStream(AudioManager.ADJUST_RAISE)
                }, LinearLayout.LayoutParams(0, DisplayUtils.dp(context, 46f), 1f))
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = DisplayUtils.dp(context, 9f)
            })

            // Lock button
            addView(buildWideButton(
                iconRes = R.drawable.ic_lock,
                label = "Lock",
                tint = p.ink,
                labelColor = p.ink,
                bg = UiTheme.pillDrawable(context, p.surface2, p.divider, p.btnRadiusDp)
            ) {
                ActionExecutor.run(
                    context,
                    BackupAction.LOCK_SCREEN,
                    openSettingsIfUnavailable = true,
                    haptic = true
                )
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                DisplayUtils.dp(context, 46f)
            ))
        }
    }

    private fun buildWideButton(
        iconRes: Int,
        label: String,
        tint: Int,
        labelColor: Int,
        bg: GradientDrawable,
        onClick: () -> Unit
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        background = bg
        if (!UiTheme.shouldReduceEffects(context, prefs)) {
            attachPressFeedback(this)
        }
        setOnClickListener { onClick() }
        addView(ImageView(context).apply {
            setImageResource(iconRes)
            setColorFilter(tint)
        }, LinearLayout.LayoutParams(
            DisplayUtils.dp(context, 18f),
            DisplayUtils.dp(context, 18f)
        ).apply {
            marginEnd = DisplayUtils.dp(context, 8f)
        })
        addView(TextView(context).apply {
            text = label
            setTextColor(labelColor)
            textSize = 13.5f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        })
    }

    private fun buildIconButton(
        iconRes: Int,
        desc: String,
        p: ThemePalette,
        onClick: () -> Unit
    ): FrameLayout = FrameLayout(context).apply {
        contentDescription = desc
        background = UiTheme.pillDrawable(context, p.surface2, p.divider, p.btnRadiusDp)
        if (!UiTheme.shouldReduceEffects(context, prefs)) {
            attachPressFeedback(this)
        }
        setOnClickListener { onClick() }
        addView(ImageView(context).apply {
            setImageResource(iconRes)
            setColorFilter(p.ink)
        }, FrameLayout.LayoutParams(
            DisplayUtils.dp(context, 20f),
            DisplayUtils.dp(context, 20f),
            Gravity.CENTER
        ))
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachPressFeedback(view: View) {
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.95f).scaleY(0.95f).setDuration(75L).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    v.animate().scaleX(1f).scaleY(1f).setDuration(110L).start()
            }
            false
        }
    }
}
