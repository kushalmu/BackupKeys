package com.backupkeys.app

import android.app.ActivityManager
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Shared OLED CRED/Airbnb design tokens and lightweight view helpers.
 * Automatically degrades transitions cleanly on low-RAM devices or when
 * system animations are turned off.
 */
internal object UiTheme {
    val BG_OLED = Color.BLACK
    val CARD_FILL = Color.parseColor("#0C0D10")
    val CARD_BORDER = Color.parseColor("#1E2128")
    val SURFACE_ELEVATED = Color.parseColor("#16181E")
    val HAIRLINE = Color.parseColor("#1A1D24")
    val INK_PRIMARY = Color.WHITE
    val INK_SECONDARY = Color.parseColor("#8E929B")
    val INK_MUTED = Color.parseColor("#5C616C")
    val MINT = Color.parseColor("#2EE59D")
    val AMBER = Color.parseColor("#F5B841")
    val CORAL = Color.parseColor("#FF5A5F")
    val ICE = Color.parseColor("#5EB1FF")

    fun shouldReduceEffects(context: Context, prefs: Prefs): Boolean {
        if (prefs.lowEndMode) return true
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        if (am != null && am.isLowRamDevice) return true
        return !ValueAnimator.areAnimatorsEnabled()
    }

    fun pillDrawable(context: Context, fill: Int, stroke: Int, radiusDp: Float): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = DisplayUtils.dpF(context, radiusDp)
            setColor(fill)
            setStroke(DisplayUtils.dp(context, 1f), stroke)
        }

    fun makeCard(context: Context, strokeColor: Int = CARD_BORDER): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = pillDrawable(context, CARD_FILL, strokeColor, 22f)
            setPadding(
                DisplayUtils.dp(context, 18f),
                DisplayUtils.dp(context, 16f),
                DisplayUtils.dp(context, 18f),
                DisplayUtils.dp(context, 16f)
            )
        }

    fun makeButton(
        context: Context,
        label: String,
        textColor: Int,
        fill: Int,
        stroke: Int,
        reduceEffects: Boolean,
        onClick: () -> Unit
    ): TextView = TextView(context).apply {
        text = label
        gravity = Gravity.CENTER
        setTextColor(textColor)
        textSize = 12.5f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        background = pillDrawable(context, fill, stroke, 14f)
        setPadding(
            DisplayUtils.dp(context, 12f),
            DisplayUtils.dp(context, 8f),
            DisplayUtils.dp(context, 12f),
            DisplayUtils.dp(context, 8f)
        )
        if (!reduceEffects) {
            attachPressScale(this, 0.96f)
        }
        setOnClickListener { onClick() }
    }

    @SuppressLint("ClickableViewAccessibility")
    fun attachPressScale(view: View, scale: Float) {
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> v.animate().scaleX(scale).scaleY(scale).setDuration(70L).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    v.animate().scaleX(1f).scaleY(1f).setDuration(105L).start()
            }
            false
        }
    }

    fun rowDivider(context: Context, vMarginPx: Int): View = View(context).apply {
        setBackgroundColor(HAIRLINE)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, DisplayUtils.dp(context, 1f)).apply {
            topMargin = vMarginPx
            bottomMargin = vMarginPx
        }
    }

    fun cardGap(bottomPx: Int): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = bottomPx }
}
