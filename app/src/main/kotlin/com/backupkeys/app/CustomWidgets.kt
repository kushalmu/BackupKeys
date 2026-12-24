package com.backupkeys.app

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Custom slim pill toggle switch (zero stock Android Switch chrome, ~0 KB bloat).
 */
@SuppressLint("ViewConstructor")
internal class ToggleSwitchView(
    context: Context,
    private val p: ThemePalette,
    private val reduceEffects: Boolean,
    initialChecked: Boolean,
    private val onToggle: (Boolean) -> Unit
) : FrameLayout(context) {

    var isChecked: Boolean = initialChecked
        private set

    private val trackW = DisplayUtils.dp(context, 42f)
    private val trackH = DisplayUtils.dp(context, 24f)
    private val knobSize = DisplayUtils.dp(context, 18f)
    private val inset = DisplayUtils.dp(context, 3f)
    private val travelPx = (trackW - knobSize - inset * 2).toFloat()

    private val knob = View(context)

    init {
        layoutParams = ViewGroup.LayoutParams(trackW, trackH)
        addView(knob, LayoutParams(knobSize, knobSize, Gravity.START or Gravity.CENTER_VERTICAL).apply {
            marginStart = inset
        })
        applyState(animate = false)
        setOnClickListener { toggle() }
    }

    fun toggle() {
        isChecked = !isChecked
        applyState(animate = !reduceEffects)
        onToggle(isChecked)
    }

    private fun applyState(animate: Boolean) {
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = trackH / 2f
            setColor(if (isChecked) p.switchOnBg else p.switchOffBg)
            if (!isChecked && p.border != Color.TRANSPARENT) {
                setStroke(DisplayUtils.dp(context, 0.8f).coerceAtLeast(1), p.divider)
            }
        }
        knob.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (isChecked) p.switchOnKnob else p.switchOffKnob)
        }
        val targetX = if (isChecked) travelPx else 0f
        if (animate) {
            knob.animate().translationX(targetX).setDuration(140L).start()
        } else {
            knob.translationX = targetX
        }
    }
}

/**
 * Custom ultra-clean hairline slider (3dp track + crisp circular knob).
 * Commits values on release so WindowManager overlays never thrash while dragging.
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
internal class HairlineSliderView(
    context: Context,
    private val p: ThemePalette,
    private val min: Int,
    private val max: Int,
    initialValue: Int,
    private val onDrag: (Int) -> Unit,
    private val onCommit: (Int) -> Unit
) : FrameLayout(context) {

    private var current = initialValue.coerceIn(min, max)
    private val trackH = DisplayUtils.dp(context, 3f)
    private val thumbSize = DisplayUtils.dp(context, 16f)
    private val padH = thumbSize / 2

    private val fill = View(context)
    private val thumb = View(context)

    init {
        val totalH = DisplayUtils.dp(context, 32f)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, totalH)

        val trackBg = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = trackH.toFloat()
                setColor(p.surface2)
            }
        }
        fill.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = trackH.toFloat()
            setColor(p.ctaFillStart)
        }
        fill.pivotX = 0f
        thumb.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(p.ink)
            setStroke(DisplayUtils.dp(context, 1.5f), p.ctaFillStart)
        }

        addView(trackBg, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, trackH, Gravity.CENTER_VERTICAL).apply {
            marginStart = padH
            marginEnd = padH
        })
        addView(fill, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, trackH, Gravity.CENTER_VERTICAL).apply {
            marginStart = padH
            marginEnd = padH
        })
        addView(thumb, LayoutParams(thumbSize, thumbSize, Gravity.START or Gravity.CENTER_VERTICAL))

        post { syncVisuals() }

        setOnTouchListener { _, event ->
            val usable = (width - thumbSize).coerceAtLeast(1)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    val frac = ((event.x - padH) / usable).coerceIn(0f, 1f)
                    val v = (min + (frac * (max - min) + 0.5f).toInt()).coerceIn(min, max)
                    if (v != current) {
                        current = v
                        syncVisuals()
                        onDrag(current)
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    parent?.requestDisallowInterceptTouchEvent(false)
                    onCommit(current)
                    true
                }
                else -> false
            }
        }
    }

    private fun syncVisuals() {
        val usable = (width - thumbSize).coerceAtLeast(0)
        val frac = if (max > min) (current - min).toFloat() / (max - min) else 0f
        fill.pivotX = 0f
        fill.scaleX = frac.coerceIn(0f, 1f)
        thumb.translationX = usable * frac
    }
}

/**
 * Sleek bottom-sheet picker matching Quiet Luxury & Glossy Dreamy (replaces stock AlertDialog).
 */
internal object BottomSheetPicker {
    fun show(
        activity: Activity,
        p: ThemePalette,
        title: String,
        items: List<String>,
        selectedIndex: Int = -1,
        onPicked: (Int) -> Unit
    ) {
        val dialog = Dialog(activity)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setGravity(Gravity.BOTTOM)
        }

        val sheetBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            val r = DisplayUtils.dpF(activity, 26f)
            cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            setColor(if (p.style == UiStyle.GLOSSY_DREAMY) Color.rgb(18, 16, 30) else Color.parseColor("#111113"))
            if (p.border != Color.TRANSPARENT) {
                setStroke(DisplayUtils.dp(activity, 1f), p.border)
            }
        }

        val sheet = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = sheetBg
            setPadding(
                DisplayUtils.dp(activity, 18f),
                DisplayUtils.dp(activity, 10f),
                DisplayUtils.dp(activity, 18f),
                DisplayUtils.dp(activity, 26f)
            )

            // Drag handle
            addView(View(activity).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = DisplayUtils.dpF(activity, 99f)
                    setColor(p.subtle)
                }
            }, LinearLayout.LayoutParams(
                DisplayUtils.dp(activity, 36f),
                DisplayUtils.dp(activity, 4f)
            ).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = DisplayUtils.dp(activity, 14f)
            })

            addView(TextView(activity).apply {
                text = title
                setTextColor(p.ink)
                textSize = 16f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setPadding(DisplayUtils.dp(activity, 4f), 0, 0, DisplayUtils.dp(activity, 10f))
            })

            items.forEachIndexed { idx, label ->
                if (idx > 0) addView(UiTheme.hairline(activity, p.divider))
                val isSel = idx == selectedIndex
                addView(LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(
                        DisplayUtils.dp(activity, 6f),
                        DisplayUtils.dp(activity, 14f),
                        DisplayUtils.dp(activity, 6f),
                        DisplayUtils.dp(activity, 14f)
                    )
                    setOnClickListener {
                        dialog.dismiss()
                        onPicked(idx)
                    }
                    addView(TextView(activity).apply {
                        text = label
                        setTextColor(if (isSel) p.ink else p.muted)
                        textSize = 14.5f
                        typeface = Typeface.create(if (isSel) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    if (isSel) {
                        addView(View(activity).apply {
                            background = GradientDrawable().apply {
                                shape = GradientDrawable.OVAL
                                setColor(p.accentDot)
                            }
                        }, LinearLayout.LayoutParams(DisplayUtils.dp(activity, 8f), DisplayUtils.dp(activity, 8f)))
                    }
                })
            }
        }

        dialog.setContentView(sheet)
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.show()
    }
}
