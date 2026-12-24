package com.backupkeys.app

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import kotlin.math.abs

class AssistiveBallController(
    private val context: Context,
    private val prefs: Prefs
) {
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val doubleTapTimeout = 230L
    private val longPressTimeout = ViewConfiguration.getLongPressTimeout().toLong()

    private var container: FrameLayout? = null
    private var visual: View? = null
    private var lp: WindowManager.LayoutParams? = null
    private var ballWidthPx = 0
    private var ballHeightPx = 0
    private var isIdle = false
    private var isDragging = false

    private val idleRunnable = Runnable { enterIdleState() }
    private var pendingSingleTap: Runnable? = null
    private var pendingLongPress: Runnable? = null
    private var lastTapTime = 0L

    fun rebuild() {
        remove()
        if (!prefs.ballEnabled) return
        if (prefs.hideInLandscape && DisplayUtils.isLandscape(context)) return
        attach()
    }

    fun remove() {
        handler.removeCallbacks(idleRunnable)
        cancelPendingTap()
        cancelPendingLongPress()
        val view = container ?: return
        container = null
        visual = null
        lp = null
        try {
            wm.removeView(view)
        } catch (_: Throwable) {
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attach() {
        val (screenW, screenH) = DisplayUtils.screenSize(context)
        val sizeDp = prefs.ballSize.sizeDp
        val style = prefs.ballStyle
        ballWidthPx = if (style == BallStyle.PILL) {
            DisplayUtils.dp(context, (sizeDp * 0.42f).coerceAtLeast(16f))
        } else {
            DisplayUtils.dp(context, sizeDp)
        }
        ballHeightPx = if (style == BallStyle.PILL) {
            DisplayUtils.dp(context, sizeDp * 1.45f)
        } else {
            DisplayUtils.dp(context, sizeDp)
        }

        val visualView = buildVisual(style)
        val outerPaddingH = DisplayUtils.dp(context, 4f)
        val outer = FrameLayout(context).apply {
            clipChildren = false
            clipToPadding = false
            val visLp = FrameLayout.LayoutParams(ballWidthPx, ballHeightPx).apply {
                gravity = Gravity.CENTER_VERTICAL or
                    if (prefs.ballSideRight) Gravity.END else Gravity.START
                if (prefs.ballSideRight) marginEnd = outerPaddingH else marginStart = outerPaddingH
            }
            addView(visualView, visLp)
        }

        val containerWidth = (ballWidthPx + outerPaddingH * 2).coerceAtLeast(DisplayUtils.dp(context, 28f))
        val targetY = ((screenH - ballHeightPx) * prefs.ballYFraction)
            .toInt()
            .coerceIn(0, (screenH - ballHeightPx).coerceAtLeast(0))

        val params = WindowManager.LayoutParams(
            containerWidth,
            ballHeightPx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = if (prefs.ballSideRight) screenW - containerWidth else 0
            y = targetY
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        outer.setOnTouchListener(BallTouchListener())

        try {
            wm.addView(outer, params)
            container = outer
            visual = visualView
            lp = params
            wakeBall(scheduleIdle = true)
        } catch (_: Throwable) {
            container = null
            visual = null
            lp = null
        }
    }

    private fun buildVisual(style: BallStyle): View {
        val accent = prefs.accentTheme.accentColor
        val strokeColor = Color.argb(185, Color.red(accent), Color.green(accent), Color.blue(accent))
        return when (style) {
            BallStyle.DOT -> View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.argb(215, 10, 11, 14))
                    setStroke(DisplayUtils.dp(context, 1.5f), strokeColor)
                }
            }
            BallStyle.PILL -> View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = DisplayUtils.dpF(context, 99f)
                    setColor(Color.argb(215, 12, 13, 16))
                    setStroke(DisplayUtils.dp(context, 1.5f), strokeColor)
                }
            }
            BallStyle.RING -> View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.argb(40, 0, 0, 0))
                    setStroke(DisplayUtils.dp(context, 2.5f), Color.argb(225, Color.red(accent), Color.green(accent), Color.blue(accent)))
                }
            }
            BallStyle.ICON -> FrameLayout(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.argb(220, 10, 11, 14))
                    setStroke(DisplayUtils.dp(context, 1.5f), strokeColor)
                }
                addView(ImageView(context).apply {
                    setImageResource(R.drawable.ic_volume)
                    setColorFilter(accent)
                }, FrameLayout.LayoutParams(
                    (ballWidthPx * 0.46f).toInt(),
                    (ballHeightPx * 0.46f).toInt(),
                    Gravity.CENTER
                ))
            }
        }
    }

    private fun wakeBall(scheduleIdle: Boolean) {
        handler.removeCallbacks(idleRunnable)
        isIdle = false
        val v = visual ?: return
        val activeAlpha = prefs.ballActiveAlpha / 100f
        v.animate().cancel()
        if (UiTheme.shouldReduceEffects(context, prefs)) {
            v.alpha = activeAlpha
            v.translationX = 0f
        } else {
            v.animate()
                .alpha(activeAlpha)
                .translationX(0f)
                .setDuration(130L)
                .setInterpolator(DecelerateInterpolator())
                .start()
        }
        if (scheduleIdle) {
            scheduleIdleTimer()
        }
    }

    private fun scheduleIdleTimer() {
        handler.removeCallbacks(idleRunnable)
        val timeout = prefs.ballIdleTimeoutMs
        if (timeout > 0L) {
            handler.postDelayed(idleRunnable, timeout)
        }
    }

    private fun enterIdleState() {
        if (isDragging) return
        val v = visual ?: return
        isIdle = true
        val idleAlpha = prefs.ballIdleAlpha / 100f
        val tuckTx = computeTuckTranslationX()
        v.animate().cancel()
        if (UiTheme.shouldReduceEffects(context, prefs)) {
            v.alpha = idleAlpha
            v.translationX = tuckTx
        } else {
            v.animate()
                .alpha(idleAlpha)
                .translationX(tuckTx)
                .setDuration(240L)
                .setInterpolator(DecelerateInterpolator())
                .start()
        }
    }

    private fun computeTuckTranslationX(): Float {
        val dir = if (prefs.ballSideRight) 1f else -1f
        return when (prefs.ballTuckMode) {
            TuckMode.NONE -> 0f
            TuckMode.PEEK -> dir * (ballWidthPx * 0.56f)
            TuckMode.FULL -> dir * (ballWidthPx * 0.88f)
        }
    }

    private fun snapToNearestEdge() {
        val params = lp ?: return
        val view = container ?: return
        val (screenW, screenH) = DisplayUtils.screenSize(context)
        val centerX = params.x + params.width / 2f
        val rightSide = centerX >= screenW / 2f
        prefs.ballSideRight = rightSide
        val usableH = (screenH - ballHeightPx).coerceAtLeast(1)
        prefs.ballYFraction = (params.y.toFloat() / usableH).coerceIn(0.08f, 0.90f)

        params.x = if (rightSide) screenW - params.width else 0
        params.y = params.y.coerceIn(0, usableH)
        try {
            wm.updateViewLayout(view, params)
        } catch (_: Throwable) {
        }
        // Align inner visual gravity to the new edge.
        val v = visual ?: return
        val outerPaddingH = DisplayUtils.dp(context, 4f)
        val visLp = v.layoutParams as? FrameLayout.LayoutParams ?: return
        visLp.gravity = Gravity.CENTER_VERTICAL or if (rightSide) Gravity.END else Gravity.START
        visLp.marginEnd = if (rightSide) outerPaddingH else 0
        visLp.marginStart = if (!rightSide) outerPaddingH else 0
        v.layoutParams = visLp
    }

    private fun cancelPendingTap() {
        pendingSingleTap?.let { handler.removeCallbacks(it) }
        pendingSingleTap = null
    }

    private fun cancelPendingLongPress() {
        pendingLongPress?.let { handler.removeCallbacks(it) }
        pendingLongPress = null
    }

    private inner class BallTouchListener : View.OnTouchListener {
        private var downRawX = 0f
        private var downRawY = 0f
        private var startLpX = 0
        private var startLpY = 0
        private var downTime = 0L
        private var longPressFired = false
        private var gestureConsumed = false
        private var moved = false
        private var wasIdleOnDown = false
        private var cachedScreenW = 0
        private var cachedScreenH = 0

        override fun onTouch(v: View, event: MotionEvent): Boolean {
            val params = lp ?: return false
            val view = container ?: return false

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val (sw, sh) = DisplayUtils.screenSize(context)
                    cachedScreenW = sw
                    cachedScreenH = sh
                    wasIdleOnDown = isIdle
                    wakeBall(scheduleIdle = false)
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startLpX = params.x
                    startLpY = params.y
                    downTime = System.currentTimeMillis()
                    longPressFired = false
                    gestureConsumed = false
                    moved = false
                    isDragging = false

                    if (prefs.ballLongPressAction != BackupAction.NONE) {
                        val lpRun = Runnable {
                            if (!moved && !gestureConsumed) {
                                longPressFired = true
                                gestureConsumed = true
                                ActionExecutor.run(
                                    context,
                                    prefs.ballLongPressAction,
                                    haptic = true
                                )
                            }
                        }
                        pendingLongPress = lpRun
                        handler.postDelayed(lpRun, longPressTimeout)
                    }
                    return true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!moved && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        moved = true
                        cancelPendingLongPress()
                    }
                    if (!moved || gestureConsumed) return true

                    val swipeThreshold = DisplayUtils.dpF(context, 30f)
                    val inwardDx = if (prefs.ballSideRight) -dx else dx

                    if (prefs.ballLocked) {
                        // Locked mode: quick flicks up / down / inward trigger actions directly.
                        if (inwardDx > swipeThreshold && abs(inwardDx) > abs(dy)) {
                            gestureConsumed = true
                            ActionExecutor.run(context, prefs.ballSwipeInAction, haptic = true)
                        } else if (abs(dy) > swipeThreshold && abs(dy) > abs(dx)) {
                            gestureConsumed = true
                            val act = if (dy < 0) prefs.ballSwipeUpAction else prefs.ballSwipeDownAction
                            ActionExecutor.run(context, act, haptic = true)
                        }
                    } else {
                        // Unlocked mode: quick inward flick still works if fast, otherwise drag smoothly.
                        val elapsed = System.currentTimeMillis() - downTime
                        if (!isDragging &&
                            elapsed < 220L &&
                            inwardDx > DisplayUtils.dpF(context, 38f) &&
                            abs(inwardDx) > abs(dy) * 1.4f &&
                            prefs.ballSwipeInAction != BackupAction.NONE
                        ) {
                            gestureConsumed = true
                            ActionExecutor.run(context, prefs.ballSwipeInAction, haptic = true)
                            return true
                        }
                        isDragging = true
                        params.x = (startLpX + dx).toInt().coerceIn(0, (cachedScreenW - params.width).coerceAtLeast(0))
                        params.y = (startLpY + dy).toInt().coerceIn(0, (cachedScreenH - ballHeightPx).coerceAtLeast(0))
                        try {
                            wm.updateViewLayout(view, params)
                        } catch (_: Throwable) {
                        }
                    }
                    return true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    cancelPendingLongPress()
                    val wasDragging = isDragging
                    isDragging = false

                    if (wasDragging) {
                        snapToNearestEdge()
                        scheduleIdleTimer()
                        return true
                    }

                    if (!moved && !longPressFired && !gestureConsumed) {
                        // If fully tucked & tapped only to peek back out? Still run tap action for responsiveness!
                        handleTap()
                    }

                    scheduleIdleTimer()
                    return true
                }
            }
            return false
        }

        private fun handleTap() {
            val dblAction = prefs.ballDoubleTapAction
            val tapAction = prefs.ballTapAction
            if (dblAction == BackupAction.NONE) {
                ActionExecutor.run(context, tapAction, haptic = true)
                return
            }

            val now = System.currentTimeMillis()
            if (now - lastTapTime <= doubleTapTimeout) {
                lastTapTime = 0L
                cancelPendingTap()
                ActionExecutor.run(context, dblAction, haptic = true)
            } else {
                lastTapTime = now
                cancelPendingTap()
                val singleRun = Runnable {
                    lastTapTime = 0L
                    ActionExecutor.run(context, tapAction, haptic = true)
                }
                pendingSingleTap = singleRun
                handler.postDelayed(singleRun, doubleTapTimeout)
            }
        }
    }
}
