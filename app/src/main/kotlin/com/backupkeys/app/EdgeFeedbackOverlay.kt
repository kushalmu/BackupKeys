package com.backupkeys.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator

/**
 * Lightweight, zero-dependency edge feedback overlay.
 *
 * Attached to WindowManager ONLY while the user touches the edge strip
 * (and briefly while snapping back), so idle memory/CPU/battery cost is 0%.
 *
 * Mode 1 (pull): rubber-band elastic Bezier arc bending out from the edge.
 * Mode 2 (volume): smoothly morphs into a sleek vertical glass volume capsule
 * with real-time fill and % readout — no duplicate system volume bar!
 */
internal class EdgeFeedbackOverlay(
    private val context: Context,
    private val prefs: Prefs
) {
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private var view: ArcView? = null
    private var removeAnimator: ValueAnimator? = null
    private val removeRunnable = Runnable { detachImmediate() }

    fun onPull(isRight: Boolean, rawY: Float, inwardPx: Float, maxPullPx: Float) {
        handler.removeCallbacks(removeRunnable)
        removeAnimator?.cancel()
        val v = ensureAttached(isRight) ?: return
        v.isRight = isRight
        v.fingerY = rawY
        v.pullFraction = (inwardPx / maxPullPx).coerceIn(0f, 1f)
        v.volumeMode = false
        v.invalidate()
    }

    fun onVolume(isRight: Boolean, rawY: Float, volumePct: Int) {
        handler.removeCallbacks(removeRunnable)
        removeAnimator?.cancel()
        val v = ensureAttached(isRight) ?: return
        v.isRight = isRight
        v.fingerY = rawY
        v.volumeMode = true
        v.volumePct = volumePct.coerceIn(0, 100)
        v.invalidate()
    }

    fun release() {
        val v = view ?: return
        removeAnimator?.cancel()
        handler.removeCallbacks(removeRunnable)
        if (UiTheme.shouldReduceEffects(context, prefs)) {
            detachImmediate()
            return
        }
        val startPull = v.pullFraction
        if (v.volumeMode) {
            handler.postDelayed({
                val cur = view ?: return@postDelayed
                cur.animate().alpha(0f).setDuration(150L).withEndAction { detachImmediate() }.start()
            }, 320L)
        } else {
            removeAnimator = ValueAnimator.ofFloat(startPull, 0f).apply {
                duration = 170L
                interpolator = DecelerateInterpolator(2.0f)
                addUpdateListener { anim ->
                    v.pullFraction = anim.animatedValue as Float
                    v.alpha = (v.pullFraction / startPull.coerceAtLeast(0.05f)).coerceIn(0f, 1f)
                    v.invalidate()
                }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) {
                        detachImmediate()
                    }
                })
                start()
            }
        }
    }

    fun detachImmediate() {
        handler.removeCallbacks(removeRunnable)
        removeAnimator?.cancel()
        removeAnimator = null
        val v = view ?: return
        view = null
        try {
            wm.removeView(v)
        } catch (_: Throwable) {
        }
    }

    private fun ensureAttached(isRight: Boolean): ArcView? {
        view?.let {
            if (it.isRight == isRight) {
                it.alpha = 1f
                return it
            }
            detachImmediate()
        }
        val v = ArcView(context, prefs, isRight)
        val widthPx = DisplayUtils.dp(context, 78f)
        val lp = WindowManager.LayoutParams(
            widthPx,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or if (isRight) Gravity.END else Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        return try {
            wm.addView(v, lp)
            view = v
            v
        } catch (_: Throwable) {
            null
        }
    }

    private class ArcView(
        context: Context,
        prefs: Prefs,
        var isRight: Boolean
    ) : View(context) {

        private val p = UiTheme.palette(prefs, UiTheme.shouldReduceEffects(context, prefs))
        private val density = context.resources.displayMetrics.density

        var fingerY = 600f
        var pullFraction = 0f
        var volumeMode = false
        var volumePct = 0

        private val path = Path()
        private val rect = RectF()
        private val fillRect = RectF()

        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = if (p.style == UiStyle.GLOSSY_DREAMY) Color.argb(215, 24, 20, 40) else Color.argb(228, 17, 17, 20)
        }
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.2f * density
            color = Color.argb(72, 255, 255, 255)
        }
        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = p.surface2
        }
        private val levelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = p.ctaFillStart
        }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = p.ink
            textSize = 11f * density
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
        private val chevronPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f * density
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = p.ink
        }

        override fun onDraw(canvas: Canvas) {
            if (!volumeMode) {
                drawElasticArc(canvas)
            } else {
                drawVolumePill(canvas)
            }
        }

        private fun drawElasticArc(canvas: Canvas) {
            if (pullFraction <= 0.01f) return
            val w = width.toFloat()
            val edgeX = if (isRight) w else 0f
            val dir = if (isRight) -1f else 1f
            val bulge = (10f + 34f * pullFraction) * density
            val halfSpan = 74f * density
            val cy = fingerY.coerceIn(halfSpan, (height - halfSpan).coerceAtLeast(halfSpan))

            path.reset()
            path.moveTo(edgeX, cy - halfSpan)
            path.cubicTo(
                edgeX, cy - halfSpan * 0.45f,
                edgeX + dir * bulge, cy - halfSpan * 0.30f,
                edgeX + dir * bulge, cy
            )
            path.cubicTo(
                edgeX + dir * bulge, cy + halfSpan * 0.30f,
                edgeX, cy + halfSpan * 0.45f,
                edgeX, cy + halfSpan
            )
            path.close()

            bgPaint.alpha = (160 + (68 * pullFraction)).toInt().coerceIn(0, 235)
            canvas.drawPath(path, bgPaint)
            canvas.drawPath(path, strokePaint)

            // Crisp directional chevron inside the arc
            val cx = edgeX + dir * (bulge * 0.48f)
            val sz = 4.5f * density
            chevronPaint.alpha = (pullFraction * 255).toInt().coerceIn(0, 255)
            path.reset()
            path.moveTo(cx - dir * sz * 0.5f, cy - sz)
            path.lineTo(cx + dir * sz * 0.6f, cy)
            path.lineTo(cx - dir * sz * 0.5f, cy + sz)
            canvas.drawPath(path, chevronPaint)
        }

        private fun drawVolumePill(canvas: Canvas) {
            val pillW = 46f * density
            val pillH = 166f * density
            val marginEdge = 12f * density
            val left = if (isRight) width - pillW - marginEdge else marginEdge
            val cy = fingerY.coerceIn(pillH * 0.6f, (height - pillH * 0.6f).coerceAtLeast(pillH * 0.6f))
            val top = cy - pillH / 2f
            val r = pillW / 2f

            rect.set(left, top, left + pillW, top + pillH)
            bgPaint.alpha = 232
            canvas.drawRoundRect(rect, r, r, bgPaint)
            canvas.drawRoundRect(rect, r, r, strokePaint)

            // Inner vertical volume bar
            val barW = 8f * density
            val barTop = top + 18f * density
            val barBottom = top + pillH - 36f * density
            val barLeft = rect.centerX() - barW / 2f
            val barH = (barBottom - barTop).coerceAtLeast(10f)

            fillRect.set(barLeft, barTop, barLeft + barW, barBottom)
            canvas.drawRoundRect(fillRect, barW / 2f, barW / 2f, trackPaint)

            val frac = volumePct / 100f
            val filledTop = barBottom - (barH * frac)
            if (frac > 0.01f) {
                fillRect.set(barLeft, filledTop, barLeft + barW, barBottom)
                canvas.drawRoundRect(fillRect, barW / 2f, barW / 2f, levelPaint)
            }

            // Tabular % readout at bottom of capsule
            canvas.drawText("$volumePct%", rect.centerX(), top + pillH - 14f * density, textPaint)
        }
    }
}
