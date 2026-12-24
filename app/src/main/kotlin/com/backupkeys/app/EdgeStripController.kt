package com.backupkeys.app

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import kotlin.math.abs

class EdgeStripController(
    private val context: Context,
    private val prefs: Prefs
) {
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val longPressTimeout = ViewConfiguration.getLongPressTimeout().toLong()
    private val doubleTapTimeout = 240L

    private val stripViews = mutableListOf<View>()
    private val feedbackOverlay = EdgeFeedbackOverlay(context, prefs)
    private var previewHighlight = false
    private val endPreviewRunnable = Runnable {
        previewHighlight = false
        applyStripTint()
    }

    fun rebuild() {
        handler.removeCallbacks(endPreviewRunnable)
        remove()
        if (!prefs.edgeEnabled) return
        if (prefs.hideInLandscape && DisplayUtils.isLandscape(context)) return

        val side = prefs.edgeSide
        if (side == EdgeSide.LEFT || side == EdgeSide.BOTH) {
            attachStrip(isRight = false)
        }
        if (side == EdgeSide.RIGHT || side == EdgeSide.BOTH) {
            attachStrip(isRight = true)
        }
        if (previewHighlight) {
            handler.postDelayed(endPreviewRunnable, 750L)
        }
    }

    /** Temporarily highlights edge strips while the user adjusts placement sliders. */
    fun flashPreview() {
        previewHighlight = true
        handler.removeCallbacks(endPreviewRunnable)
        applyStripTint()
        handler.postDelayed(endPreviewRunnable, 750L)
    }

    fun remove() {
        handler.removeCallbacks(endPreviewRunnable)
        feedbackOverlay.detachImmediate()
        for (view in stripViews) {
            try {
                wm.removeView(view)
            } catch (_: Throwable) {
            }
        }
        stripViews.clear()
    }

    private fun applyStripTint() {
        val alpha = if (previewHighlight) 145 else ((prefs.edgeTintAlpha / 100f) * 255).toInt().coerceIn(0, 255)
        val color = if (previewHighlight) Color.argb(alpha, 94, 177, 255) else Color.argb(alpha, 255, 255, 255)
        for (view in stripViews) {
            (view.background as? GradientDrawable)?.setColor(color)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachStrip(isRight: Boolean) {
        val (_, screenH) = DisplayUtils.screenSize(context)
        val widthPx = DisplayUtils.dp(context, prefs.edgeWidthDp.toFloat())
        val heightPx = (screenH * (prefs.edgeHeightPercent / 100f)).toInt().coerceAtLeast(DisplayUtils.dp(context, 48f))
        val topPx = (screenH * (prefs.edgeTopPercent / 100f)).toInt()
            .coerceIn(0, (screenH - heightPx).coerceAtLeast(0))

        val tintAlpha = if (previewHighlight) 145 else ((prefs.edgeTintAlpha / 100f) * 255).toInt().coerceIn(0, 255)
        val stripColor = if (previewHighlight) Color.argb(tintAlpha, 94, 177, 255) else Color.argb(tintAlpha, 255, 255, 255)
        val strip = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                val r = DisplayUtils.dpF(context, 8f)
                cornerRadii = if (isRight) {
                    floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r)
                } else {
                    floatArrayOf(0f, 0f, r, r, r, r, 0f, 0f)
                }
                setColor(stripColor)
            }
            setOnTouchListener(StripTouchListener(isRight))
        }

        // Prevent Android 10+ gesture Back from stealing edge swipes (clamped to Android's 200dp limit).
        if (prefs.edgeExcludeBackGesture && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val maxExclusionPx = DisplayUtils.dp(context, 200f)
            strip.post {
                val h = strip.height.coerceAtMost(maxExclusionPx)
                if (strip.width > 0 && h > 0) {
                    val topOffset = ((strip.height - h) / 2).coerceAtLeast(0)
                    strip.systemGestureExclusionRects = listOf(Rect(0, topOffset, strip.width, topOffset + h))
                }
            }
        }

        val lp = WindowManager.LayoutParams(
            widthPx,
            heightPx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or if (isRight) Gravity.END else Gravity.START
            y = topPx
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        try {
            wm.addView(strip, lp)
            stripViews.add(strip)
        } catch (_: Throwable) {
        }
    }

    private inner class StripTouchListener(private val isRight: Boolean) : View.OnTouchListener {
        private var downX = 0f
        private var downY = 0f
        private var lastVolY = 0f
        private var moved = false
        private var consumed = false
        private var slidingVolume = false
        private var lastTapTime = 0L
        private var pendingLongPress: Runnable? = null

        private val volStepPx = DisplayUtils.dpF(context, 20f)
        private val swipeThresholdPx = DisplayUtils.dpF(context, 26f)

        override fun onTouch(v: View, event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    lastVolY = event.rawY
                    moved = false
                    consumed = false
                    slidingVolume = false

                    val longAction = prefs.edgeLongPressAction
                    if (longAction != BackupAction.NONE) {
                        val lpRun = Runnable {
                            if (!moved && !consumed) {
                                consumed = true
                                ActionExecutor.run(context, longAction, haptic = true)
                            }
                        }
                        pendingLongPress = lpRun
                        handler.postDelayed(lpRun, longPressTimeout)
                    }
                    return true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!moved && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        moved = true
                        cancelLongPress()
                    }
                    if (!moved || consumed) return true

                    val inwardDx = if (isRight) -dx else dx
                    if (!slidingVolume && inwardDx > 0f) {
                        feedbackOverlay.onPull(isRight, event.rawY, inwardDx, swipeThresholdPx)
                    }
                    if (!slidingVolume && inwardDx >= swipeThresholdPx && abs(inwardDx) > abs(dy) * 1.15f) {
                        consumed = true
                        feedbackOverlay.release()
                        ActionExecutor.run(context, prefs.edgeSwipeInAction, haptic = true)
                        return true
                    }

                    if (prefs.edgeSlideVolume && (slidingVolume || abs(dy) > touchSlop * 1.5f && abs(dy) > abs(dx) * 1.2f)) {
                        if (!slidingVolume) {
                            slidingVolume = true
                            feedbackOverlay.onVolume(isRight, event.rawY, ActionExecutor.currentMediaVolumePct(context))
                        } else {
                            feedbackOverlay.onVolume(isRight, event.rawY, ActionExecutor.currentMediaVolumePct(context))
                        }
                        val deltaY = lastVolY - event.rawY
                        if (abs(deltaY) >= volStepPx) {
                            val steps = (deltaY / volStepPx).toInt()
                            val raise = steps > 0
                            var lastPct = ActionExecutor.currentMediaVolumePct(context)
                            repeat(abs(steps).coerceAtMost(3)) {
                                lastPct = ActionExecutor.adjustVolumeStepSilent(context, raise)
                            }
                            feedbackOverlay.onVolume(isRight, event.rawY, lastPct)
                            lastVolY += -steps * volStepPx
                            if (prefs.hapticsEnabled) {
                                ActionExecutor.tick(context)
                            }
                        }
                    }
                    return true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    cancelLongPress()
                    feedbackOverlay.release()
                    if (!moved && !consumed) {
                        val dblAction = prefs.edgeDoubleTapAction
                        if (dblAction != BackupAction.NONE) {
                            val now = System.currentTimeMillis()
                            if (now - lastTapTime <= doubleTapTimeout) {
                                lastTapTime = 0L
                                ActionExecutor.run(context, dblAction, haptic = true)
                            } else {
                                lastTapTime = now
                            }
                        }
                    }
                    return true
                }
            }
            return false
        }

        private fun cancelLongPress() {
            pendingLongPress?.let { handler.removeCallbacks(it) }
            pendingLongPress = null
        }
    }
}
