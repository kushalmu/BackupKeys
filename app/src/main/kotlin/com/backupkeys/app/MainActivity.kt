package com.backupkeys.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import kotlin.math.sqrt

class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var scrollView: ScrollView
    private lateinit var rootContainer: LinearLayout
    private var expandedSections = mutableSetOf("ball", "sensors")
    private var previewBallIdle = false
    private var ballPreviewVisual: View? = null
    private var onboardingStep = 0
    private var reduceEffects = false

    private val accentColor: Int get() = prefs.accentTheme.accentColor
    private val onAccentColor: Int get() = prefs.accentTheme.onAccentColor

    // Shared OLED CRED / Airbnb palette from UiTheme
    private val bgOled = UiTheme.BG_OLED
    private val cardFill = UiTheme.CARD_FILL
    private val cardBorder = UiTheme.CARD_BORDER
    private val surfaceElevated = UiTheme.SURFACE_ELEVATED
    private val hairline = UiTheme.HAIRLINE
    private val inkPrimary = UiTheme.INK_PRIMARY
    private val inkSecondary = UiTheme.INK_SECONDARY
    private val inkMuted = UiTheme.INK_MUTED
    private val mint = UiTheme.MINT
    private val amber = UiTheme.AMBER
    private val coral = UiTheme.CORAL
    private val ice = UiTheme.ICE

    // Live Shake Calibration Meter (only active while resumed AND Sensors card is expanded)
    private var sensorManager: SensorManager? = null
    private var accelSensor: Sensor? = null
    private var meterRegistered = false
    private var meterGravityInit = false
    private var mgx = 0f
    private var mgy = 0f
    private var mgz = 0f
    private var meterTrack: FrameLayout? = null
    private var meterFill: View? = null
    private var meterMarker: View? = null
    private var meterReadout: TextView? = null
    private var meterPeakG = 0f
    private var meterPeakResetAt = 0L

    private val meterListener = object : SensorEventListener {
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        override fun onSensorChanged(event: SensorEvent) {
            val x = event.values[0]
            val y = event.values[1]
            val z = event.values[2]
            if (!meterGravityInit) {
                mgx = x; mgy = y; mgz = z
                meterGravityInit = true
                return
            }
            val a = 0.80f
            mgx = a * mgx + (1f - a) * x
            mgy = a * mgy + (1f - a) * y
            mgz = a * mgz + (1f - a) * z
            val lx = x - mgx
            val ly = y - mgy
            val lz = z - mgz
            val mag = sqrt(lx * lx + ly * ly + lz * lz)
            val now = System.currentTimeMillis()
            if (mag >= meterPeakG || now > meterPeakResetAt) {
                meterPeakG = mag
                meterPeakResetAt = now + 900L
            }
            updateShakeMeterUi(mag)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        accelSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        val scroll = ScrollView(this).apply {
            setBackgroundColor(bgOled)
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        scrollView = scroll

        rootContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18f), dp(16f), dp(18f), dp(36f))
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
            rootContainer.setPadding(dp(18f), top + dp(16f), dp(18f), bottom + dp(34f))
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

    override fun onPause() {
        stopShakeMeter()
        super.onPause()
    }

    private fun ensureServiceState() {
        if (prefs.serviceEnabled && Settings.canDrawOverlays(this) && !BackupKeysService.isRunning) {
            BackupKeysService.start(this)
        }
    }

    private fun syncShakeMeter() {
        val shouldRun = "sensors" in expandedSections && prefs.shakeEnabled && !isFinishing
        if (shouldRun) startShakeMeter() else stopShakeMeter()
    }

    private fun startShakeMeter() {
        if (meterRegistered || accelSensor == null) return
        meterGravityInit = false
        meterPeakG = 0f
        sensorManager?.registerListener(meterListener, accelSensor, SensorManager.SENSOR_DELAY_UI)
        meterRegistered = true
    }

    private fun stopShakeMeter() {
        if (!meterRegistered) return
        sensorManager?.unregisterListener(meterListener)
        meterRegistered = false
    }

    private fun updateShakeMeterUi(liveMag: Float) {
        val track = meterTrack ?: return
        val fill = meterFill ?: return
        val marker = meterMarker ?: return
        val readout = meterReadout ?: return

        val maxScale = 20f
        val threshold = SensorGestureController.shakeThreshold(prefs.shakeSensitivity)
        val crossed = liveMag >= threshold

        // Zero-layout GPU transforms (no requestLayout() per sensor sample = lag-free on low-end phones).
        val w = track.width
        if (w > 0) {
            fill.pivotX = 0f
            fill.scaleX = (liveMag / maxScale).coerceIn(0f, 1f)
            (fill.background as? GradientDrawable)?.setColor(if (crossed) mint else inkPrimary)
            val markerX = ((threshold.coerceIn(0f, maxScale) / maxScale) * w)
                .coerceIn(0f, (w - dp(2f)).coerceAtLeast(0).toFloat())
            marker.translationX = markerX
        }

        val live10 = (liveMag * 10f).toInt()
        val thr10 = (threshold * 10f).toInt()
        val peak10 = (meterPeakG * 10f).toInt()
        readout.text = "${live10 / 10}.${live10 % 10}  /  threshold ${thr10 / 10}.${thr10 % 10} m/s²  (peak ${peak10 / 10}.${peak10 % 10})"
        readout.setTextColor(if (crossed) mint else inkSecondary)
    }

    private fun render() {
        val prevScrollY = if (::scrollView.isInitialized) scrollView.scrollY else 0
        reduceEffects = UiTheme.shouldReduceEffects(this, prefs)
        meterTrack = null
        meterFill = null
        meterMarker = null
        meterReadout = null
        ballPreviewVisual = null

        rootContainer.removeAllViews()
        if (!prefs.onboardingDone) {
            stopShakeMeter()
            renderOnboarding()
            return
        }
        addHeader()
        addHeroCard()
        addQuickActionsStrip()
        addAppearanceAndPresetsCard()
        addReliabilityCard()
        addBallSection()
        addEdgeSection()
        addPopupSection()
        addSensorsSection()
        addTilesAndWidgetsSection()
        addFooter()

        if (prevScrollY > 0 && ::scrollView.isInitialized) {
            scrollView.post { scrollView.scrollTo(0, prevScrollY) }
        }
        syncShakeMeter()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data?.data == null) return
        val uri = data.data ?: return
        when (requestCode) {
            REQ_EXPORT -> {
                try {
                    contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(prefs.exportJson().toByteArray(Charsets.UTF_8))
                    }
                    Toast.makeText(this, "Settings exported", Toast.LENGTH_SHORT).show()
                } catch (_: Throwable) {
                    Toast.makeText(this, "Export failed", Toast.LENGTH_SHORT).show()
                }
            }
            REQ_IMPORT -> {
                try {
                    val raw = contentResolver.openInputStream(uri)?.use { inp ->
                        inp.bufferedReader(Charsets.UTF_8).readText()
                    } ?: ""
                    if (prefs.importJson(raw)) {
                        BackupKeysService.instance?.applyConfig()
                        Toast.makeText(this, "Settings imported", Toast.LENGTH_SHORT).show()
                        render()
                    } else {
                        Toast.makeText(this, "Invalid BackupKeys file", Toast.LENGTH_SHORT).show()
                    }
                } catch (_: Throwable) {
                    Toast.makeText(this, "Import failed", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun renderOnboarding() {
        val canDraw = Settings.canDrawOverlays(this)
        val lockReady = LockAdminReceiver.isActive(this)

        rootContainer.addView(TextView(this).apply {
            text = "BACKUPKEYS  ·  STEP ${onboardingStep + 1} OF 2"
            setTextColor(inkMuted)
            textSize = 10.5f
            letterSpacing = 0.20f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(dp(2f), dp(28f), dp(2f), dp(12f))
        })

        if (onboardingStep == 0) {
            rootContainer.addView(TextView(this).apply {
                text = "Replace broken\nbuttons cleanly."
                setTextColor(inkPrimary)
                textSize = 30f
                letterSpacing = -0.025f
                setLineSpacing(dp(2f).toFloat(), 1f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setPadding(dp(2f), 0, dp(2f), dp(10f))
            })
            rootContainer.addView(TextView(this).apply {
                text = "Zero AccessibilityService. Zero internet. Pure OLED black."
                setTextColor(inkSecondary)
                textSize = 13.5f
                setPadding(dp(2f), 0, dp(2f), dp(24f))
            })

            val permCard = makeCard().apply {
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(TextView(this@MainActivity).apply {
                            text = "Display over other apps"
                            setTextColor(inkPrimary)
                            textSize = 14.5f
                        })
                        addView(TextView(this@MainActivity).apply {
                            text = "Required for ball, edge strips & popup"
                            setTextColor(inkSecondary)
                            textSize = 12f
                        })
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    addView(makeButton(
                        label = if (canDraw) "Granted ✓" else "Grant",
                        textColor = if (canDraw) mint else onAccentColor,
                        fill = if (canDraw) surfaceElevated else accentColor,
                        stroke = if (canDraw) Color.parseColor("#224234") else accentColor
                    ) {
                        if (!canDraw) {
                            startActivity(
                                Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:$packageName")
                                )
                            )
                        }
                    }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(38f)))
                })

                addView(rowDivider(dp(12f)))

                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(TextView(this@MainActivity).apply {
                            text = "Screen Lock (optional)"
                            setTextColor(inkPrimary)
                            textSize = 14.5f
                        })
                        addView(TextView(this@MainActivity).apply {
                            text = "Minimal force-lock Device Admin only"
                            setTextColor(inkSecondary)
                            textSize = 12f
                        })
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    addView(makeButton(
                        label = if (lockReady) "Ready ✓" else "Enable",
                        textColor = if (lockReady) mint else inkPrimary,
                        fill = surfaceElevated,
                        stroke = if (lockReady) Color.parseColor("#224234") else Color.parseColor("#2A2E38")
                    ) {
                        if (!lockReady) {
                            startActivity(LockAdminReceiver.createEnableIntent(this@MainActivity))
                        }
                    }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(38f)))
                })
            }
            rootContainer.addView(permCard, cardGap(dp(20f)))

            rootContainer.addView(makeButton(
                label = "Continue  →",
                textColor = onAccentColor,
                fill = accentColor,
                stroke = accentColor
            ) {
                onboardingStep = 1
                render()
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48f)))
        } else {
            rootContainer.addView(TextView(this).apply {
                text = "Pick your\nstarter setup."
                setTextColor(inkPrimary)
                textSize = 30f
                letterSpacing = -0.025f
                setLineSpacing(dp(2f).toFloat(), 1f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setPadding(dp(2f), 0, dp(2f), dp(10f))
            })
            rootContainer.addView(TextView(this).apply {
                text = "You can customize every gesture, slider, and color anytime."
                setTextColor(inkSecondary)
                textSize = 13.5f
                setPadding(dp(2f), 0, dp(2f), dp(22f))
            })

            StarterPreset.entries.forEach { preset ->
                val pCard = makeCard().apply {
                    attachPressScale(this, 0.98f)
                    setOnClickListener {
                        prefs.applyPreset(preset)
                        prefs.onboardingDone = true
                        ensureServiceState()
                        Toast.makeText(this@MainActivity, "${preset.title} preset applied", Toast.LENGTH_SHORT).show()
                        render()
                    }
                    addView(TextView(this@MainActivity).apply {
                        text = preset.title
                        setTextColor(inkPrimary)
                        textSize = 17f
                        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    })
                    addView(TextView(this@MainActivity).apply {
                        text = preset.summary
                        setTextColor(inkSecondary)
                        textSize = 12.5f
                        setPadding(0, dp(4f), 0, 0)
                    })
                }
                rootContainer.addView(pCard, cardGap(dp(12f)))
            }

            rootContainer.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(makeButton("← Back", inkSecondary, cardFill, cardBorder) {
                    onboardingStep = 0
                    render()
                }, LinearLayout.LayoutParams(0, dp(44f), 1f).apply { marginEnd = dp(8f) })
                addView(makeButton("Skip setup", inkPrimary, surfaceElevated, cardBorder) {
                    prefs.onboardingDone = true
                    ensureServiceState()
                    render()
                }, LinearLayout.LayoutParams(0, dp(44f), 1f))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8f)
            })
        }
    }

    private fun addHeader() {
        rootContainer.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2f), 0, dp(2f), dp(18f))

            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(this@MainActivity).apply {
                    text = "BACKUPKEYS"
                    setTextColor(inkMuted)
                    textSize = 10.5f
                    letterSpacing = 0.22f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                })
                addView(TextView(this@MainActivity).apply {
                    text = "Controls"
                    setTextColor(inkPrimary)
                    textSize = 30f
                    letterSpacing = -0.025f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                })
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

            // Minimal version pill
            addView(TextView(this@MainActivity).apply {
                text = "v2.4.0"
                setTextColor(inkSecondary)
                textSize = 11f
                letterSpacing = 0.06f
                fontFeatureSettings = "tnum"
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                background = pillDrawable(surfaceElevated, cardBorder, 99f)
                setPadding(dp(11f), dp(5f), dp(11f), dp(5f))
            })
        })
    }

    private fun addHeroCard() {
        val canDraw = Settings.canDrawOverlays(this)
        val lockReady = LockAdminReceiver.isActive(this)
        val running = BackupKeysService.isRunning
        val isLive = canDraw && running

        val card = makeCard(strokeColor = if (isLive) Color.parseColor("#244234") else cardBorder).apply {
            // Top eyebrow status pill
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                val dot = View(this@MainActivity).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(if (isLive) mint else amber)
                    }
                }
                addView(dot, LinearLayout.LayoutParams(dp(7f), dp(7f)).apply { marginEnd = dp(8f) })
                addView(TextView(this@MainActivity).apply {
                    text = when {
                        !canDraw -> "PERMISSION REQUIRED"
                        running -> "ACTIVE  ·  ZERO IDLE POLLING"
                        else -> "PAUSED"
                    }
                    setTextColor(if (isLive) mint else amber)
                    textSize = 10.5f
                    letterSpacing = 0.14f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                })
            }, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10f) })

            // Bold headline
            addView(TextView(this@MainActivity).apply {
                text = when {
                    !canDraw -> "Allow display\nover other apps"
                    running -> "Always ready,\nbattery quiet."
                    else -> "Overlay service\nis stopped"
                }
                setTextColor(inkPrimary)
                textSize = 22f
                letterSpacing = -0.02f
                setLineSpacing(dp(2f).toFloat(), 1f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            })

            addView(TextView(this@MainActivity).apply {
                text = "Pure OLED black · No Accessibility · No internet permission"
                setTextColor(inkSecondary)
                textSize = 12f
                setPadding(0, dp(6f), 0, dp(16f))
            })

            // CRED-style crisp monochrome primary CTA + Lock Admin secondary pill
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(makeButton(
                    label = when {
                        !canDraw -> "Grant overlay"
                        running -> "Stop service"
                        else -> "Start service"
                    },
                    textColor = if (!canDraw || !running) onAccentColor else inkPrimary,
                    fill = if (!canDraw || !running) accentColor else surfaceElevated,
                    stroke = if (!canDraw || !running) accentColor else Color.parseColor("#2A2E38")
                ) {
                    when {
                        !canDraw -> startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:$packageName")
                            )
                        )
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
                }, LinearLayout.LayoutParams(0, dp(46f), 1.15f).apply { marginEnd = dp(8f) })

                addView(makeButton(
                    label = if (lockReady) "Lock ready ✓" else "Enable lock",
                    textColor = if (lockReady) mint else inkPrimary,
                    fill = surfaceElevated,
                    stroke = if (lockReady) Color.parseColor("#224234") else Color.parseColor("#2A2E38")
                ) {
                    if (lockReady) {
                        AlertDialog.Builder(this@MainActivity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                            .setTitle("Screen Lock active")
                            .setMessage("Uses only the minimal force-lock Device Admin policy. Disable it here anytime before uninstalling.")
                            .setPositiveButton("Disable") { _, _ ->
                                LockAdminReceiver.disable(this@MainActivity)
                                rootContainer.postDelayed({ render() }, 200L)
                            }
                            .setNegativeButton("Keep", null)
                            .show()
                    } else {
                        startActivity(LockAdminReceiver.createEnableIntent(this@MainActivity))
                    }
                }, LinearLayout.LayoutParams(0, dp(46f), 1f))
            })
        }
        rootContainer.addView(card, cardGap(dp(10f)))
    }

    private fun addQuickActionsStrip() {
        rootContainer.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(makeButton(
                label = "Volume Bar",
                textColor = inkPrimary,
                fill = cardFill,
                stroke = cardBorder
            ) {
                ActionExecutor.run(this@MainActivity, BackupAction.VOLUME_BAR, haptic = true)
            }, LinearLayout.LayoutParams(0, dp(44f), 1f).apply { marginEnd = dp(8f) })

            addView(makeButton(
                label = "Glassy Popup",
                textColor = inkPrimary,
                fill = cardFill,
                stroke = cardBorder
            ) {
                ActionExecutor.run(
                    this@MainActivity,
                    BackupAction.GLASSY_POPUP,
                    openSettingsIfUnavailable = true,
                    haptic = true
                )
            }, LinearLayout.LayoutParams(0, dp(44f), 1f).apply { marginEnd = dp(8f) })

            addView(makeButton(
                label = "Gesture Tour",
                textColor = ice,
                fill = cardFill,
                stroke = cardBorder
            ) {
                GestureTourDialog.show(this@MainActivity, prefs, startStep = 0)
            }, LinearLayout.LayoutParams(0, dp(44f), 1f))
        }, cardGap(dp(18f)))

        addSectionLabel("APPEARANCE & PRESETS")
    }

    private fun addAppearanceAndPresetsCard() {
        val card = makeCard().apply {
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(TextView(this@MainActivity).apply {
                    text = "Accent"
                    setTextColor(inkPrimary)
                    textSize = 14f
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

                AccentTheme.entries.forEach { theme ->
                    val selected = prefs.accentTheme == theme
                    val swatch = FrameLayout(this@MainActivity).apply {
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(theme.accentColor)
                            setStroke(
                                dp(if (selected) 2.5f else 1f),
                                if (selected) Color.parseColor("#2EE59D") else Color.parseColor("#333844")
                            )
                        }
                        contentDescription = theme.label
                        attachPressScale(this, 0.90f)
                        setOnClickListener {
                            prefs.accentTheme = theme
                            BackupKeysService.instance?.applyConfig()
                            render()
                        }
                    }
                    addView(swatch, LinearLayout.LayoutParams(dp(26f), dp(26f)).apply {
                        marginStart = dp(10f)
                    })
                }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(12f)
            })

            addView(rowDivider(dp(4f)))
            addView(innerLabel("QUICK PRESETS"))
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                StarterPreset.entries.forEachIndexed { idx, preset ->
                    addView(makeButton(
                        label = preset.title,
                        textColor = inkPrimary,
                        fill = surfaceElevated,
                        stroke = Color.parseColor("#262A34")
                    ) {
                        prefs.applyPreset(preset)
                        BackupKeysService.instance?.applyConfig()
                        Toast.makeText(this@MainActivity, "${preset.title} applied", Toast.LENGTH_SHORT).show()
                        render()
                    }, LinearLayout.LayoutParams(0, dp(38f), 1f).apply {
                        if (idx < StarterPreset.entries.lastIndex) marginEnd = dp(6f)
                    })
                }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(6f)
            })
        }
        rootContainer.addView(card, cardGap(dp(12f)))
        addSectionLabel("GESTURES & SURFACES")
    }

    private fun addReliabilityCard() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val unrestricted = pm.isIgnoringBatteryOptimizations(packageName)

        val card = makeCard().apply {
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(2f), 0, dp(4f))

                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(TextView(this@MainActivity).apply {
                        text = if (unrestricted) "Battery unrestricted" else "Battery optimization ON"
                        setTextColor(inkPrimary)
                        textSize = 14f
                    })
                    addView(TextView(this@MainActivity).apply {
                        text = if (unrestricted) {
                            "Protected against aggressive OEM background kills"
                        } else {
                            "Set to Unrestricted so overlays stay alive reliably"
                        }
                        setTextColor(inkSecondary)
                        textSize = 11.5f
                        setPadding(0, dp(1f), 0, 0)
                    })
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(10f)
                })

                addView(makeButton(
                    label = if (unrestricted) "OK ✓" else "Fix",
                    textColor = if (unrestricted) mint else Color.BLACK,
                    fill = if (unrestricted) surfaceElevated else amber,
                    stroke = if (unrestricted) Color.parseColor("#224234") else amber
                ) {
                    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.parse("package:$packageName")
                    }
                    startActivity(intent)
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36f)))
            })

            addView(rowDivider(dp(8f)))

            addView(switchRow(
                title = "Start on boot",
                subtitle = "Restores overlays automatically after a phone restart",
                checked = prefs.startOnBoot
            ) { prefs.startOnBoot = it })

            addView(rowDivider(dp(6f)))

            addView(switchRow(
                title = "Haptic feedback",
                subtitle = "Subtle vibration tick when a gesture fires",
                checked = prefs.hapticsEnabled
            ) { prefs.hapticsEnabled = it })

            addView(rowDivider(dp(6f)))

            addView(switchRow(
                title = "Lite / Low-end mode",
                subtitle = "Disables live blur & UI animations for maximum smoothness",
                checked = prefs.lowEndMode
            ) {
                prefs.lowEndMode = it
                render()
            })
        }
        rootContainer.addView(card, cardGap(dp(16f)))
    }

    private fun addBallSection() {
        val body = addAccordionCard(
            key = "ball",
            title = "Assistive Ball",
            subtitle = "${prefs.ballStyle.label} · ${prefs.ballTuckMode.label}",
            badge = if (prefs.ballEnabled) "ON" else "OFF",
            badgeColor = if (prefs.ballEnabled) mint else inkMuted
        ) ?: return

        body.addView(switchRow(
            title = "Enable Assistive Ball",
            subtitle = "Unregistered from memory when turned off",
            checked = prefs.ballEnabled
        ) { prefs.ballEnabled = it; render() })

        body.addView(buildBallPreviewCard())
        body.addView(makeButton("Practice Ball gestures  →", inkPrimary, surfaceElevated, cardBorder) {
            GestureTourDialog.show(this, prefs, startStep = 0)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38f)).apply {
            topMargin = dp(4f)
            bottomMargin = dp(6f)
        })
        body.addView(rowDivider())
        body.addView(pickerRow("Style", prefs.ballStyle.label) {
            showChoiceDialog("Ball Style", BallStyle.entries.map { it.label }) {
                prefs.ballStyle = BallStyle.entries[it]; render()
            }
        })
        body.addView(pickerRow("Size", "${prefs.ballSize.label} (${prefs.ballSize.sizeDp.toInt()} dp)") {
            showChoiceDialog("Ball Size", BallSize.entries.map { "${it.label} (${it.sizeDp.toInt()} dp)" }) {
                prefs.ballSize = BallSize.entries[it]; render()
            }
        })
        body.addView(sliderRow(
            title = "Active opacity",
            min = 10,
            max = 100,
            value = prefs.ballActiveAlpha,
            format = { "$it%" },
            onDrag = { v ->
                previewBallIdle = false
                ballPreviewVisual?.alpha = v / 100f
            },
            onChange = { prefs.ballActiveAlpha = it }
        ))
        body.addView(sliderRow(
            title = "Idle opacity",
            min = 0,
            max = 100,
            value = prefs.ballIdleAlpha,
            format = { if (it == 0) "0% invisible" else "$it%" },
            onDrag = { v ->
                previewBallIdle = true
                ballPreviewVisual?.alpha = v / 100f
            },
            onChange = { prefs.ballIdleAlpha = it }
        ))
        body.addView(pickerRow("Idle timeout", formatTimeout(prefs.ballIdleTimeoutMs)) {
            val opts = listOf(2000L, 3000L, 5000L, 10000L, 30000L, 0L)
            showChoiceDialog("Idle Timeout", opts.map(::formatTimeout)) {
                prefs.ballIdleTimeoutMs = opts[it]; render()
            }
        })
        body.addView(pickerRow("Auto-tuck when idle", prefs.ballTuckMode.label) {
            showChoiceDialog("Auto-tuck Behavior", TuckMode.entries.map { it.label }) {
                prefs.ballTuckMode = TuckMode.entries[it]; render()
            }
        })

        body.addView(rowDivider())
        body.addView(switchRow(
            title = "Lock position",
            subtitle = if (prefs.ballLocked) "Swipe Up / Down / Inward fires actions" else "Drag to reposition · quick inward flick works",
            checked = prefs.ballLocked
        ) { prefs.ballLocked = it; render() })
        body.addView(switchRow(
            title = "Hide in landscape",
            subtitle = "Clears videos & full-screen games",
            checked = prefs.hideInLandscape
        ) { prefs.hideInLandscape = it })

        body.addView(innerLabel("BALL ACTIONS"))
        body.addView(actionRow("Single tap", prefs.ballTapAction) { prefs.ballTapAction = it; render() })
        body.addView(actionRow("Double tap", prefs.ballDoubleTapAction) { prefs.ballDoubleTapAction = it; render() })
        body.addView(actionRow("Long press", prefs.ballLongPressAction) { prefs.ballLongPressAction = it; render() })
        body.addView(actionRow("Swipe inward", prefs.ballSwipeInAction) { prefs.ballSwipeInAction = it; render() })
        body.addView(actionRow("Swipe up (locked)", prefs.ballSwipeUpAction) { prefs.ballSwipeUpAction = it; render() })
        body.addView(actionRow("Swipe down (locked)", prefs.ballSwipeDownAction) { prefs.ballSwipeDownAction = it; render() })
    }

    private fun addEdgeSection() {
        val body = addAccordionCard(
            key = "edge",
            title = "Edge Swipe Strips",
            subtitle = "${prefs.edgeSide.label} · ${if (prefs.edgeSlideVolume) "Slide volume ON" else "Swipe only"}",
            badge = if (prefs.edgeEnabled) "ON" else "OFF",
            badgeColor = if (prefs.edgeEnabled) mint else inkMuted
        ) ?: return

        body.addView(switchRow(
            title = "Enable Edge Strips",
            subtitle = "Zero idle CPU · Pure passive edge handles",
            checked = prefs.edgeEnabled
        ) { prefs.edgeEnabled = it; render() })
        body.addView(makeButton("Practice Edge swipe  →", inkPrimary, surfaceElevated, cardBorder) {
            GestureTourDialog.show(this, prefs, startStep = 1)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38f)).apply {
            topMargin = dp(4f)
            bottomMargin = dp(6f)
        })

        body.addView(rowDivider())
        body.addView(pickerRow("Active edge(s)", prefs.edgeSide.label) {
            showChoiceDialog("Active Edge(s)", EdgeSide.entries.map { it.label }) {
                prefs.edgeSide = EdgeSide.entries[it]; render()
            }
        })
        body.addView(sliderRow("Vertical start", 5, 75, prefs.edgeTopPercent, { "$it%" }) {
            prefs.edgeTopPercent = it
            BackupKeysService.instance?.flashEdgePreview()
        })
        body.addView(sliderRow("Strip height", 10, 75, prefs.edgeHeightPercent, { "$it%" }) {
            prefs.edgeHeightPercent = it
            BackupKeysService.instance?.flashEdgePreview()
        })
        body.addView(sliderRow("Strip width", 10, 38, prefs.edgeWidthDp, { "$it dp" }) {
            prefs.edgeWidthDp = it
            BackupKeysService.instance?.flashEdgePreview()
        })
        body.addView(sliderRow("Edge tint", 0, 60, prefs.edgeTintAlpha, { if (it == 0) "0% hidden" else "$it%" }) {
            prefs.edgeTintAlpha = it
        })
        body.addView(switchRow(
            title = "Avoid system Back gesture",
            subtitle = "Excludes strip area from Android 10+ edge Back swipe (up to 200 dp)",
            checked = prefs.edgeExcludeBackGesture
        ) { prefs.edgeExcludeBackGesture = it })
        body.addView(switchRow(
            title = "Continuous slide volume",
            subtitle = "Drag up/down along the strip smoothly",
            checked = prefs.edgeSlideVolume
        ) { prefs.edgeSlideVolume = it })

        body.addView(innerLabel("EDGE ACTIONS"))
        body.addView(actionRow("Swipe inward", prefs.edgeSwipeInAction) { prefs.edgeSwipeInAction = it; render() })
        body.addView(actionRow("Double tap", prefs.edgeDoubleTapAction) { prefs.edgeDoubleTapAction = it; render() })
        body.addView(actionRow("Long press", prefs.edgeLongPressAction) { prefs.edgeLongPressAction = it; render() })
    }

    private fun addPopupSection() {
        val body = addAccordionCard(
            key = "popup",
            title = "Glassy Popup",
            subtitle = "Live volume meter · ${if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) "Real blur (API 31+)" else "OLED frost"}",
            badge = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) "BLUR" else "FROST",
            badgeColor = ice
        ) ?: return

        body.addView(switchRow(
            title = "Live background blur",
            subtitle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                "Android 12+ cross-window blur behind popup"
            } else {
                "Uses OLED frosted fallback on this Android version"
            },
            checked = prefs.popupBlurEnabled
        ) { prefs.popupBlurEnabled = it })
        body.addView(pickerRow("Auto-dismiss", formatTimeout(prefs.popupAutoDismissMs)) {
            val opts = listOf(3000L, 5000L, 8000L, 12000L, 0L)
            showChoiceDialog("Auto-dismiss", opts.map(::formatTimeout)) {
                prefs.popupAutoDismissMs = opts[it]; render()
            }
        })
    }

    private fun addSensorsSection() {
        val activeCount = listOf(
            prefs.shakeEnabled,
            prefs.proxEnabled,
            prefs.flipEnabled,
            prefs.backTapEnabled
        ).count { it }

        val body = addAccordionCard(
            key = "sensors",
            title = "Sensor Gestures",
            subtitle = "V2 3D shake filter · Auto-pauses when screen off",
            badge = if (activeCount > 0) "$activeCount ON" else "OFF",
            badgeColor = if (activeCount > 0) amber else inkMuted
        ) ?: return

        // SHAKE (V2 Rebuilt!)
        body.addView(innerLabel("SHAKE · V2 ENGINE"))
        body.addView(switchRow(
            title = "Enable Shake",
            subtitle = "3D gravity filter + Schmitt trigger (~16 Hz, screen-on only)",
            checked = prefs.shakeEnabled
        ) { prefs.shakeEnabled = it; render() })

        if (prefs.shakeEnabled) {
            body.addView(buildShakeMeterCard())
            body.addView(makeButton("Calibrate Shake  →", onAccentColor, accentColor, accentColor) {
                CalibrationDialog.showShake(this, prefs) { render() }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40f)).apply {
                bottomMargin = dp(8f)
            })
            body.addView(pickerRow("Detection mode", prefs.shakeMode.label) {
                showChoiceDialog("Shake Mode", ShakeMode.entries.map { it.label }) {
                    prefs.shakeMode = ShakeMode.entries[it]; render()
                }
            })
            body.addView(sliderRow("Sensitivity", 1, 10, prefs.shakeSensitivity, { "$it / 10" }) {
                prefs.shakeSensitivity = it
            })
            body.addView(cooldownRow("Cooldown", prefs.shakeCooldownMs) {
                prefs.shakeCooldownMs = it; render()
            })
            body.addView(actionRow("Action", prefs.shakeAction) { prefs.shakeAction = it; render() })
        }

        body.addView(rowDivider())
        body.addView(innerLabel("PROXIMITY WAVE"))
        body.addView(switchRow(
            title = "Enable Proximity Wave",
            subtitle = "Wave near earpiece · Disabled during phone calls",
            checked = prefs.proxEnabled
        ) { prefs.proxEnabled = it; render() })
        if (prefs.proxEnabled) {
            body.addView(makeButton("Test Proximity sensor  →", inkPrimary, surfaceElevated, cardBorder) {
                GestureTourDialog.show(this, prefs, startStep = 2)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38f)).apply {
                bottomMargin = dp(6f)
            })
            body.addView(cooldownRow("Cooldown", prefs.proxCooldownMs) { prefs.proxCooldownMs = it; render() })
            body.addView(actionRow("Action", prefs.proxAction) { prefs.proxAction = it; render() })
        }

        body.addView(rowDivider())
        body.addView(innerLabel("FLIP FACE-DOWN"))
        body.addView(switchRow(
            title = "Enable Flip Face-Down",
            subtitle = "Face-up → face-down flip triggers action",
            checked = prefs.flipEnabled
        ) { prefs.flipEnabled = it; render() })
        if (prefs.flipEnabled) {
            body.addView(makeButton("Test Flip orientation  →", inkPrimary, surfaceElevated, cardBorder) {
                GestureTourDialog.show(this, prefs, startStep = 3)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38f)).apply {
                bottomMargin = dp(6f)
            })
            body.addView(cooldownRow("Cooldown", prefs.flipCooldownMs) { prefs.flipCooldownMs = it; render() })
            body.addView(actionRow("Action", prefs.flipAction) { prefs.flipAction = it; render() })
        }

        body.addView(rowDivider())
        body.addView(innerLabel("BACK TAP · V2.4 PRECISION ENGINE"))
        body.addView(switchRow(
            title = "Enable Back Tap",
            subtitle = "50 Hz + optional gyro veto + Z-dominance (screen-on only)",
            checked = prefs.backTapEnabled
        ) { prefs.backTapEnabled = it; render() })
        if (prefs.backTapEnabled) {
            body.addView(makeButton("Calibrate & Test Back Tap  →", onAccentColor, accentColor, accentColor) {
                CalibrationDialog.showBackTap(this, prefs) { render() }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42f)).apply {
                topMargin = dp(4f)
                bottomMargin = dp(8f)
            })
            body.addView(pickerRow("Tap count", prefs.backTapCount.label) {
                showChoiceDialog("Tap Count", BackTapCount.entries.map { it.label }) {
                    prefs.backTapCount = BackTapCount.entries[it]; render()
                }
            })
            body.addView(pickerRow("Strictness", prefs.backTapStrictness.label) {
                showChoiceDialog("Strictness", BackTapStrictness.entries.map { it.label }) {
                    prefs.backTapStrictness = BackTapStrictness.entries[it]; render()
                }
            })
            val customThr = prefs.backTapCustomThreshold
            val thrLabel = if (customThr > 0.5f) {
                val t10 = (customThr * 10f).toInt()
                "Calibrated (${t10 / 10}.${t10 % 10} m/s²)"
            } else {
                "${prefs.backTapSensitivity} / 10"
            }
            body.addView(sliderRow("Sensitivity ($thrLabel)", 1, 10, prefs.backTapSensitivity, { "$it / 10" }) {
                prefs.backTapCustomThreshold = 0f
                prefs.backTapSensitivity = it
            })
            body.addView(cooldownRow("Cooldown", prefs.backTapCooldownMs) { prefs.backTapCooldownMs = it; render() })
            body.addView(actionRow("Action", prefs.backTapAction) { prefs.backTapAction = it; render() })
        }
    }

    private fun buildShakeMeterCard(): LinearLayout {
        val readout = TextView(this).apply {
            text = "Shake your phone to calibrate"
            setTextColor(inkSecondary)
            textSize = 11.5f
            fontFeatureSettings = "tnum"
        }
        meterReadout = readout

        val track = FrameLayout(this).apply {
            background = pillDrawable(Color.parseColor("#14171D"), Color.parseColor("#232732"), 99f)
        }
        val fill = View(this).apply {
            background = pillDrawable(inkPrimary, inkPrimary, 99f)
            pivotX = 0f
            scaleX = 0f
        }
        val marker = View(this).apply {
            setBackgroundColor(amber)
        }
        track.addView(fill, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))
        track.addView(marker, FrameLayout.LayoutParams(dp(2f), FrameLayout.LayoutParams.MATCH_PARENT))
        meterTrack = track
        meterFill = fill
        meterMarker = marker

        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = pillDrawable(Color.parseColor("#07080A"), Color.parseColor("#1B1F27"), 14f)
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(TextView(this@MainActivity).apply {
                    text = "LIVE SHAKE METER"
                    setTextColor(inkMuted)
                    textSize = 9.5f
                    letterSpacing = 0.14f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(TextView(this@MainActivity).apply {
                    text = "GOLD = THRESHOLD"
                    setTextColor(amber)
                    textSize = 9f
                    letterSpacing = 0.08f
                })
            }, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8f) })

            addView(track, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(8f)
            ).apply { bottomMargin = dp(6f) })
            addView(readout)
        }.also {
            it.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(4f)
                bottomMargin = dp(8f)
            }
        }
    }

    private fun addTilesAndWidgetsSection() {
        addSectionLabel("ZERO-OVERHEAD EXTRAS")
        val body = addAccordionCard(
            key = "extras",
            title = "Tiles, Shortcuts & Widgets",
            subtitle = "0% background battery · Works without overlays",
            badge = "0%",
            badgeColor = mint
        ) ?: return

        body.addView(TextView(this).apply {
            text = "Quick Settings Tiles  ·  Notification shade → Edit → drag BackupKeys (Pause/Resume), Volume Bar, or Lock Screen.\n\n" +
                "App Shortcuts  ·  Long-press BackupKeys icon for instant Volume, Popup, or Lock."
            setTextColor(inkSecondary)
            textSize = 12.5f
            setLineSpacing(dp(2f).toFloat(), 1f)
            setPadding(0, dp(2f), 0, dp(14f))
        })

        body.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(makeButton("Pin Volume", onAccentColor, accentColor, accentColor) {
                pinWidget(VolumeWidgetProvider::class.java)
            }, LinearLayout.LayoutParams(0, dp(42f), 1f).apply { marginEnd = dp(8f) })
            addView(makeButton("Pin Lock", inkPrimary, surfaceElevated, Color.parseColor("#2A2E38")) {
                pinWidget(LockWidgetProvider::class.java)
            }, LinearLayout.LayoutParams(0, dp(42f), 1f))
        })
    }

    private fun addFooter() {
        // Export / Import JSON backup (zero storage permission via SAF)
        rootContainer.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(makeButton("Export JSON", inkPrimary, cardFill, cardBorder) {
                val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "application/json"
                    putExtra(Intent.EXTRA_TITLE, "backupkeys-settings.json")
                }
                startActivityForResult(intent, REQ_EXPORT)
            }, LinearLayout.LayoutParams(0, dp(42f), 1f).apply { marginEnd = dp(8f) })
            addView(makeButton("Import JSON", inkPrimary, cardFill, cardBorder) {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                    putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/json", "text/plain"))
                }
                startActivityForResult(intent, REQ_IMPORT)
            }, LinearLayout.LayoutParams(0, dp(42f), 1f))
        }, cardGap(dp(10f)))

        rootContainer.addView(makeButton(
            label = "Reset all defaults",
            textColor = coral,
            fill = cardFill,
            stroke = Color.parseColor("#2D1A1B")
        ) {
            AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Reset defaults?")
                .setMessage("All gestures, opacities, and sensor settings will be restored.")
                .setPositiveButton("Reset") { _, _ ->
                    prefs.resetDefaults()
                    render()
                    Toast.makeText(this, "Defaults restored", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44f)))

        rootContainer.addView(TextView(this).apply {
            text = "Replay setup guide"
            gravity = Gravity.CENTER
            setTextColor(inkSecondary)
            textSize = 12f
            setPadding(0, dp(14f), 0, dp(2f))
            setOnClickListener {
                onboardingStep = 0
                prefs.onboardingDone = false
                render()
            }
        })

        rootContainer.addView(TextView(this).apply {
            text = "BackupKeys v2.4.0  ·  by KUSHAL"
            gravity = Gravity.CENTER
            setTextColor(inkMuted)
            textSize = 11f
            letterSpacing = 0.08f
            setPadding(0, dp(18f), 0, 0)
        })
    }

    private fun addSectionLabel(text: String) {
        rootContainer.addView(TextView(this).apply {
            this.text = text
            setTextColor(inkMuted)
            textSize = 10.5f
            letterSpacing = 0.16f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(dp(4f), dp(4f), dp(4f), dp(10f))
        })
    }

    private fun addAccordionCard(
        key: String,
        title: String,
        subtitle: String,
        badge: String,
        badgeColor: Int
    ): LinearLayout? {
        val isExpanded = key in expandedSections
        val card = makeCard()

        card.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2f), 0, dp(2f))
            attachPressScale(this, 0.985f)
            setOnClickListener {
                if (isExpanded) expandedSections.remove(key) else expandedSections.add(key)
                render()
            }

            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(this@MainActivity).apply {
                    text = title
                    setTextColor(inkPrimary)
                    textSize = 16f
                    letterSpacing = -0.015f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                })
                addView(TextView(this@MainActivity).apply {
                    text = subtitle
                    setTextColor(inkSecondary)
                    textSize = 12f
                    setPadding(0, dp(2f), 0, 0)
                })
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(10f)
            })

            addView(TextView(this@MainActivity).apply {
                text = badge
                setTextColor(badgeColor)
                textSize = 10f
                letterSpacing = 0.10f
                fontFeatureSettings = "tnum"
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                background = pillDrawable(
                    Color.argb(26, Color.red(badgeColor), Color.green(badgeColor), Color.blue(badgeColor)),
                    Color.argb(56, Color.red(badgeColor), Color.green(badgeColor), Color.blue(badgeColor)),
                    99f
                )
                setPadding(dp(9f), dp(3f), dp(9f), dp(3f))
            }, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(8f) })

            addView(TextView(this@MainActivity).apply {
                text = if (isExpanded) "−" else "+"
                setTextColor(inkSecondary)
                textSize = 17f
            })
        })

        var body: LinearLayout? = null
        if (isExpanded) {
            card.addView(rowDivider(dp(12f)))
            body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            card.addView(body)
        }

        rootContainer.addView(card, cardGap(dp(10f)))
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
            thumbTintList = ColorStateList.valueOf(if (checked) onAccentColor else Color.parseColor("#6E7380"))
            trackTintList = ColorStateList.valueOf(if (checked) accentColor else Color.parseColor("#232732"))
            setOnCheckedChangeListener { _, isChecked ->
                thumbTintList = ColorStateList.valueOf(if (isChecked) onAccentColor else Color.parseColor("#6E7380"))
                trackTintList = ColorStateList.valueOf(if (isChecked) accentColor else Color.parseColor("#232732"))
                onChange(isChecked)
            }
        }
        setOnClickListener { sw.toggle() }

        addView(LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(this@MainActivity).apply {
                text = title
                setTextColor(inkPrimary)
                textSize = 14f
            })
            if (subtitle != null) {
                addView(TextView(this@MainActivity).apply {
                    text = subtitle
                    setTextColor(inkSecondary)
                    textSize = 11.5f
                    setPadding(0, dp(1f), 0, 0)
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
        onDrag: ((Int) -> Unit)? = null,
        onChange: (Int) -> Unit
    ): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(9f), 0, dp(6f))

        val valTv = TextView(this@MainActivity).apply {
            text = format(value)
            setTextColor(inkPrimary)
            textSize = 12.5f
            fontFeatureSettings = "tnum"
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }

        addView(LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(TextView(this@MainActivity).apply {
                text = title
                setTextColor(inkSecondary)
                textSize = 13f
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(valTv)
        })

        // Commit SharedPreferences on release to avoid rebuilding WindowManager overlays on every drag pixel.
        addView(SeekBar(this@MainActivity).apply {
            this.max = max - min
            progress = (value - min).coerceIn(0, max - min)
            progressTintList = ColorStateList.valueOf(accentColor)
            progressBackgroundTintList = ColorStateList.valueOf(Color.parseColor("#232732"))
            thumbTintList = ColorStateList.valueOf(accentColor)
            setPadding(0, dp(8f), 0, dp(2f))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    val actual = min + p
                    valTv.text = format(actual)
                    if (fromUser) onDrag?.invoke(actual)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) = Unit
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    sb?.let { onChange(min + it.progress) }
                }
            })
        })
    }

    private fun pickerRow(title: String, value: String, onClick: () -> Unit): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10f), 0, dp(10f))
            attachPressScale(this, 0.985f)
            setOnClickListener { onClick() }
            addView(TextView(this@MainActivity).apply {
                text = title
                setTextColor(inkPrimary)
                textSize = 13.5f
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(TextView(this@MainActivity).apply {
                text = "$value  ›"
                setTextColor(inkSecondary)
                textSize = 13f
            })
        }

    private fun actionRow(title: String, current: BackupAction, onSelect: (BackupAction) -> Unit) =
        pickerRow(title, current.label) {
            val actions = BackupAction.entries
            showChoiceDialog(title, actions.map { it.label }) { onSelect(actions[it]) }
        }

    private fun cooldownRow(title: String, currentMs: Long, onSelect: (Long) -> Unit) =
        pickerRow(title, formatTimeout(currentMs)) {
            val opts = listOf(800L, 1200L, 1500L, 2000L, 3000L)
            showChoiceDialog(title, opts.map(::formatTimeout)) { onSelect(opts[it]) }
        }

    private fun showChoiceDialog(title: String, items: List<String>, onPicked: (Int) -> Unit) {
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(title)
            .setItems(items.toTypedArray()) { _, which -> onPicked(which) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun innerLabel(label: String): TextView = TextView(this).apply {
        text = label
        setTextColor(inkMuted)
        textSize = 10f
        letterSpacing = 0.14f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setPadding(0, dp(12f), 0, dp(2f))
    }

    private fun makeCard(strokeColor: Int = cardBorder): LinearLayout =
        UiTheme.makeCard(this, strokeColor)

    private fun makeButton(
        label: String,
        textColor: Int,
        fill: Int,
        stroke: Int,
        onClick: () -> Unit
    ): TextView = UiTheme.makeButton(this, label, textColor, fill, stroke, reduceEffects, onClick)

    private fun attachPressScale(view: View, scale: Float) {
        if (!reduceEffects) UiTheme.attachPressScale(view, scale)
    }

    private fun pillDrawable(fill: Int, stroke: Int, radiusDp: Float): GradientDrawable =
        UiTheme.pillDrawable(this, fill, stroke, radiusDp)

    private fun rowDivider(vMargin: Int = dp(4f)): View =
        UiTheme.rowDivider(this, vMargin)

    private fun cardGap(bottomPx: Int): LinearLayout.LayoutParams =
        UiTheme.cardGap(bottomPx)

    private fun pinWidget(providerClass: Class<*>) {
        val mgr = AppWidgetManager.getInstance(this)
        if (mgr.isRequestPinAppWidgetSupported) {
            mgr.requestPinAppWidget(ComponentName(this, providerClass), null, null)
        } else {
            Toast.makeText(this, "Add BackupKeys widgets from your launcher's widget picker.", Toast.LENGTH_LONG).show()
        }
    }

    private fun buildBallPreviewCard(): LinearLayout {
        val style = prefs.ballStyle
        val sizeDp = prefs.ballSize.sizeDp * 0.78f
        val wPx = if (style == BallStyle.PILL) dp((sizeDp * 0.42f).coerceAtLeast(12f)) else dp(sizeDp)
        val hPx = if (style == BallStyle.PILL) dp(sizeDp * 1.4f) else dp(sizeDp)

        val strokeColor = Color.argb(185, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
        val previewView: View = when (style) {
            BallStyle.DOT -> View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.argb(215, 10, 11, 14))
                    setStroke(dp(1.5f), strokeColor)
                }
            }
            BallStyle.PILL -> View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dpF(99f)
                    setColor(Color.argb(215, 12, 13, 16))
                    setStroke(dp(1.5f), strokeColor)
                }
            }
            BallStyle.RING -> View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.argb(40, 0, 0, 0))
                    setStroke(dp(2.5f), Color.argb(225, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)))
                }
            }
            BallStyle.ICON -> FrameLayout(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.argb(220, 10, 11, 14))
                    setStroke(dp(1.5f), strokeColor)
                }
                addView(ImageView(this@MainActivity).apply {
                    setImageResource(R.drawable.ic_volume)
                    setColorFilter(accentColor)
                }, FrameLayout.LayoutParams(
                    (wPx * 0.46f).toInt(),
                    (hPx * 0.46f).toInt(),
                    Gravity.CENTER
                ))
            }
        }
        ballPreviewVisual = previewView

        val stage = FrameLayout(this).apply {
            background = pillDrawable(Color.parseColor("#07080A"), Color.parseColor("#1B1F27"), 14f)
            clipChildren = true
            addView(previewView, FrameLayout.LayoutParams(wPx, hPx, Gravity.END or Gravity.CENTER_VERTICAL).apply {
                marginEnd = dp(4f)
            })
        }
        updateBallPreview()

        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6f), 0, dp(6f))
            addView(stage, LinearLayout.LayoutParams(dp(116f), dp(58f)).apply { marginEnd = dp(12f) })
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(this@MainActivity).apply {
                    text = "LIVE PREVIEW"
                    setTextColor(inkMuted)
                    textSize = 9.5f
                    letterSpacing = 0.14f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                })
                addView(TextView(this@MainActivity).apply {
                    text = if (previewBallIdle) "Showing idle state" else "Showing active state"
                    setTextColor(inkSecondary)
                    textSize = 12f
                    setPadding(0, dp(2f), 0, dp(6f))
                })
                addView(makeButton(
                    label = if (previewBallIdle) "Show active" else "Preview idle",
                    textColor = inkPrimary,
                    fill = surfaceElevated,
                    stroke = Color.parseColor("#2A2E38")
                ) {
                    previewBallIdle = !previewBallIdle
                    render()
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32f)))
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    private fun updateBallPreview() {
        val v = ballPreviewVisual ?: return
        val alpha = if (previewBallIdle) prefs.ballIdleAlpha / 100f else prefs.ballActiveAlpha / 100f
        val tuckTx = if (!previewBallIdle) {
            0f
        } else {
            val w = v.layoutParams.width.toFloat()
            when (prefs.ballTuckMode) {
                TuckMode.NONE -> 0f
                TuckMode.PEEK -> w * 0.56f
                TuckMode.FULL -> w * 0.88f
            }
        }
        v.animate().alpha(alpha).translationX(tuckTx).setDuration(180L).start()
    }

    private fun formatTimeout(ms: Long): String = when {
        ms <= 0L -> "Never"
        ms % 1000L == 0L -> "${ms / 1000L}s"
        else -> "${ms / 1000.0}s"
    }

    private fun dp(value: Float): Int = DisplayUtils.dp(this, value)
    private fun dpF(value: Float): Float = DisplayUtils.dpF(this, value)

    companion object {
        private const val REQ_EXPORT = 401
        private const val REQ_IMPORT = 402
    }
}
