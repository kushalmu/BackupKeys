package com.backupkeys.app

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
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
    private val handler = Handler(Looper.getMainLooper())
    private var rootView: View? = null
    private val autoDismissRunnable = Runnable { dismiss() }

    val isShowing: Boolean
        get() = rootView != null

    fun toggle() {
        if (isShowing) dismiss() else show()
    }

    fun show() {
        if (isShowing) {
            resetAutoDismiss()
            return
        }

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
            setBackgroundColor(if (blurEnabled) Color.argb(46, 8, 11, 18) else Color.argb(92, 5, 8, 14))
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
            DisplayUtils.dp(context, 232f),
            FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = (if (anchorRight) Gravity.END else Gravity.START) or Gravity.CENTER_VERTICAL
            marginEnd = if (anchorRight) DisplayUtils.dp(context, 20f) else 0
            marginStart = if (!anchorRight) DisplayUtils.dp(context, 20f) else 0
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
            dimAmount = if (blurEnabled) 0.16f else 0.28f
            if (blurEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                blurBehindRadius = 38
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        card.alpha = 0f
        card.scaleX = 0.88f
        card.scaleY = 0.88f

        try {
            wm.addView(scrim, lp)
            rootView = scrim
            scrim.requestFocus()
            card.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(170L)
                .setInterpolator(DecelerateInterpolator(1.6f))
                .start()
            resetAutoDismiss()
        } catch (_: Throwable) {
            rootView = null
        }
    }

    fun dismiss() {
        handler.removeCallbacks(autoDismissRunnable)
        val view = rootView ?: return
        rootView = null
        try {
            wm.removeView(view)
        } catch (_: Throwable) {
            // Already detached.
        }
    }

    private fun resetAutoDismiss() {
        handler.removeCallbacks(autoDismissRunnable)
        val timeout = prefs.popupAutoDismissMs
        if (timeout > 0L) {
            handler.postDelayed(autoDismissRunnable, timeout)
        }
    }

    private fun buildCard(blurEnabled: Boolean): LinearLayout {
        val cardBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = DisplayUtils.dpF(context, 28f)
            colors = if (blurEnabled) {
                intArrayOf(Color.argb(145, 28, 36, 52), Color.argb(132, 16, 22, 34))
            } else {
                intArrayOf(Color.argb(228, 28, 36, 52), Color.argb(220, 16, 22, 34))
            }
            orientation = GradientDrawable.Orientation.TOP_BOTTOM
            setStroke(DisplayUtils.dp(context, 1f), Color.argb(72, 255, 255, 255))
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

            // Header
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                val dot = View(context).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.parseColor("#60A5FA"))
                    }
                }
                addView(dot, LinearLayout.LayoutParams(
                    DisplayUtils.dp(context, 7f),
                    DisplayUtils.dp(context, 7f)
                ))
                addView(TextView(context).apply {
                    text = "BackupKeys"
                    setTextColor(Color.argb(220, 226, 232, 240))
                    textSize = 12f
                    letterSpacing = 0.04f
                    setPadding(DisplayUtils.dp(context, 8f), 0, 0, 0)
                })
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = DisplayUtils.dp(context, 12f)
            })

            // Primary: Volume Bar
            addView(buildWideButton(
                iconRes = R.drawable.ic_volume,
                label = "Volume Bar",
                tint = Color.parseColor("#93C5FD"),
                fill = Color.argb(48, 59, 130, 246),
                stroke = Color.argb(85, 96, 165, 250)
            ) {
                dismiss()
                ActionExecutor.run(context, BackupAction.VOLUME_BAR, haptic = true)
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                DisplayUtils.dp(context, 48f)
            ).apply {
                bottomMargin = DisplayUtils.dp(context, 10f)
            })

            // Volume -, Mute, Volume +
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(buildIconButton(R.drawable.ic_minus, "Volume down") {
                    resetAutoDismiss()
                    ActionExecutor.run(context, BackupAction.VOLUME_DOWN, haptic = true)
                }, LinearLayout.LayoutParams(0, DisplayUtils.dp(context, 46f), 1f).apply {
                    marginEnd = DisplayUtils.dp(context, 6f)
                })
                addView(buildIconButton(R.drawable.ic_mute, "Toggle mute") {
                    resetAutoDismiss()
                    ActionExecutor.run(context, BackupAction.TOGGLE_MUTE, haptic = true)
                }, LinearLayout.LayoutParams(0, DisplayUtils.dp(context, 46f), 1f).apply {
                    marginEnd = DisplayUtils.dp(context, 6f)
                })
                addView(buildIconButton(R.drawable.ic_plus, "Volume up") {
                    resetAutoDismiss()
                    ActionExecutor.run(context, BackupAction.VOLUME_UP, haptic = true)
                }, LinearLayout.LayoutParams(0, DisplayUtils.dp(context, 46f), 1f))
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = DisplayUtils.dp(context, 10f)
            })

            // Lock Screen
            addView(buildWideButton(
                iconRes = R.drawable.ic_lock,
                label = "Lock Screen",
                tint = Color.parseColor("#C4B5FD"),
                fill = Color.argb(46, 139, 92, 246),
                stroke = Color.argb(85, 167, 139, 250)
            ) {
                ActionExecutor.run(
                    context,
                    BackupAction.LOCK_SCREEN,
                    openSettingsIfUnavailable = true,
                    haptic = true
                )
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                DisplayUtils.dp(context, 48f)
            ))
        }
    }

    private fun buildWideButton(
        iconRes: Int,
        label: String,
        tint: Int,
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
        setOnClickListener { onClick() }
        addView(ImageView(context).apply {
            setImageResource(iconRes)
            setColorFilter(tint)
        }, LinearLayout.LayoutParams(
            DisplayUtils.dp(context, 20f),
            DisplayUtils.dp(context, 20f)
        ).apply {
            marginEnd = DisplayUtils.dp(context, 8f)
        })
        addView(TextView(context).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 14f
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
            setColor(Color.argb(36, 255, 255, 255))
            setStroke(DisplayUtils.dp(context, 1f), Color.argb(46, 255, 255, 255))
        }
        setOnClickListener { onClick() }
        addView(ImageView(context).apply {
            setImageResource(iconRes)
            setColorFilter(Color.parseColor("#E2E8F0"))
        }, FrameLayout.LayoutParams(
            DisplayUtils.dp(context, 20f),
            DisplayUtils.dp(context, 20f),
            Gravity.CENTER
        ))
    }
}
