package com.backupkeys.app

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Resolved color & shape tokens for BackupKeys v5's two curated themes:
 * - Quiet Luxury (CRED × Apple Settings): pure #000000 OLED, borderless calm sheets.
 * - Glossy Dreamy: deep twilight aurora + frosted translucent glass + pearl accents.
 */
internal data class ThemePalette(
    val style: UiStyle,
    val surface: Int,
    val surface2: Int,
    val border: Int,
    val divider: Int,
    val navBg: Int,
    val ink: Int,
    val muted: Int,
    val subtle: Int,
    val ctaFillStart: Int,
    val ctaFillEnd: Int,
    val ctaInk: Int,
    val accentDot: Int,
    val switchOnBg: Int,
    val switchOnKnob: Int,
    val switchOffBg: Int,
    val switchOffKnob: Int,
    val popupBgStart: Int,
    val popupBgEnd: Int,
    val popupBorder: Int,
    val sheetRadiusDp: Float,
    val btnRadiusDp: Float
)

internal object UiTheme {
    // Shared status tokens (used sparingly in diagnostics / tests)
    val MINT = Color.parseColor("#2EE59D")
    val AMBER = Color.parseColor("#F5B841")
    val CORAL = Color.parseColor("#FF5A5F")
    val INK_PRIMARY = Color.WHITE
    val INK_SECONDARY = Color.parseColor("#8A8A93")
    val INK_MUTED = Color.parseColor("#56565D")
    val SURFACE_ELEVATED = Color.parseColor("#1A1A1E")
    val CARD_BORDER = Color.parseColor("#1E1E22")

    fun palette(prefs: Prefs, reduceEffects: Boolean = false): ThemePalette {
        val accent = prefs.accentTheme
        return if (prefs.uiStyle == UiStyle.GLOSSY_DREAMY && !reduceEffects) {
            val useAccent = accent != AccentTheme.MONO
            ThemePalette(
                style = UiStyle.GLOSSY_DREAMY,
                surface = Color.argb(20, 255, 255, 255),
                surface2 = Color.argb(28, 255, 255, 255),
                border = Color.argb(42, 255, 255, 255),
                divider = Color.argb(24, 255, 255, 255),
                navBg = Color.argb(200, 7, 7, 15),
                ink = Color.parseColor("#F8F7FF"),
                muted = Color.parseColor("#C0BBD6"),
                subtle = Color.parseColor("#7D7698"),
                ctaFillStart = if (useAccent) accent.accentColor else Color.parseColor("#F3EEFF"),
                ctaFillEnd = if (useAccent) accent.accentColor else Color.parseColor("#C4E7F5"),
                ctaInk = if (useAccent) accent.onAccentColor else Color.parseColor("#161124"),
                accentDot = if (useAccent) accent.accentColor else Color.parseColor("#A78BFA"),
                switchOnBg = if (useAccent) accent.accentColor else Color.parseColor("#C4B5FD"),
                switchOnKnob = if (useAccent) accent.onAccentColor else Color.parseColor("#161124"),
                switchOffBg = Color.argb(32, 255, 255, 255),
                switchOffKnob = Color.parseColor("#B8B2CF"),
                popupBgStart = Color.argb(214, 30, 24, 48),
                popupBgEnd = Color.argb(208, 13, 16, 28),
                popupBorder = Color.argb(64, 255, 255, 255),
                sheetRadiusDp = 24f,
                btnRadiusDp = 16f
            )
        } else {
            val useAccent = accent != AccentTheme.MONO
            ThemePalette(
                style = UiStyle.QUIET_LUXURY,
                surface = Color.parseColor("#111113"),
                surface2 = Color.parseColor("#1A1A1E"),
                border = Color.TRANSPARENT,
                divider = Color.parseColor("#1E1E22"),
                navBg = Color.BLACK,
                ink = Color.WHITE,
                muted = Color.parseColor("#8A8A93"),
                subtle = Color.parseColor("#56565D"),
                ctaFillStart = accent.accentColor,
                ctaFillEnd = accent.accentColor,
                ctaInk = accent.onAccentColor,
                accentDot = if (useAccent) accent.accentColor else Color.WHITE,
                switchOnBg = accent.accentColor,
                switchOnKnob = accent.onAccentColor,
                switchOffBg = Color.parseColor("#27272B"),
                switchOffKnob = Color.parseColor("#8E8E93"),
                popupBgStart = Color.argb(232, 20, 20, 23),
                popupBgEnd = Color.argb(228, 12, 12, 14),
                popupBorder = Color.argb(34, 255, 255, 255),
                sheetRadiusDp = 20f,
                btnRadiusDp = 14f
            )
        }
    }

    /** Zero-cost static twilight aurora for Glossy Dreamy; pure OLED #000000 for Quiet Luxury. */
    fun screenBackdrop(p: ThemePalette): Drawable {
        if (p.style != UiStyle.GLOSSY_DREAMY) {
            return ColorDrawable(Color.BLACK)
        }
        val base = ColorDrawable(Color.parseColor("#05050B"))
        val topLeft = GradientDrawable().apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT
            setGradientCenter(0.18f, 0.10f)
            gradientRadius = 920f
            colors = intArrayOf(Color.argb(96, 124, 92, 255), Color.TRANSPARENT)
        }
        val bottomRight = GradientDrawable().apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT
            setGradientCenter(0.88f, 0.78f)
            gradientRadius = 860f
            colors = intArrayOf(Color.argb(66, 45, 212, 191), Color.TRANSPARENT)
        }
        return LayerDrawable(arrayOf(base, topLeft, bottomRight))
    }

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
            if (stroke != Color.TRANSPARENT) {
                setStroke(DisplayUtils.dp(context, 1f), stroke)
            }
        }

    fun ctaDrawable(context: Context, p: ThemePalette): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = DisplayUtils.dpF(context, p.btnRadiusDp)
            if (p.ctaFillStart == p.ctaFillEnd) {
                setColor(p.ctaFillStart)
            } else {
                orientation = GradientDrawable.Orientation.TL_BR
                colors = intArrayOf(p.ctaFillStart, p.ctaFillEnd)
            }
        }

    fun sheetDrawable(context: Context, p: ThemePalette): GradientDrawable =
        pillDrawable(context, p.surface, p.border, p.sheetRadiusDp)

    fun makeCard(context: Context, strokeColor: Int = CARD_BORDER): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = pillDrawable(context, Color.parseColor("#111113"), strokeColor, 22f)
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
        radiusDp: Float = 14f,
        onClick: () -> Unit
    ): TextView = TextView(context).apply {
        text = label
        gravity = Gravity.CENTER
        setTextColor(textColor)
        textSize = 13f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        background = pillDrawable(context, fill, stroke, radiusDp)
        setPadding(
            DisplayUtils.dp(context, 14f),
            DisplayUtils.dp(context, 10f),
            DisplayUtils.dp(context, 14f),
            DisplayUtils.dp(context, 10f)
        )
        if (!reduceEffects) attachPressScale(this, 0.965f)
        setOnClickListener { onClick() }
    }

    fun makeCtaButton(
        context: Context,
        label: String,
        p: ThemePalette,
        reduceEffects: Boolean,
        onClick: () -> Unit
    ): TextView = TextView(context).apply {
        text = label
        gravity = Gravity.CENTER
        setTextColor(p.ctaInk)
        textSize = 14f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        background = ctaDrawable(context, p)
        setPadding(
            DisplayUtils.dp(context, 16f),
            DisplayUtils.dp(context, 12f),
            DisplayUtils.dp(context, 16f),
            DisplayUtils.dp(context, 12f)
        )
        if (!reduceEffects) attachPressScale(this, 0.97f)
        setOnClickListener { onClick() }
    }

    @SuppressLint("ClickableViewAccessibility")
    fun attachPressScale(view: View, scale: Float) {
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> v.animate().scaleX(scale).scaleY(scale).setDuration(70L).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    v.animate().scaleX(1f).scaleY(1f).setDuration(110L).start()
            }
            false
        }
    }

    fun hairline(context: Context, color: Int, insetStartDp: Float = 0f): View = View(context).apply {
        setBackgroundColor(color)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            DisplayUtils.dp(context, 0.8f).coerceAtLeast(1)
        ).apply {
            marginStart = DisplayUtils.dp(context, insetStartDp)
        }
    }
}
