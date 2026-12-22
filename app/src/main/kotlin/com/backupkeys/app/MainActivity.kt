package com.backupkeys.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var rootContainer: LinearLayout
    private var expandedSections = mutableSetOf("ball", "edge")

    // Palette
    private val bgColor = Color.parseColor("#0E1117")
    private val cardColor = Color.parseColor("#161B25")
    private val cardBorder = Color.parseColor("#252D3D")
    private val accent = Color.parseColor("#60A5FA")
    private val accentSoft = Color.argb(40, 96, 165, 250)
    private val textPrimary = Color.parseColor("#F1F5F9")
    private val textSecondary = Color.parseColor("#94A3B8")
    private val green = Color.parseColor("#34D399")
    private val amber = Color.parseColor("#FBBF24")
    private val red = Color.parseColor("#F87171")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)

        val scroll = ScrollView(this).apply {
            setBackgroundColor(bgColor)
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
        }

        rootContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val padH = dp(16f)
            setPadding(padH, dp(16f), padH, dp(36f))
        }

        scroll.addView(rootContainer)
        setContentView(scroll)

        scroll.setOnApplyWindowInsetsListener { _, insets ->
            val top = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                insets.getInsets(WindowInsets.Type.systemBars()).top
            } else {
                @Suppress("DEPRECATION")
                insets.systemWindowInsetTop
            }
            val bottom = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                insets.getInsets(WindowInsets.Type.systemBars()).bottom
            } else {
                @Suppress("DEPRECATION")
                insets.systemWindowInsetBottom
            }
            rootContainer.setPadding(dp(16f), top + dp(14f), dp(16f), bottom + dp(32f))
            insets
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 10)
        }

        ensureServiceState()
        render()
    }

    override fun onResume() {
        super.onResume()
        ensureServiceState()
        render()
    }

    private fun ensureServiceState() {
        if (prefs.serviceEnabled && Settings.canDrawOverlays(this) && !BackupKeysService.isRunning) {
            BackupKeysService.start(this)
        }
    }

    private fun render() {
        rootContainer.removeAllViews()
        addHeader()
        addStatusCard()
        addBallSection()
        addEdgeSection()
        addPopupSection()
        addSensorsSection()
        addTilesAndWidgetsSection()
        addFooterActions()
    }

    private fun addHeader() {
        rootContainer.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(this@MainActivity).apply {
                text = "BackupKeys"
                setTextColor(textPrimary)
                textSize = 26f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            })
            addView(TextView(this@MainActivity).apply {
                text = "Lightweight volume & lock screen substitute · No Accessibility"
                setTextColor(textSecondary)
                textSize = 13f
                setPadding(0, dp(2f), 0, dp(14f))
            })
        })
    }

    private fun addStatusCard() {
        val canDraw = Settings.canDrawOverlays(this)
        val lockReady = LockAdminReceiver.isActive(this)
        val running = BackupKeysService.isRunning

        val card = makeCard().apply {
            // Overlay service status row
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                val dot = View(this@MainActivity).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(if (running && canDraw) green else amber)
                    }
                }
                addView(dot, LinearLayout.LayoutParams(dp(10f), dp(10f)).apply {
                    marginEnd = dp(10f)
                })
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(TextView(this@MainActivity).apply {
                        text = when {
                            !canDraw -> "Display Over Apps Needed"
                            running -> "Overlay Service Active"
                            else -> "Overlay Service Stopped"
                        }
                        setTextColor(textPrimary)
                        textSize = 15f
                        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    })
                    addView(TextView(this@MainActivity).apply {
                        text = when {
                            !canDraw -> "Required for Assistive Ball, Edge Strips & Popup"
                            running -> "Event-driven · No Accessibility · No internet"
                            else -> "Tap Start to show ball & edge gestures"
                        }
                        setTextColor(textSecondary)
                        textSize = 12f
                    })
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

                addView(makeChipButton(
                    label = when {
                        !canDraw -> "Grant"
                        running -> "Stop"
                        else -> "Start"
                    },
                    tint = if (!canDraw || !running) Color.parseColor("#0B1120") else textPrimary,
                    fill = if (!canDraw || !running) accent else Color.parseColor("#242C3D")
                ) {
                    when {
                        !canDraw -> {
                            startActivity(
                                Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:$packageName")
                                )
                            )
                        }
                        running -> {
                            prefs.serviceEnabled = false
                            BackupKeysService.stop(this@MainActivity)
                            rootContainer.postDelayed({ render() }, 180L)
                        }
                        else -> {
                            prefs.serviceEnabled = true
                            BackupKeysService.start(this@MainActivity)
                            rootContainer.postDelayed({ render() }, 180L)
                        }
                    }
                })
            })

            addView(divider(dp(10f)))

            // Lock Screen permission row (minimal force-lock Device Admin)
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                val dot = View(this@MainActivity).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(if (lockReady) green else amber)
                    }
                }
                addView(dot, LinearLayout.LayoutParams(dp(10f), dp(10f)).apply {
                    marginEnd = dp(10f)
                })
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(TextView(this@MainActivity).apply {
                        text = if (lockReady) "Screen Lock Ready" else "Screen Lock Permission"
                        setTextColor(textPrimary)
                        textSize = 14f
                        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    })
                    addView(TextView(this@MainActivity).apply {
                        text = if (lockReady) {
                            "Force-lock only · Disable here before uninstalling"
                        } else {
                            "Optional minimal Device Admin (force-lock only)"
                        }
                        setTextColor(textSecondary)
                        textSize = 11.5f
                    })
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

                addView(makeChipButton(
                    label = if (lockReady) "Disable" else "Enable",
                    tint = if (lockReady) textPrimary else Color.parseColor("#0B1120"),
                    fill = if (lockReady) Color.parseColor("#242C3D") else Color.parseColor("#A78BFA")
                ) {
                    if (lockReady) {
                        LockAdminReceiver.disable(this@MainActivity)
                        rootContainer.postDelayed({ render() }, 200L)
                    } else {
                        startActivity(LockAdminReceiver.createEnableIntent(this@MainActivity))
                    }
                })
            })

            addView(divider(dp(12f)))

            // Quick test row
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(makeChipButton("Test Volume Bar", accent, accentSoft) {
                    ActionExecutor.run(this@MainActivity, BackupAction.VOLUME_BAR, haptic = true)
                }, LinearLayout.LayoutParams(0, dp(40f), 1f).apply {
                    marginEnd = dp(8f)
                })
                addView(makeChipButton("Test Glassy Popup", textPrimary, Color.parseColor("#242C3D")) {
                    ActionExecutor.run(
                        this@MainActivity,
                        BackupAction.GLASSY_POPUP,
                        openSettingsIfUnavailable = true,
                        haptic = true
                    )
                }, LinearLayout.LayoutParams(0, dp(40f), 1f))
            })

            addView(switchRow(
                title = "Haptic feedback",
                subtitle = "Subtle vibration tick when a gesture fires",
                checked = prefs.hapticsEnabled
            ) { prefs.hapticsEnabled = it })
        }
        rootContainer.addView(card, cardMarginParams())
    }

    private fun addBallSection() {
        val body = addCollapsibleSection(
            key = "ball",
            title = "Assistive Ball",
            subtitle = "Floating button with opacity, auto-tuck & glassy popup",
            badgeText = if (prefs.ballEnabled) "ON" else "OFF",
            badgeColor = if (prefs.ballEnabled) accent else textSecondary
        ) ?: return

        body.addView(switchRow(
            title = "Enable Assistive Ball",
            subtitle = "~0% idle battery · Unregistered completely when OFF",
            checked = prefs.ballEnabled
        ) {
            prefs.ballEnabled = it
            render()
        })

        body.addView(pickerRow("Style", prefs.ballStyle.label) {
            showChoiceDialog("Ball Style", BallStyle.entries.map { it.label }) { idx ->
                prefs.ballStyle = BallStyle.entries[idx]
                render()
            }
        })

        body.addView(pickerRow("Size", "${prefs.ballSize.label} (${prefs.ballSize.sizeDp.toInt()} dp)") {
            showChoiceDialog("Ball Size", BallSize.entries.map { "${it.label} (${it.sizeDp.toInt()} dp)" }) { idx ->
                prefs.ballSize = BallSize.entries[idx]
                render()
            }
        })

        body.addView(sliderRow(
            title = "Active opacity",
            min = 10,
            max = 100,
            value = prefs.ballActiveAlpha,
            format = { "$it%" }
        ) { prefs.ballActiveAlpha = it })

        body.addView(sliderRow(
            title = "Idle opacity",
            min = 0,
            max = 100,
            value = prefs.ballIdleAlpha,
            format = { if (it == 0) "0% (invisible)" else "$it%" }
        ) { prefs.ballIdleAlpha = it })

        body.addView(pickerRow("Idle timeout", formatTimeout(prefs.ballIdleTimeoutMs)) {
            val options = listOf(2000L, 3000L, 5000L, 10000L, 30000L, 0L)
            showChoiceDialog("Idle Timeout", options.map(::formatTimeout)) { idx ->
                prefs.ballIdleTimeoutMs = options[idx]
                render()
            }
        })

        body.addView(pickerRow("Auto-tuck when idle", prefs.ballTuckMode.label) {
            showChoiceDialog("Auto-tuck Behavior", TuckMode.entries.map { it.label }) { idx ->
                prefs.ballTuckMode = TuckMode.entries[idx]
                render()
            }
        })

        body.addView(switchRow(
            title = "Lock position (unlocks Up/Down flicks)",
            subtitle = if (prefs.ballLocked) {
                "Locked: swipe Up/Down/Inward runs actions"
            } else {
                "Unlocked: drag to reposition · quick inward flick still runs action"
            },
            checked = prefs.ballLocked
        ) {
            prefs.ballLocked = it
            render()
        })

        body.addView(switchRow(
            title = "Auto-hide in landscape",
            subtitle = "Steps aside during full-screen videos & games",
            checked = prefs.hideInLandscape
        ) { prefs.hideInLandscape = it })

        body.addView(subHeader("Ball Actions"))
        body.addView(actionRow("Single tap", prefs.ballTapAction) { prefs.ballTapAction = it; render() })
        body.addView(actionRow("Double tap", prefs.ballDoubleTapAction) { prefs.ballDoubleTapAction = it; render() })
        body.addView(actionRow("Long press", prefs.ballLongPressAction) { prefs.ballLongPressAction = it; render() })
        body.addView(actionRow("Swipe inward", prefs.ballSwipeInAction) { prefs.ballSwipeInAction = it; render() })
        body.addView(actionRow("Swipe up (locked)", prefs.ballSwipeUpAction) { prefs.ballSwipeUpAction = it; render() })
        body.addView(actionRow("Swipe down (locked)", prefs.ballSwipeDownAction) { prefs.ballSwipeDownAction = it; render() })
    }

    private fun addEdgeSection() {
        val body = addCollapsibleSection(
            key = "edge",
            title = "Edge Swipe Strips",
            subtitle = "Left/right edge strips with slide volume & gestures",
            badgeText = if (prefs.edgeEnabled) "ON" else "OFF",
            badgeColor = if (prefs.edgeEnabled) accent else textSecondary
        ) ?: return

        body.addView(switchRow(
            title = "Enable Edge Strips",
            subtitle = "~0% idle battery · Passive touch targets on screen edges",
            checked = prefs.edgeEnabled
        ) {
            prefs.edgeEnabled = it
            render()
        })

        body.addView(pickerRow("Active edge(s)", prefs.edgeSide.label) {
            showChoiceDialog("Active Edge(s)", EdgeSide.entries.map { it.label }) { idx ->
                prefs.edgeSide = EdgeSide.entries[idx]
                render()
            }
        })

        body.addView(sliderRow(
            title = "Vertical start position",
            min = 5,
            max = 75,
            value = prefs.edgeTopPercent,
            format = { "$it%" }
        ) { prefs.edgeTopPercent = it })

        body.addView(sliderRow(
            title = "Strip height",
            min = 10,
            max = 75,
            value = prefs.edgeHeightPercent,
            format = { "$it%" }
        ) { prefs.edgeHeightPercent = it })

        body.addView(sliderRow(
            title = "Strip width",
            min = 10,
            max = 38,
            value = prefs.edgeWidthDp,
            format = { "$it dp" }
        ) { prefs.edgeWidthDp = it })

        body.addView(sliderRow(
            title = "Visibility tint",
            min = 0,
            max = 60,
            value = prefs.edgeTintAlpha,
            format = { if (it == 0) "0% (hidden)" else "$it%" }
        ) { prefs.edgeTintAlpha = it })

        body.addView(switchRow(
            title = "Slide up/down for continuous volume",
            subtitle = "Drag vertically along the strip to adjust volume smoothly",
            checked = prefs.edgeSlideVolume
        ) { prefs.edgeSlideVolume = it })

        body.addView(subHeader("Edge Strip Actions"))
        body.addView(actionRow("Swipe inward", prefs.edgeSwipeInAction) { prefs.edgeSwipeInAction = it; render() })
        body.addView(actionRow("Double tap", prefs.edgeDoubleTapAction) { prefs.edgeDoubleTapAction = it; render() })
        body.addView(actionRow("Long press", prefs.edgeLongPressAction) { prefs.edgeLongPressAction = it; render() })
    }

    private fun addPopupSection() {
        val body = addCollapsibleSection(
            key = "popup",
            title = "Glassy Popup",
            subtitle = "Frosted panel with Vol Bar, Vol +/-, Mute & Lock Screen",
            badgeText = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) "BLUR" else "FROST",
            badgeColor = accent
        ) ?: return

        body.addView(switchRow(
            title = "Live background blur (Android 12+)",
            subtitle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                "Real window blur behind popup; frosted fallback if device disables blur"
            } else {
                "Your Android version uses the lightweight frosted fallback automatically"
            },
            checked = prefs.popupBlurEnabled
        ) { prefs.popupBlurEnabled = it })

        body.addView(pickerRow("Auto-dismiss after", formatTimeout(prefs.popupAutoDismissMs)) {
            val options = listOf(3000L, 5000L, 8000L, 12000L, 0L)
            showChoiceDialog("Auto-dismiss", options.map(::formatTimeout)) { idx ->
                prefs.popupAutoDismissMs = options[idx]
                render()
            }
        })
    }

    private fun addSensorsSection() {
        val count = listOf(
            prefs.shakeEnabled,
            prefs.proxEnabled,
            prefs.flipEnabled,
            prefs.backTapEnabled
        ).count { it }

        val body = addCollapsibleSection(
            key = "sensors",
            title = "Sensor Gestures",
            subtitle = "Auto-paused whenever the screen turns off",
            badgeText = if (count > 0) "$count ON" else "ALL OFF",
            badgeColor = if (count > 0) amber else textSecondary
        ) ?: return

        body.addView(subHeader("Shake"))
        body.addView(switchRow(
            title = "Enable Shake",
            subtitle = "Quick double shake · Low battery (NORMAL sensor rate)",
            checked = prefs.shakeEnabled
        ) { prefs.shakeEnabled = it; render() })
        if (prefs.shakeEnabled) {
            body.addView(sliderRow("Shake sensitivity", 1, 10, prefs.shakeSensitivity, { "$it / 10" }) {
                prefs.shakeSensitivity = it
            })
            body.addView(cooldownRow("Shake cooldown", prefs.shakeCooldownMs) {
                prefs.shakeCooldownMs = it; render()
            })
            body.addView(actionRow("Shake action", prefs.shakeAction) { prefs.shakeAction = it; render() })
        }

        body.addView(subHeader("Proximity Wave"))
        body.addView(switchRow(
            title = "Enable Proximity Wave",
            subtitle = "Wave hand near earpiece · Ignored during phone calls",
            checked = prefs.proxEnabled
        ) { prefs.proxEnabled = it; render() })
        if (prefs.proxEnabled) {
            body.addView(cooldownRow("Wave cooldown", prefs.proxCooldownMs) {
                prefs.proxCooldownMs = it; render()
            })
            body.addView(actionRow("Wave action", prefs.proxAction) { prefs.proxAction = it; render() })
        }

        body.addView(subHeader("Flip Face-Down"))
        body.addView(switchRow(
            title = "Enable Flip Face-Down",
            subtitle = "Turns screen face-down from face-up to fire action",
            checked = prefs.flipEnabled
        ) { prefs.flipEnabled = it; render() })
        if (prefs.flipEnabled) {
            body.addView(cooldownRow("Flip cooldown", prefs.flipCooldownMs) {
                prefs.flipCooldownMs = it; render()
            })
            body.addView(actionRow("Flip action", prefs.flipAction) { prefs.flipAction = it; render() })
        }

        body.addView(subHeader("Back Double-Tap (Experimental)"))
        body.addView(switchRow(
            title = "Enable Back Double-Tap",
            subtitle = "Higher sampling rate while screen is on; may vary by phone",
            checked = prefs.backTapEnabled
        ) { prefs.backTapEnabled = it; render() })
        if (prefs.backTapEnabled) {
            body.addView(sliderRow("Tap sensitivity", 1, 10, prefs.backTapSensitivity, { "$it / 10" }) {
                prefs.backTapSensitivity = it
            })
            body.addView(cooldownRow("Tap cooldown", prefs.backTapCooldownMs) {
                prefs.backTapCooldownMs = it; render()
            })
            body.addView(actionRow("Tap action", prefs.backTapAction) { prefs.backTapAction = it; render() })
        }
    }

    private fun addTilesAndWidgetsSection() {
        val body = addCollapsibleSection(
            key = "extras",
            title = "Quick Tiles, Shortcuts & Widgets",
            subtitle = "Literally 0% background battery & zero overlays",
            badgeText = "0%",
            badgeColor = green
        ) ?: return

        body.addView(TextView(this).apply {
            text = "• Quick Settings Tiles: Pull down your notification shade → Edit → drag in \"Volume Bar\" or \"Lock Screen\".\n" +
                "• App Shortcuts: Long-press the BackupKeys icon on your home screen for instant Volume, Popup, or Lock shortcuts.\n" +
                "• 1×1 Widgets: Tap below to pin directly to your home screen."
            setTextColor(textSecondary)
            textSize = 12.5f
            setLineSpacing(dp(3f).toFloat(), 1f)
            setPadding(0, dp(4f), 0, dp(12f))
        })

        body.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(makeChipButton("Pin Volume", accent, accentSoft) {
                pinWidget(VolumeWidgetProvider::class.java)
            }, LinearLayout.LayoutParams(0, dp(40f), 1f).apply { marginEnd = dp(8f) })
            addView(makeChipButton("Pin Lock", Color.parseColor("#C4B5FD"), Color.argb(40, 167, 139, 250)) {
                pinWidget(LockWidgetProvider::class.java)
            }, LinearLayout.LayoutParams(0, dp(40f), 1f))
        })
    }

    private fun addFooterActions() {
        rootContainer.addView(makeChipButton("Reset All Defaults", red, Color.argb(26, 248, 113, 113)) {
            AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Reset defaults?")
                .setMessage("All gestures, opacities, and sensor toggles will be restored to default values.")
                .setPositiveButton("Reset") { _, _ ->
                    prefs.resetDefaults()
                    render()
                    Toast.makeText(this, "Defaults restored", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44f)).apply {
            topMargin = dp(8f)
        })
    }

    private fun pinWidget(providerClass: Class<*>) {
        val mgr = AppWidgetManager.getInstance(this)
        if (mgr.isRequestPinAppWidgetSupported) {
            mgr.requestPinAppWidget(ComponentName(this, providerClass), null, null)
        } else {
            Toast.makeText(this, "Add BackupKeys widgets from your launcher's widget picker.", Toast.LENGTH_LONG).show()
        }
    }

    private fun addCollapsibleSection(
        key: String,
        title: String,
        subtitle: String,
        badgeText: String,
        badgeColor: Int
    ): LinearLayout? {
        val isExpanded = key in expandedSections
        val card = makeCard()

        card.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2f), 0, dp(2f))
            setOnClickListener {
                if (isExpanded) expandedSections.remove(key) else expandedSections.add(key)
                render()
            }

            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(this@MainActivity).apply {
                    text = title
                    setTextColor(textPrimary)
                    textSize = 15.5f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                })
                addView(TextView(this@MainActivity).apply {
                    text = subtitle
                    setTextColor(textSecondary)
                    textSize = 12f
                })
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

            addView(TextView(this@MainActivity).apply {
                text = badgeText
                setTextColor(badgeColor)
                textSize = 11f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dpF(99f)
                    setColor(Color.argb(32, Color.red(badgeColor), Color.green(badgeColor), Color.blue(badgeColor)))
                }
                setPadding(dp(9f), dp(3f), dp(9f), dp(3f))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(8f)
            })

            addView(TextView(this@MainActivity).apply {
                text = if (isExpanded) "▾" else "▸"
                setTextColor(textSecondary)
                textSize = 16f
            })
        })

        var body: LinearLayout? = null
        if (isExpanded) {
            card.addView(divider(dp(10f)))
            body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            card.addView(body)
        }

        rootContainer.addView(card, cardMarginParams())
        return body
    }

    private fun switchRow(
        title: String,
        subtitle: String? = null,
        checked: Boolean,
        onChange: (Boolean) -> Unit
    ): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(8f), 0, dp(8f))

        val sw = Switch(this@MainActivity).apply {
            isChecked = checked
            thumbTintList = ColorStateList.valueOf(if (checked) accent else Color.parseColor("#CBD5E1"))
            trackTintList = ColorStateList.valueOf(if (checked) Color.argb(120, 96, 165, 250) else Color.parseColor("#334155"))
            setOnCheckedChangeListener { _, isChecked ->
                thumbTintList = ColorStateList.valueOf(if (isChecked) accent else Color.parseColor("#CBD5E1"))
                trackTintList = ColorStateList.valueOf(if (isChecked) Color.argb(120, 96, 165, 250) else Color.parseColor("#334155"))
                onChange(isChecked)
            }
        }

        setOnClickListener { sw.toggle() }

        addView(LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(this@MainActivity).apply {
                text = title
                setTextColor(textPrimary)
                textSize = 14f
            })
            if (subtitle != null) {
                addView(TextView(this@MainActivity).apply {
                    text = subtitle
                    setTextColor(textSecondary)
                    textSize = 11.5f
                })
            }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = dp(12f)
        })

        addView(sw)
    }

    private fun sliderRow(
        title: String,
        min: Int,
        max: Int,
        value: Int,
        format: (Int) -> String,
        onChange: (Int) -> Unit
    ): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(8f), 0, dp(6f))

        val valueText = TextView(this@MainActivity).apply {
            text = format(value)
            setTextColor(accent)
            textSize = 12.5f
        }

        addView(LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(TextView(this@MainActivity).apply {
                text = title
                setTextColor(textPrimary)
                textSize = 13.5f
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(valueText)
        })

        addView(SeekBar(this@MainActivity).apply {
            this.max = max - min
            progress = (value - min).coerceIn(0, max - min)
            progressTintList = ColorStateList.valueOf(accent)
            thumbTintList = ColorStateList.valueOf(accent)
            setPadding(0, dp(6f), 0, dp(2f))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    val actual = min + p
                    valueText.text = format(actual)
                    if (fromUser) onChange(actual)
                }

                override fun onStartTrackingTouch(sb: SeekBar?) = Unit
                override fun onStopTrackingTouch(sb: SeekBar?) = Unit
            })
        })
    }

    private fun pickerRow(title: String, value: String, onClick: () -> Unit): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(9f), 0, dp(9f))
            setOnClickListener { onClick() }
            addView(TextView(this@MainActivity).apply {
                text = title
                setTextColor(textPrimary)
                textSize = 13.5f
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(TextView(this@MainActivity).apply {
                text = "$value  ›"
                setTextColor(accent)
                textSize = 13f
            })
        }

    private fun actionRow(title: String, current: BackupAction, onSelect: (BackupAction) -> Unit) =
        pickerRow(title, current.label) {
            val actions = BackupAction.entries
            showChoiceDialog(title, actions.map { it.label }) { idx ->
                onSelect(actions[idx])
            }
        }

    private fun cooldownRow(title: String, currentMs: Long, onSelect: (Long) -> Unit) =
        pickerRow(title, formatTimeout(currentMs)) {
            val options = listOf(800L, 1200L, 1500L, 2000L, 3000L)
            showChoiceDialog(title, options.map(::formatTimeout)) { idx ->
                onSelect(options[idx])
            }
        }

    private fun showChoiceDialog(title: String, items: List<String>, onPicked: (Int) -> Unit) {
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(title)
            .setItems(items.toTypedArray()) { _, which -> onPicked(which) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun subHeader(label: String): TextView = TextView(this).apply {
        text = label.uppercase()
        setTextColor(textSecondary)
        textSize = 11f
        letterSpacing = 0.08f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setPadding(0, dp(12f), 0, dp(2f))
    }

    private fun makeCard(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dpF(18f)
            setColor(cardColor)
            setStroke(dp(1f), cardBorder)
        }
        setPadding(dp(16f), dp(14f), dp(16f), dp(14f))
    }

    private fun makeChipButton(label: String, tint: Int, fill: Int, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            setTextColor(tint)
            textSize = 12.5f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dpF(12f)
                setColor(fill)
            }
            setPadding(dp(14f), dp(8f), dp(14f), dp(8f))
            setOnClickListener { onClick() }
        }

    private fun divider(verticalMargin: Int): View = View(this).apply {
        setBackgroundColor(cardBorder)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1f)).apply {
            topMargin = verticalMargin
            bottomMargin = verticalMargin
        }
    }

    private fun cardMarginParams(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            bottomMargin = dp(12f)
        }

    private fun formatTimeout(ms: Long): String = when {
        ms <= 0L -> "Never"
        ms % 1000L == 0L -> "${ms / 1000L}s"
        else -> "${ms / 1000.0}s"
    }

    private fun dp(value: Float): Int = DisplayUtils.dp(this, value)
    private fun dpF(value: Float): Float = DisplayUtils.dpF(this, value)
}
