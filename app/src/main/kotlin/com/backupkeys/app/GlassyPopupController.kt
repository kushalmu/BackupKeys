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
    private var volumeReceiverRegistered = false
    private val autoDismissRunnable = Runnable { dismiss() }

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

        val anchorRight = prefs.ballSideRight
        val blurEnabled = prefs.popupBlurEnabled &&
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
            DisplayUtils.dp(context, 244f),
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

        card.alpha = 0f
        card.scaleX = 0.90f
        card.scaleY = 0.90f
        card.translationX = DisplayUtils.dpF(context, if (anchorRight) 18f else -18f)

        try {
            wm.addView(scrim, lp)
            rootView = scrim
            cardView = card
            dismissing = false
            scrim.requestFocus()
            registerVolumeReceiver()
            card.post { refreshVolumeMeter() }
            card.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .translationX(0f)
                .setDuration(190L)
                .setInterpolator(DecelerateInterpolator(2.0f))
                .start()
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

        if (card == null) {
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

    private fun refreshVolumeMeter() {
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val current = audio.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, max)
        val pct = (current * 100) / max
        volumePctText?.text = "$pct%"
        val track = volumeTrack ?: return
        val fill = volumeFill ?: return
        val trackWidth = track.width
        if (trackWidth > 0) {
            val targetW = ((trackWidth * pct) / 100f).toInt().coerceIn(0, trackWidth)
            val lp = fill.layoutParams
            lp.width = targetW
            fill.layoutParams = lp
        }
    }

    private fun buildCard(blurEnabled: Boolean): LinearLayout {
        val cardBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = DisplayUtils.dpF(context, 28f)
            colors = if (blurEnabled) {
                intArrayOf(Color.argb(188, 12, 13, 16), Color.argb(170, 0, 0, 0))
            } else {
                intArrayOf(Color.argb(242, 12, 13, 16), Color.argb(240, 0, 0, 0))
            }
            orientation = GradientDrawable.Orientation.TOP_BOTTOM
            setStroke(DisplayUtils.dp(context, 1f), Color.argb(48, 255, 255, 255))
        }

        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBg
            setPadding(
                DisplayUtils.dp(context, 16f),
                DisplayUtils.dp(context, 15f),
                DisplayUtils.dp(context, 16f),
                DisplayUtils.dp(context, 16f)
            )
            isClickable = true
            isFocusable = true
            setOnTouchListener { _, _ ->
                resetAutoDismiss()
                true
            }

            // Minimal OLED Header + Live Volume %
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                val dot = View(context).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.parseColor("#2EE59D"))
                    }
                }
                addView(dot, LinearLayout.LayoutParams(
                    DisplayUtils.dp(context, 6f),
                    DisplayUtils.dp(context, 6f)
                ))
                addView(TextView(context).apply {
                    text = "BACKUPKEYS"
                    setTextColor(Color.parseColor("#8E929B"))
                    textSize = 10.5f
                    letterSpacing = 0.14f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    setPadding(DisplayUtils.dp(context, 8f), 0, 0, 0)
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

                val pctTv = TextView(context).apply {
                    text = "0%"
                    setTextColor(Color.WHITE)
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
                bottomMargin = DisplayUtils.dp(context, 8f)
            })

            // Sleek live volume progress bar
            val track = FrameLayout(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = DisplayUtils.dpF(context, 99f)
                    setColor(Color.parseColor("#1D2026"))
                }
            }
            val fill = View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = DisplayUtils.dpF(context, 99f)
                    setColor(Color.WHITE)
                }
            }
            volumeTrack = track
            volumeFill = fill
            track.addView(fill, FrameLayout.LayoutParams(0, FrameLayout.LayoutParams.MATCH_PARENT))
            addView(track, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                DisplayUtils.dp(context, 4f)
            ).apply {
                bottomMargin = DisplayUtils.dp(context, 14f)
            })

            // Primary CRED-style Monochrome CTA: Volume Bar
            addView(buildWideButton(
                iconRes = R.drawable.ic_volume,
                label = "Volume Bar",
                tint = Color.BLACK,
                labelColor = Color.BLACK,
                fill = Color.WHITE,
                stroke = Color.WHITE
            ) {
                dismissImmediately()
                ActionExecutor.run(context, BackupAction.VOLUME_BAR, haptic = true)
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                DisplayUtils.dp(context, 46f)
            ).apply {
                bottomMargin = DisplayUtils.dp(context, 9f)
            })

            // Volume -, Mute, Volume +
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(buildIconButton(R.drawable.ic_minus, "Volume down") {
                    resetAutoDismiss()
                    ActionExecutor.run(context, BackupAction.VOLUME_DOWN, haptic = true)
                    handler.postDelayed({ refreshVolumeMeter() }, 60L)
                }, LinearLayout.LayoutParams(0, DisplayUtils.dp(context, 46f), 1f).apply {
                    marginEnd = DisplayUtils.dp(context, 7f)
                })
                addView(buildIconButton(R.drawable.ic_mute, "Toggle mute") {
                    resetAutoDismiss()
                    ActionExecutor.run(context, BackupAction.TOGGLE_MUTE, haptic = true)
                    handler.postDelayed({ refreshVolumeMeter() }, 60L)
                }, LinearLayout.LayoutParams(0, DisplayUtils.dp(context, 46f), 1f).apply {
                    marginEnd = DisplayUtils.dp(context, 7f)
                })
                addView(buildIconButton(R.drawable.ic_plus, "Volume up") {
                    resetAutoDismiss()
                    ActionExecutor.run(context, BackupAction.VOLUME_UP, haptic = true)
                    handler.postDelayed({ refreshVolumeMeter() }, 60L)
                }, LinearLayout.LayoutParams(0, DisplayUtils.dp(context, 46f), 1f))
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = DisplayUtils.dp(context, 9f)
            })

            // Lock Screen button
            addView(buildWideButton(
                iconRes = R.drawable.ic_lock,
                label = "Lock Screen",
                tint = Color.parseColor("#E5E7EB"),
                labelColor = Color.WHITE,
                fill = Color.parseColor("#16181E"),
                stroke = Color.parseColor("#2A2E38")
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
        fill: Int,
        stroke: Int,
        onClick: () -> Unit
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = DisplayUtils.dpF(context, 16f)
            setColor(fill)
            setStroke(DisplayUtils.dp(context, 1f), stroke)
        }
        attachPressFeedback(this)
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
        onClick: () -> Unit
    ): FrameLayout = FrameLayout(context).apply {
        contentDescription = desc
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = DisplayUtils.dpF(context, 14f)
            setColor(Color.parseColor("#16181E"))
            setStroke(DisplayUtils.dp(context, 1f), Color.parseColor("#262A34"))
        }
        attachPressFeedback(this)
        setOnClickListener { onClick() }
        addView(ImageView(context).apply {
            setImageResource(iconRes)
            setColorFilter(Color.WHITE)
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
