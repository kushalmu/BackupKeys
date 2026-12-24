package com.backupkeys.app

import android.Manifest
import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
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
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlin.math.sqrt

/**
 * BackupKeys v5 UI — calm, handcrafted 3-tab shell (Home / Gestures / Settings)
 * with focused drill-down gesture editors, custom slim toggles, hairline sliders,
 * bottom-sheet pickers, and two selectable themes:
 * - Quiet Luxury (CRED x Apple Settings, pure OLED #000000)
 * - Glossy Dreamy (static twilight aurora, frosted glass, pearl accents)
 */
class MainActivity : Activity() {

    private enum class Tab { HOME, GESTURES, SETTINGS }
    private enum class Editor { BALL, EDGE, SHAKE, BACK_TAP, PROX, FLIP, POPUP }

    private lateinit var prefs: Prefs
    private lateinit var rootShell: LinearLayout
    private lateinit var scrollView: ScrollView
    private lateinit var contentColumn: LinearLayout
    private lateinit var navBar: LinearLayout

    private var currentTab = Tab.HOME
    private var openEditor: Editor? = null
    private var onboardingStep = 0
    private var previewBallIdle = false
    private var ballPreviewVisual: View? = null

    private var reduceEffects = false
    private lateinit var p: ThemePalette

    // Live Shake meter (runs only while Shake editor is open & resumed)
    private var sensorManager: SensorManager? = null
    private var accelSensor: Sensor? = null
    private var meterRegistered = false
    private var meterInit = false
    private var mgx = 0f; private var mgy = 0f; private var mgz = 0f
    private var meterTrack: FrameLayout? = null
    private var meterFill: View? = null
    private var meterMarker: View? = null
    private var meterReadout: TextView? = null
    private var meterPeak = 0f
    private var meterPeakResetAt = 0L

    private val meterListener = object : SensorEventListener {
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        override fun onSensorChanged(event: SensorEvent) {
            val x = event.values[0]; val y = event.values[1]; val z = event.values[2]
            if (!meterInit) {
                mgx = x; mgy = y; mgz = z; meterInit = true; return
            }
            mgx = 0.80f * mgx + 0.20f * x
            mgy = 0.80f * mgy + 0.20f * y
            mgz = 0.80f * mgz + 0.20f * z
            val lx = x - mgx; val ly = y - mgy; val lz = z - mgz
            val mag = sqrt(lx * lx + ly * ly + lz * lz)
            val now = System.currentTimeMillis()
            if (mag >= meterPeak || now > meterPeakResetAt) {
                meterPeak = mag
                meterPeakResetAt = now + 900L
            }
            updateShakeMeter(mag)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        accelSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        rootShell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        scrollView = ScrollView(this).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
        }

        contentColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(14f), dp(20f), dp(28f))
        }
        scrollView.addView(contentColumn)

        navBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12f), dp(8f), dp(12f), dp(12f))
        }

        rootShell.addView(scrollView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        rootShell.addView(navBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(rootShell)

        rootShell.setOnApplyWindowInsetsListener { _, insets ->
            val top = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                insets.getInsets(WindowInsets.Type.systemBars()).top
            } else {
                @Suppress("DEPRECATION") insets.systemWindowInsetTop
            }
            val bottom = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                insets.getInsets(WindowInsets.Type.systemBars()).bottom
            } else {
                @Suppress("DEPRECATION") insets.systemWindowInsetBottom
            }
            contentColumn.setPadding(dp(20f), top + dp(14f), dp(20f), dp(26f))
            navBar.setPadding(dp(12f), dp(8f), dp(12f), bottom + dp(10f))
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

    @Deprecated("Legacy back handler for zero-dependency Activity")
    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (openEditor != null) {
            openEditor = null
            render()
        } else {
            super.onBackPressed()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data?.data == null) return
        val uri = data.data ?: return
        when (requestCode) {
            REQ_EXPORT -> try {
                contentResolver.openOutputStream(uri)?.use { it.write(prefs.exportJson().toByteArray(Charsets.UTF_8)) }
                toast("Settings exported")
            } catch (_: Throwable) { toast("Export failed") }
            REQ_IMPORT -> try {
                val raw = contentResolver.openInputStream(uri)?.use { it.bufferedReader(Charsets.UTF_8).readText() } ?: ""
                if (prefs.importJson(raw)) {
                    BackupKeysService.instance?.applyConfig()
                    toast("Settings imported")
                    render()
                } else toast("Invalid backup file")
            } catch (_: Throwable) { toast("Import failed") }
        }
    }

    private fun ensureServiceState() {
        if (prefs.serviceEnabled && Settings.canDrawOverlays(this) && !BackupKeysService.isRunning) {
            BackupKeysService.start(this)
        }
    }

    private fun syncShakeMeter() {
        val needed = prefs.onboardingDone && openEditor == Editor.SHAKE && prefs.shakeEnabled && !isFinishing
        if (needed && !meterRegistered && accelSensor != null) {
            meterInit = false
            meterPeak = 0f
            sensorManager?.registerListener(meterListener, accelSensor, SensorManager.SENSOR_DELAY_UI)
            meterRegistered = true
        } else if (!needed) {
            stopShakeMeter()
        }
    }

    private fun stopShakeMeter() {
        if (!meterRegistered) return
        sensorManager?.unregisterListener(meterListener)
        meterRegistered = false
    }

    private fun updateShakeMeter(mag: Float) {
        val track = meterTrack ?: return
        val fill = meterFill ?: return
        val marker = meterMarker ?: return
        val readout = meterReadout ?: return
        val thr = SensorGestureController.shakeThreshold(prefs.shakeSensitivity)
        val crossed = mag >= thr
        val w = track.width
        if (w > 0) {
            fill.pivotX = 0f
            fill.scaleX = (mag / 20f).coerceIn(0f, 1f)
            (fill.background as? GradientDrawable)?.setColor(if (crossed) UiTheme.MINT else p.ctaFillStart)
            marker.translationX = ((thr / 20f) * w).coerceIn(0f, (w - dp(2f)).coerceAtLeast(0).toFloat())
        }
        val m10 = (mag * 10f).toInt(); val t10 = (thr * 10f).toInt(); val p10 = (meterPeak * 10f).toInt()
        readout.text = "${m10 / 10}.${m10 % 10}  /  ${t10 / 10}.${t10 % 10} m/s²  ·  peak ${p10 / 10}.${p10 % 10}"
        readout.setTextColor(if (crossed) UiTheme.MINT else p.muted)
    }

    private fun render(preserveScroll: Boolean = true) {
        val prevY = if (preserveScroll) scrollView.scrollY else 0
        reduceEffects = UiTheme.shouldReduceEffects(this, prefs)
        p = UiTheme.palette(prefs, reduceEffects)
        rootShell.background = UiTheme.screenBackdrop(p)
        meterTrack = null; meterFill = null; meterMarker = null; meterReadout = null
        ballPreviewVisual = null

        contentColumn.removeAllViews()

        if (!prefs.onboardingDone) {
            navBar.visibility = View.GONE
            stopShakeMeter()
            renderOnboarding()
            return
        }

        val ed = openEditor
        if (ed != null) {
            navBar.visibility = View.GONE
            renderEditor(ed)
        } else {
            navBar.visibility = View.VISIBLE
            when (currentTab) {
                Tab.HOME -> renderHome()
                Tab.GESTURES -> renderGestures()
                Tab.SETTINGS -> renderSettings()
            }
            renderBottomNav()
        }

        if (prevY > 0 && preserveScroll) {
            scrollView.post { scrollView.scrollTo(0, prevY) }
        } else {
            scrollView.post { scrollView.scrollTo(0, 0) }
            if (!reduceEffects) {
                contentColumn.alpha = 0f
                contentColumn.translationX = dpF(10f)
                contentColumn.animate().alpha(1f).translationX(0f).setDuration(165L).start()
            }
        }
        syncShakeMeter()
    }

    // -------------------------------------------------------------------------
    // ONBOARDING (2 calm steps)
    // -------------------------------------------------------------------------
    private fun renderOnboarding() {
        val canDraw = Settings.canDrawOverlays(this)
        val lockReady = LockAdminReceiver.isActive(this)

        contentColumn.addView(eyebrowText("Step ${onboardingStep + 1} of 2").apply {
            setPadding(dp(2f), dp(28f), dp(2f), dp(10f))
        })

        if (onboardingStep == 0) {
            contentColumn.addView(heroTitle("Replace broken\nbuttons cleanly."))
            contentColumn.addView(subCopy("Private, offline, and lightweight.").apply {
                setPadding(dp(2f), dp(6f), dp(2f), dp(28f))
            })

            val sheet = makeSheet()
            sheet.addView(actionRow(
                title = "Display over apps",
                subtitle = if (canDraw) "Granted" else "For ball, edge & popup",
                trailing = if (canDraw) "Done" else "Allow",
                trailingAccent = !canDraw
            ) {
                if (!canDraw) {
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                }
            })
            sheet.addView(UiTheme.hairline(this, p.divider))
            sheet.addView(actionRow(
                title = "Screen lock",
                subtitle = if (lockReady) "Ready" else "Optional",
                trailing = if (lockReady) "Done" else "Enable",
                trailingAccent = false
            ) {
                if (!lockReady) {
                    startActivity(LockAdminReceiver.createEnableIntent(this))
                }
            })
            contentColumn.addView(sheet, gap(dp(22f)))

            contentColumn.addView(UiTheme.makeCtaButton(this, "Continue", p, reduceEffects) {
                onboardingStep = 1
                render(preserveScroll = false)
            }, matchWrap(dp(50f)))
        } else {
            contentColumn.addView(heroTitle("Pick a starting\nsetup."))
            contentColumn.addView(subCopy("Change anything later in Gestures.").apply {
                setPadding(dp(2f), dp(6f), dp(2f), dp(24f))
            })

            val sheet = makeSheet()
            StarterPreset.entries.forEachIndexed { idx, preset ->
                if (idx > 0) sheet.addView(UiTheme.hairline(this, p.divider))
                sheet.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(4f), dp(16f), dp(4f), dp(16f))
                    if (!reduceEffects) UiTheme.attachPressScale(this, 0.985f)
                    setOnClickListener {
                        prefs.applyPreset(preset)
                        prefs.onboardingDone = true
                        ensureServiceState()
                        render(preserveScroll = false)
                    }
                    addView(LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(TextView(this@MainActivity).apply {
                            text = preset.title
                            setTextColor(p.ink)
                            textSize = 15.5f
                            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                        })
                        addView(TextView(this@MainActivity).apply {
                            text = preset.summary
                            setTextColor(p.muted)
                            textSize = 12.5f
                            setPadding(0, dp(2f), 0, 0)
                        })
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(10f) })
                    addView(chevronIcon())
                })
            }
            contentColumn.addView(sheet, gap(dp(20f)))

            contentColumn.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(UiTheme.makeButton(this@MainActivity, "Back", p.muted, p.surface, p.border, reduceEffects, p.btnRadiusDp) {
                    onboardingStep = 0
                    render(preserveScroll = false)
                }, LinearLayout.LayoutParams(0, dp(46f), 1f).apply { marginEnd = dp(10f) })
                addView(UiTheme.makeButton(this@MainActivity, "Skip", p.ink, p.surface2, p.divider, reduceEffects, p.btnRadiusDp) {
                    prefs.onboardingDone = true
                    ensureServiceState()
                    render(preserveScroll = false)
                }, LinearLayout.LayoutParams(0, dp(46f), 1f))
            })
        }
    }

    // -------------------------------------------------------------------------
    // TAB 1: HOME
    // -------------------------------------------------------------------------
    private fun renderHome() {
        val canDraw = Settings.canDrawOverlays(this)
        val running = BackupKeysService.isRunning
        val isLive = canDraw && running

        // Status row
        contentColumn.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(View(this@MainActivity).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (isLive) p.accentDot else p.subtle)
                }
            }, LinearLayout.LayoutParams(dp(7f), dp(7f)).apply { marginEnd = dp(8f) })
            addView(TextView(this@MainActivity).apply {
                text = when {
                    !canDraw -> "Setup needed"
                    running -> "Active"
                    else -> "Paused"
                }
                setTextColor(p.muted)
                textSize = 12.5f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(TextView(this@MainActivity).apply {
                text = "v6"
                setTextColor(p.subtle)
                textSize = 12f
                fontFeatureSettings = "tnum"
            })
        }, gap(dp(8f)))

        contentColumn.addView(pageTitle("BackupKeys"), gap(dp(20f)))

        // Calm Hero Preview Sheet (interactive draggable Ball & Edge strips + optional Glossy Dreamy shimmer!)
        val heroInner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20f), dp(24f), dp(20f), dp(20f))

            addView(buildPhoneOutlinePreview(), LinearLayout.LayoutParams(dp(116f), dp(198f)).apply {
                bottomMargin = dp(8f)
            })
            addView(TextView(this@MainActivity).apply {
                text = "Drag ball or edge to position"
                setTextColor(p.subtle)
                textSize = 11.5f
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(18f)
            })

            val ctaLabel = when {
                !canDraw -> "Allow overlay"
                running -> "Pause"
                else -> "Start"
            }
            addView(UiTheme.makeCtaButton(this@MainActivity, ctaLabel, p, reduceEffects) {
                when {
                    !canDraw -> startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                    running -> {
                        prefs.serviceEnabled = false
                        BackupKeysService.stop(this@MainActivity)
                        rootShell.postDelayed({ render() }, 180L)
                    }
                    else -> {
                        prefs.serviceEnabled = true
                        BackupKeysService.start(this@MainActivity)
                        rootShell.postDelayed({ render() }, 180L)
                    }
                }
            }, matchWrap(dp(48f)))
        }
        val heroFrame = FrameLayout(this).apply {
            background = UiTheme.sheetDrawable(this@MainActivity, p)
            clipChildren = true
            addView(heroInner, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        if (!reduceEffects && p.style == UiStyle.GLOSSY_DREAMY) {
            heroFrame.post { playHeroShimmer(heroFrame) }
        }
        contentColumn.addView(heroFrame, gap(dp(14f)))

        // 3 Crisp Quick Action Tiles
        contentColumn.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(quickTile(R.drawable.ic_volume, "Volume") {
                ActionExecutor.run(this@MainActivity, BackupAction.VOLUME_BAR, haptic = true)
            }, LinearLayout.LayoutParams(0, dp(82f), 1f).apply { marginEnd = dp(10f) })
            addView(quickTile(R.drawable.ic_ball, "Popup") {
                ActionExecutor.run(this@MainActivity, BackupAction.GLASSY_POPUP, openSettingsIfUnavailable = true, haptic = true)
            }, LinearLayout.LayoutParams(0, dp(82f), 1f).apply { marginEnd = dp(10f) })
            addView(quickTile(R.drawable.ic_lock, "Lock") {
                ActionExecutor.run(this@MainActivity, BackupAction.LOCK_SCREEN, openSettingsIfUnavailable = true, haptic = true)
            }, LinearLayout.LayoutParams(0, dp(82f), 1f))
        }, gap(dp(14f)))

        // Active gesture summary link -> Gestures tab
        val enabledNames = buildList {
            if (prefs.ballEnabled) add("Ball")
            if (prefs.edgeEnabled) add("Edge")
            if (prefs.shakeEnabled) add("Shake")
            if (prefs.backTapEnabled) add("Back Tap")
            if (prefs.proxEnabled) add("Proximity")
            if (prefs.flipEnabled) add("Flip")
        }
        val summary = if (enabledNames.isEmpty()) "No gestures active" else enabledNames.joinToString(" · ")
        val linkRow = makeSheet().apply {
            setPadding(dp(18f), dp(15f), dp(16f), dp(15f))
            if (!reduceEffects) UiTheme.attachPressScale(this, 0.985f)
            setOnClickListener {
                currentTab = Tab.GESTURES
                render(preserveScroll = false)
            }
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(TextView(this@MainActivity).apply {
                    text = summary
                    setTextColor(p.muted)
                    textSize = 13f
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(chevronIcon())
            })
        }
        contentColumn.addView(linkRow)
    }

    private fun playHeroShimmer(host: FrameLayout) {
        val w = host.width
        val h = host.height
        if (w <= 0 || h <= 0) return
        val shimmer = View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.TRANSPARENT, Color.argb(34, 255, 255, 255), Color.TRANSPARENT)
            )
            rotation = 22f
            isClickable = false
            isFocusable = false
        }
        host.addView(shimmer, FrameLayout.LayoutParams(dp(80f), (h * 1.6f).toInt()).apply {
            topMargin = (-h * 0.3f).toInt()
        })
        shimmer.translationX = -w * 0.45f
        shimmer.animate()
            .translationX(w * 1.2f)
            .setDuration(580L)
            .withEndAction { host.removeView(shimmer) }
            .start()
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun buildPhoneOutlinePreview(): FrameLayout {
        val frameW = dp(116f)
        val frameH = dp(198f)
        val frameStroke = if (p.style == UiStyle.GLOSSY_DREAMY) Color.argb(72, 255, 255, 255) else Color.parseColor("#2A2A2F")
        val screenFill = if (p.style == UiStyle.GLOSSY_DREAMY) {
            GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.argb(56, 167, 139, 250), Color.parseColor("#07070F"), Color.argb(40, 45, 212, 191))
            )
        } else {
            GradientDrawable().apply { setColor(Color.parseColor("#050506")) }
        }.apply {
            cornerRadius = dpF(22f)
            setStroke(dp(1.5f), frameStroke)
        }

        return FrameLayout(this).apply {
            background = screenFill
            // Notch pill
            addView(View(this@MainActivity).apply {
                background = UiTheme.pillDrawable(this@MainActivity, frameStroke, Color.TRANSPARENT, 99f)
            }, FrameLayout.LayoutParams(dp(28f), dp(4f), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                topMargin = dp(10f)
            })

            // Interactive Draggable Edge strips
            if (prefs.edgeEnabled) {
                val h = (frameH * (prefs.edgeHeightPercent / 100f)).toInt().coerceAtLeast(dp(20f))
                val topInit = (frameH * (prefs.edgeTopPercent / 100f)).toInt().coerceIn(0, (frameH - h).coerceAtLeast(0))
                val addStrip: (Boolean) -> Unit = { isRight ->
                    var dY = 0f
                    var startTop = topInit
                    addView(View(this@MainActivity).apply {
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.RECTANGLE
                            val r = dpF(5f)
                            cornerRadii = if (isRight) floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r)
                            else floatArrayOf(0f, 0f, r, r, r, r, 0f, 0f)
                            setColor(p.ctaFillStart)
                            alpha = 230
                        }
                        setOnTouchListener { v, ev ->
                            val lp = v.layoutParams as FrameLayout.LayoutParams
                            when (ev.actionMasked) {
                                android.view.MotionEvent.ACTION_DOWN -> {
                                    parent?.requestDisallowInterceptTouchEvent(true)
                                    dY = ev.rawY; startTop = lp.topMargin
                                    true
                                }
                                android.view.MotionEvent.ACTION_MOVE -> {
                                    val newTop = (startTop + (ev.rawY - dY)).toInt().coerceIn(dp(8f), (frameH - h - dp(8f)).coerceAtLeast(dp(8f)))
                                    lp.topMargin = newTop
                                    v.layoutParams = lp
                                    true
                                }
                                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                                    parent?.requestDisallowInterceptTouchEvent(false)
                                    val pct = ((lp.topMargin.toFloat() / frameH) * 100).toInt().coerceIn(5, 75)
                                    prefs.edgeTopPercent = pct
                                    BackupKeysService.instance?.flashEdgePreview()
                                    if (prefs.hapticsEnabled) ActionExecutor.tick(this@MainActivity)
                                    true
                                }
                                else -> false
                            }
                        }
                    }, FrameLayout.LayoutParams(dp(12f), h, Gravity.TOP or if (isRight) Gravity.END else Gravity.START).apply {
                        topMargin = topInit
                    })
                }
                if (prefs.edgeSide == EdgeSide.LEFT || prefs.edgeSide == EdgeSide.BOTH) addStrip(false)
                if (prefs.edgeSide == EdgeSide.RIGHT || prefs.edgeSide == EdgeSide.BOTH) addStrip(true)
            }

            // Interactive Draggable Assistive Ball (snaps left/right & persists live!)
            if (prefs.ballEnabled) {
                val bSize = dp(22f)
                val initY = ((frameH - bSize) * prefs.ballYFraction).toInt().coerceIn(dp(20f), frameH - bSize - dp(8f))
                val initRight = prefs.ballSideRight
                var dX = 0f; var dY = 0f
                var startX = 0f; var startY = 0f
                addView(FrameLayout(this@MainActivity).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(p.surface2)
                        setStroke(dp(1.5f), p.ink)
                    }
                    addView(View(this@MainActivity).apply {
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(p.accentDot)
                        }
                    }, FrameLayout.LayoutParams(dp(6f), dp(6f), Gravity.CENTER))
                    x = if (initRight) (frameW - bSize - dp(6f)).toFloat() else dp(6f).toFloat()
                    y = initY.toFloat()
                    setOnTouchListener { v, ev ->
                        when (ev.actionMasked) {
                            android.view.MotionEvent.ACTION_DOWN -> {
                                parent?.requestDisallowInterceptTouchEvent(true)
                                dX = ev.rawX; dY = ev.rawY
                                startX = v.x; startY = v.y
                                true
                            }
                            android.view.MotionEvent.ACTION_MOVE -> {
                                v.x = (startX + (ev.rawX - dX)).coerceIn(dp(4f).toFloat(), (frameW - bSize - dp(4f)).toFloat())
                                v.y = (startY + (ev.rawY - dY)).coerceIn(dp(18f).toFloat(), (frameH - bSize - dp(8f)).toFloat())
                                true
                            }
                            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                                parent?.requestDisallowInterceptTouchEvent(false)
                                val right = (v.x + bSize / 2f) >= frameW / 2f
                                val snapX = if (right) (frameW - bSize - dp(6f)).toFloat() else dp(6f).toFloat()
                                if (!reduceEffects) v.animate().x(snapX).setDuration(140L).start() else v.x = snapX
                                prefs.ballSideRight = right
                                prefs.ballYFraction = (v.y / (frameH - bSize).coerceAtLeast(1)).coerceIn(0.08f, 0.90f)
                                BackupKeysService.instance?.applyConfig()
                                if (prefs.hapticsEnabled) ActionExecutor.tick(this@MainActivity)
                                true
                            }
                            else -> false
                        }
                    }
                }, FrameLayout.LayoutParams(bSize, bSize, Gravity.TOP or Gravity.START))
            }
        }
    }

    private fun quickTile(iconRes: Int, label: String, onClick: () -> Unit): LinearLayout =
        makeSheet().apply {
            gravity = Gravity.CENTER
            setPadding(dp(8f), dp(16f), dp(8f), dp(14f))
            if (!reduceEffects) UiTheme.attachPressScale(this, 0.96f)
            setOnClickListener { onClick() }
            addView(ImageView(this@MainActivity).apply {
                setImageResource(iconRes)
                setColorFilter(p.ink)
            }, LinearLayout.LayoutParams(dp(20f), dp(20f)).apply { bottomMargin = dp(6f) })
            addView(TextView(this@MainActivity).apply {
                text = label
                setTextColor(p.muted)
                textSize = 12f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            })
        }

    // -------------------------------------------------------------------------
    // TAB 2: GESTURES
    // -------------------------------------------------------------------------
    private fun renderGestures() {
        contentColumn.addView(pageTitle("Gestures"))
        contentColumn.addView(subCopy("Tap any row to customize or test.").apply {
            setPadding(dp(2f), dp(4f), dp(2f), dp(20f))
        })

        val sheet = makeSheet()
        val rows = listOf(
            Triple(Editor.BALL, R.drawable.ic_ball, Triple("Assistive Ball", "${prefs.ballStyle.label} · ${prefs.ballTuckMode.label}", prefs.ballEnabled)),
            Triple(Editor.EDGE, R.drawable.ic_edge, Triple("Edge Swipe", "${prefs.edgeSide.label} · ${if (prefs.edgeSlideVolume) "Slide" else "Swipe"}", prefs.edgeEnabled)),
            Triple(Editor.SHAKE, R.drawable.ic_shake, Triple("Shake", prefs.shakeMode.label.substringBefore(" ("), prefs.shakeEnabled)),
            Triple(Editor.BACK_TAP, R.drawable.ic_backtap, Triple("Back Tap", "${prefs.backTapCount.label} · ${prefs.backTapStrictness.label}", prefs.backTapEnabled)),
            Triple(Editor.PROX, R.drawable.ic_prox, Triple("Proximity", prefs.proxAction.label, prefs.proxEnabled)),
            Triple(Editor.FLIP, R.drawable.ic_flip, Triple("Flip", prefs.flipAction.label, prefs.flipEnabled))
        )

        rows.forEachIndexed { idx, (ed, iconRes, info) ->
            if (idx > 0) sheet.addView(UiTheme.hairline(this, p.divider, 54f))
            val (title, sub, enabled) = info
            sheet.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(2f), dp(13f), dp(2f), dp(13f))
                setOnClickListener {
                    openEditor = ed
                    render(preserveScroll = false)
                }

                addView(FrameLayout(this@MainActivity).apply {
                    background = UiTheme.pillDrawable(this@MainActivity, p.surface2, Color.TRANSPARENT, p.btnRadiusDp - 2f)
                    addView(ImageView(this@MainActivity).apply {
                        setImageResource(iconRes)
                        setColorFilter(if (enabled) p.ink else p.subtle)
                    }, FrameLayout.LayoutParams(dp(18f), dp(18f), Gravity.CENTER))
                }, LinearLayout.LayoutParams(dp(36f), dp(36f)).apply { marginEnd = dp(12f) })

                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(TextView(this@MainActivity).apply {
                        text = title
                        setTextColor(p.ink)
                        textSize = 14.5f
                        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    })
                    addView(TextView(this@MainActivity).apply {
                        text = sub
                        setTextColor(p.muted)
                        textSize = 12f
                    })
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(10f) })

                addView(ToggleSwitchView(this@MainActivity, p, reduceEffects, enabled) { on ->
                    setGestureEnabled(ed, on)
                    render()
                })
            })
        }
        contentColumn.addView(sheet, gap(dp(14f)))

        // Practice tour entry
        val tourSheet = makeSheet().apply {
            setPadding(dp(18f), dp(15f), dp(16f), dp(15f))
            if (!reduceEffects) UiTheme.attachPressScale(this, 0.985f)
            setOnClickListener { GestureTourDialog.show(this@MainActivity, prefs, startStep = 0) }
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(TextView(this@MainActivity).apply {
                    text = "Practice tour"
                    setTextColor(p.ink)
                    textSize = 14.5f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(chevronIcon())
            })
        }
        contentColumn.addView(tourSheet)
    }

    private fun setGestureEnabled(ed: Editor, on: Boolean) {
        when (ed) {
            Editor.BALL -> prefs.ballEnabled = on
            Editor.EDGE -> prefs.edgeEnabled = on
            Editor.SHAKE -> prefs.shakeEnabled = on
            Editor.BACK_TAP -> prefs.backTapEnabled = on
            Editor.PROX -> prefs.proxEnabled = on
            Editor.FLIP -> prefs.flipEnabled = on
            Editor.POPUP -> Unit
        }
    }

    // -------------------------------------------------------------------------
    // TAB 3: SETTINGS
    // -------------------------------------------------------------------------
    private fun renderSettings() {
        contentColumn.addView(pageTitle("Settings"), gap(dp(18f)))

        // Appearance
        contentColumn.addView(groupLabel("Appearance"))
        val lookSheet = makeSheet()
        lookSheet.addView(navRow("Theme", prefs.uiStyle.label) {
            BottomSheetPicker.show(
                this, p, "Theme",
                UiStyle.entries.map { "${it.label} — ${it.subtitle.substringBefore(",")}" },
                UiStyle.entries.indexOf(prefs.uiStyle)
            ) {
                prefs.uiStyle = UiStyle.entries[it]
                BackupKeysService.instance?.applyConfig()
                render()
            }
        })
        lookSheet.addView(UiTheme.hairline(this, p.divider))
        lookSheet.addView(navRow("Accent", prefs.accentTheme.label) {
            BottomSheetPicker.show(
                this, p, "Accent",
                AccentTheme.entries.map { it.label },
                AccentTheme.entries.indexOf(prefs.accentTheme)
            ) {
                prefs.accentTheme = AccentTheme.entries[it]
                BackupKeysService.instance?.applyConfig()
                render()
            }
        })
        lookSheet.addView(UiTheme.hairline(this, p.divider))
        lookSheet.addView(navRow("Popup", if (prefs.popupBlurEnabled) "Auto blur" else "Solid") {
            openEditor = Editor.POPUP
            render(preserveScroll = false)
        })
        lookSheet.addView(UiTheme.hairline(this, p.divider))
        lookSheet.addView(navRow("Apply preset", "") {
            BottomSheetPicker.show(this, p, "Starter preset", StarterPreset.entries.map { it.title }) {
                prefs.applyPreset(StarterPreset.entries[it])
                BackupKeysService.instance?.applyConfig()
                toast("${StarterPreset.entries[it].title} applied")
                render()
            }
        })
        contentColumn.addView(lookSheet, gap(dp(18f)))

        // System
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val unrestricted = pm.isIgnoringBatteryOptimizations(packageName)
        val lockReady = LockAdminReceiver.isActive(this)

        contentColumn.addView(groupLabel("System"))
        val sysSheet = makeSheet()
        sysSheet.addView(toggleRow("Start on boot", prefs.startOnBoot) { prefs.startOnBoot = it })
        sysSheet.addView(UiTheme.hairline(this, p.divider))
        sysSheet.addView(navRow("Battery", if (unrestricted) "OK" else "Optimize") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:$packageName")
            })
        })
        sysSheet.addView(UiTheme.hairline(this, p.divider))
        sysSheet.addView(navRow("Screen lock", if (lockReady) "Ready" else "Enable") {
            if (lockReady) {
                BottomSheetPicker.show(this, p, "Screen lock permission", listOf("Keep enabled", "Disable (for uninstall)")) {
                    if (it == 1) {
                        LockAdminReceiver.disable(this)
                        rootShell.postDelayed({ render() }, 200L)
                    }
                }
            } else {
                startActivity(LockAdminReceiver.createEnableIntent(this))
            }
        })
        sysSheet.addView(UiTheme.hairline(this, p.divider))
        sysSheet.addView(toggleRow("Haptics", prefs.hapticsEnabled) { prefs.hapticsEnabled = it })
        sysSheet.addView(UiTheme.hairline(this, p.divider))
        sysSheet.addView(toggleRow("Lite mode", prefs.lowEndMode) {
            prefs.lowEndMode = it
            render()
        })
        contentColumn.addView(sysSheet, gap(dp(18f)))

        // Data
        contentColumn.addView(groupLabel("Data"))
        val dataSheet = makeSheet()
        dataSheet.addView(navRow("Export settings", "") {
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/json"
                putExtra(Intent.EXTRA_TITLE, "backupkeys-settings.json")
            }, REQ_EXPORT)
        })
        dataSheet.addView(UiTheme.hairline(this, p.divider))
        dataSheet.addView(navRow("Import settings", "") {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/json", "text/plain"))
            }, REQ_IMPORT)
        })
        dataSheet.addView(UiTheme.hairline(this, p.divider))
        dataSheet.addView(navRow("Replay setup", "") {
            onboardingStep = 0
            prefs.onboardingDone = false
            render(preserveScroll = false)
        })
        dataSheet.addView(UiTheme.hairline(this, p.divider))
        dataSheet.addView(navRow("Reset defaults", "", valueColor = UiTheme.CORAL) {
            BottomSheetPicker.show(this, p, "Reset all settings?", listOf("Cancel", "Reset to defaults")) {
                if (it == 1) {
                    prefs.resetDefaults()
                    toast("Defaults restored")
                    render()
                }
            }
        })
        contentColumn.addView(dataSheet, gap(dp(18f)))

        // Extras
        contentColumn.addView(groupLabel("Shortcuts & widgets"))
        val extraSheet = makeSheet()
        extraSheet.addView(navRow("Pin Volume widget", "") { pinWidget(VolumeWidgetProvider::class.java) })
        extraSheet.addView(UiTheme.hairline(this, p.divider))
        extraSheet.addView(navRow("Pin Lock widget", "") { pinWidget(LockWidgetProvider::class.java) })
        contentColumn.addView(extraSheet, gap(dp(18f)))

        contentColumn.addView(TextView(this).apply {
            text = "BackupKeys v6  ·  KUSHAL"
            gravity = Gravity.CENTER
            setTextColor(p.subtle)
            textSize = 11.5f
        })
    }

    // -------------------------------------------------------------------------
    // FOCUSED DRILL-DOWN EDITORS
    // -------------------------------------------------------------------------
    private fun renderEditor(ed: Editor) {
        val headerTitle = when (ed) {
            Editor.BALL -> "Assistive Ball"
            Editor.EDGE -> "Edge Swipe"
            Editor.SHAKE -> "Shake"
            Editor.BACK_TAP -> "Back Tap"
            Editor.PROX -> "Proximity"
            Editor.FLIP -> "Flip"
            Editor.POPUP -> "Popup"
        }

        // Back header
        contentColumn.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(16f))
            addView(FrameLayout(this@MainActivity).apply {
                background = UiTheme.pillDrawable(this@MainActivity, p.surface, p.border, 99f)
                addView(ImageView(this@MainActivity).apply {
                    setImageResource(R.drawable.ic_back)
                    setColorFilter(p.ink)
                }, FrameLayout.LayoutParams(dp(18f), dp(18f), Gravity.CENTER))
                setOnClickListener {
                    openEditor = null
                    render(preserveScroll = false)
                }
            }, LinearLayout.LayoutParams(dp(38f), dp(38f)).apply { marginEnd = dp(12f) })
            addView(pageTitle(headerTitle))
        })

        when (ed) {
            Editor.BALL -> renderBallEditor()
            Editor.EDGE -> renderEdgeEditor()
            Editor.SHAKE -> renderShakeEditor()
            Editor.BACK_TAP -> renderBackTapEditor()
            Editor.PROX -> renderProxEditor()
            Editor.FLIP -> renderFlipEditor()
            Editor.POPUP -> renderPopupEditor()
        }
    }

    private fun renderBallEditor() {
        val main = makeSheet()
        main.addView(toggleRow("Enabled", prefs.ballEnabled) { prefs.ballEnabled = it; render() })
        main.addView(UiTheme.hairline(this, p.divider))
        main.addView(buildBallPreviewRow())
        contentColumn.addView(main, gap(dp(14f)))

        contentColumn.addView(groupLabel("Appearance"))
        val look = makeSheet()
        look.addView(navRow("Style", prefs.ballStyle.label) {
            BottomSheetPicker.show(this, p, "Style", BallStyle.entries.map { it.label }, BallStyle.entries.indexOf(prefs.ballStyle)) {
                prefs.ballStyle = BallStyle.entries[it]; render()
            }
        })
        look.addView(UiTheme.hairline(this, p.divider))
        look.addView(navRow("Size", prefs.ballSize.label) {
            BottomSheetPicker.show(this, p, "Size", BallSize.entries.map { it.label }, BallSize.entries.indexOf(prefs.ballSize)) {
                prefs.ballSize = BallSize.entries[it]; render()
            }
        })
        look.addView(UiTheme.hairline(this, p.divider))
        look.addView(sliderRow("Active opacity", 10, 100, prefs.ballActiveAlpha, { "$it%" }, {
            previewBallIdle = false; ballPreviewVisual?.alpha = it / 100f
        }) { prefs.ballActiveAlpha = it })
        look.addView(UiTheme.hairline(this, p.divider))
        look.addView(sliderRow("Idle opacity", 0, 100, prefs.ballIdleAlpha, { "$it%" }, {
            previewBallIdle = true; ballPreviewVisual?.alpha = it / 100f
        }) { prefs.ballIdleAlpha = it })
        look.addView(UiTheme.hairline(this, p.divider))
        look.addView(navRow("Auto-tuck", prefs.ballTuckMode.label) {
            BottomSheetPicker.show(this, p, "Auto-tuck", TuckMode.entries.map { it.label }, TuckMode.entries.indexOf(prefs.ballTuckMode)) {
                prefs.ballTuckMode = TuckMode.entries[it]; render()
            }
        })
        look.addView(UiTheme.hairline(this, p.divider))
        look.addView(timeoutRow("Idle delay", prefs.ballIdleTimeoutMs) { prefs.ballIdleTimeoutMs = it; render() })
        look.addView(UiTheme.hairline(this, p.divider))
        look.addView(toggleRow("Lock position", prefs.ballLocked) { prefs.ballLocked = it; render() })
        look.addView(UiTheme.hairline(this, p.divider))
        look.addView(toggleRow("Hide in landscape", prefs.hideInLandscape) { prefs.hideInLandscape = it })
        contentColumn.addView(look, gap(dp(14f)))

        contentColumn.addView(groupLabel("Actions"))
        val acts = makeSheet()
        acts.addView(actionPickerRow("Single tap", prefs.ballTapAction) { prefs.ballTapAction = it; render() })
        acts.addView(UiTheme.hairline(this, p.divider))
        acts.addView(actionPickerRow("Double tap", prefs.ballDoubleTapAction) { prefs.ballDoubleTapAction = it; render() })
        acts.addView(UiTheme.hairline(this, p.divider))
        acts.addView(actionPickerRow("Long press", prefs.ballLongPressAction) { prefs.ballLongPressAction = it; render() })
        acts.addView(UiTheme.hairline(this, p.divider))
        acts.addView(actionPickerRow("Swipe inward", prefs.ballSwipeInAction) { prefs.ballSwipeInAction = it; render() })
        acts.addView(UiTheme.hairline(this, p.divider))
        acts.addView(actionPickerRow("Swipe up", prefs.ballSwipeUpAction) { prefs.ballSwipeUpAction = it; render() })
        acts.addView(UiTheme.hairline(this, p.divider))
        acts.addView(actionPickerRow("Swipe down", prefs.ballSwipeDownAction) { prefs.ballSwipeDownAction = it; render() })
        contentColumn.addView(acts, gap(dp(16f)))

        contentColumn.addView(UiTheme.makeCtaButton(this, "Practice Ball", p, reduceEffects) {
            GestureTourDialog.show(this, prefs, startStep = 0)
        }, matchWrap(dp(48f)))
    }

    private fun renderEdgeEditor() {
        val main = makeSheet()
        main.addView(toggleRow("Enabled", prefs.edgeEnabled) { prefs.edgeEnabled = it; render() })
        main.addView(UiTheme.hairline(this, p.divider))
        main.addView(navRow("Side", prefs.edgeSide.label) {
            BottomSheetPicker.show(this, p, "Side", EdgeSide.entries.map { it.label }, EdgeSide.entries.indexOf(prefs.edgeSide)) {
                prefs.edgeSide = EdgeSide.entries[it]; render()
            }
        })
        main.addView(UiTheme.hairline(this, p.divider))
        main.addView(toggleRow("Slide volume", prefs.edgeSlideVolume) { prefs.edgeSlideVolume = it })
        main.addView(UiTheme.hairline(this, p.divider))
        main.addView(toggleRow("Avoid Back gesture", prefs.edgeExcludeBackGesture) { prefs.edgeExcludeBackGesture = it })
        contentColumn.addView(main, gap(dp(14f)))

        contentColumn.addView(groupLabel("Placement"))
        val pos = makeSheet()
        pos.addView(sliderRow("Start", 5, 75, prefs.edgeTopPercent, { "$it%" }) {
            prefs.edgeTopPercent = it; BackupKeysService.instance?.flashEdgePreview()
        })
        pos.addView(UiTheme.hairline(this, p.divider))
        pos.addView(sliderRow("Height", 10, 75, prefs.edgeHeightPercent, { "$it%" }) {
            prefs.edgeHeightPercent = it; BackupKeysService.instance?.flashEdgePreview()
        })
        pos.addView(UiTheme.hairline(this, p.divider))
        pos.addView(sliderRow("Width", 10, 38, prefs.edgeWidthDp, { "$it dp" }) {
            prefs.edgeWidthDp = it; BackupKeysService.instance?.flashEdgePreview()
        })
        pos.addView(UiTheme.hairline(this, p.divider))
        pos.addView(sliderRow("Tint", 0, 60, prefs.edgeTintAlpha, { "$it%" }) { prefs.edgeTintAlpha = it })
        contentColumn.addView(pos, gap(dp(14f)))

        contentColumn.addView(groupLabel("Actions"))
        val acts = makeSheet()
        acts.addView(actionPickerRow("Swipe inward", prefs.edgeSwipeInAction) { prefs.edgeSwipeInAction = it; render() })
        acts.addView(UiTheme.hairline(this, p.divider))
        acts.addView(actionPickerRow("Double tap", prefs.edgeDoubleTapAction) { prefs.edgeDoubleTapAction = it; render() })
        acts.addView(UiTheme.hairline(this, p.divider))
        acts.addView(actionPickerRow("Long press", prefs.edgeLongPressAction) { prefs.edgeLongPressAction = it; render() })
        contentColumn.addView(acts, gap(dp(16f)))

        contentColumn.addView(UiTheme.makeCtaButton(this, "Practice Edge Swipe", p, reduceEffects) {
            GestureTourDialog.show(this, prefs, startStep = 1)
        }, matchWrap(dp(48f)))
    }

    private fun renderShakeEditor() {
        val main = makeSheet()
        main.addView(toggleRow("Enabled", prefs.shakeEnabled) { prefs.shakeEnabled = it; render() })
        if (prefs.shakeEnabled) {
            main.addView(UiTheme.hairline(this, p.divider))
            main.addView(buildShakeMeter())
        }
        contentColumn.addView(main, gap(dp(14f)))

        val cfg = makeSheet()
        cfg.addView(navRow("Mode", prefs.shakeMode.label.substringBefore(" (")) {
            BottomSheetPicker.show(this, p, "Shake mode", ShakeMode.entries.map { it.label }, ShakeMode.entries.indexOf(prefs.shakeMode)) {
                prefs.shakeMode = ShakeMode.entries[it]; render()
            }
        })
        cfg.addView(UiTheme.hairline(this, p.divider))
        cfg.addView(sliderRow("Sensitivity", 1, 10, prefs.shakeSensitivity, { "$it / 10" }) { prefs.shakeSensitivity = it })
        cfg.addView(UiTheme.hairline(this, p.divider))
        cfg.addView(cooldownRow("Cooldown", prefs.shakeCooldownMs) { prefs.shakeCooldownMs = it; render() })
        cfg.addView(UiTheme.hairline(this, p.divider))
        cfg.addView(actionPickerRow("Action", prefs.shakeAction) { prefs.shakeAction = it; render() })
        contentColumn.addView(cfg, gap(dp(16f)))

        contentColumn.addView(UiTheme.makeCtaButton(this, "Calibrate Shake", p, reduceEffects) {
            CalibrationDialog.showShake(this, prefs) { render() }
        }, matchWrap(dp(48f)))
    }

    private fun renderBackTapEditor() {
        val main = makeSheet()
        main.addView(toggleRow("Enabled", prefs.backTapEnabled) { prefs.backTapEnabled = it; render() })
        contentColumn.addView(main, gap(dp(14f)))

        val customThr = prefs.backTapCustomThreshold
        val thrText = if (customThr > 0.5f) {
            val t10 = (customThr * 10f).toInt()
            "${t10 / 10}.${t10 % 10} m/s²"
        } else "${prefs.backTapSensitivity} / 10"

        val cfg = makeSheet()
        cfg.addView(navRow("Taps", prefs.backTapCount.label) {
            BottomSheetPicker.show(this, p, "Tap count", BackTapCount.entries.map { it.label }, BackTapCount.entries.indexOf(prefs.backTapCount)) {
                prefs.backTapCount = BackTapCount.entries[it]; render()
            }
        })
        cfg.addView(UiTheme.hairline(this, p.divider))
        cfg.addView(navRow("Strictness", prefs.backTapStrictness.label) {
            BottomSheetPicker.show(this, p, "Strictness", BackTapStrictness.entries.map { it.label }, BackTapStrictness.entries.indexOf(prefs.backTapStrictness)) {
                prefs.backTapStrictness = BackTapStrictness.entries[it]; render()
            }
        })
        cfg.addView(UiTheme.hairline(this, p.divider))
        cfg.addView(sliderRow("Sensitivity", 1, 10, prefs.backTapSensitivity, { thrText }) {
            prefs.backTapCustomThreshold = 0f
            prefs.backTapSensitivity = it
            render()
        })
        cfg.addView(UiTheme.hairline(this, p.divider))
        cfg.addView(cooldownRow("Cooldown", prefs.backTapCooldownMs) { prefs.backTapCooldownMs = it; render() })
        cfg.addView(UiTheme.hairline(this, p.divider))
        cfg.addView(actionPickerRow("Action", prefs.backTapAction) { prefs.backTapAction = it; render() })
        contentColumn.addView(cfg, gap(dp(16f)))

        contentColumn.addView(UiTheme.makeCtaButton(this, "Calibrate & Test", p, reduceEffects) {
            CalibrationDialog.showBackTap(this, prefs) { render() }
        }, matchWrap(dp(48f)))
    }

    private fun renderProxEditor() {
        val sheet = makeSheet()
        sheet.addView(toggleRow("Enabled", prefs.proxEnabled) { prefs.proxEnabled = it; render() })
        sheet.addView(UiTheme.hairline(this, p.divider))
        sheet.addView(cooldownRow("Cooldown", prefs.proxCooldownMs) { prefs.proxCooldownMs = it; render() })
        sheet.addView(UiTheme.hairline(this, p.divider))
        sheet.addView(actionPickerRow("Action", prefs.proxAction) { prefs.proxAction = it; render() })
        contentColumn.addView(sheet, gap(dp(16f)))

        contentColumn.addView(UiTheme.makeCtaButton(this, "Test Proximity", p, reduceEffects) {
            GestureTourDialog.show(this, prefs, startStep = 2)
        }, matchWrap(dp(48f)))
    }

    private fun renderFlipEditor() {
        val sheet = makeSheet()
        sheet.addView(toggleRow("Enabled", prefs.flipEnabled) { prefs.flipEnabled = it; render() })
        sheet.addView(UiTheme.hairline(this, p.divider))
        sheet.addView(cooldownRow("Cooldown", prefs.flipCooldownMs) { prefs.flipCooldownMs = it; render() })
        sheet.addView(UiTheme.hairline(this, p.divider))
        sheet.addView(actionPickerRow("Action", prefs.flipAction) { prefs.flipAction = it; render() })
        contentColumn.addView(sheet, gap(dp(16f)))

        contentColumn.addView(UiTheme.makeCtaButton(this, "Test Flip", p, reduceEffects) {
            GestureTourDialog.show(this, prefs, startStep = 3)
        }, matchWrap(dp(48f)))
    }

    private fun renderPopupEditor() {
        val sheet = makeSheet()
        sheet.addView(toggleRow("Live blur (Android 12+)", prefs.popupBlurEnabled) { prefs.popupBlurEnabled = it })
        sheet.addView(UiTheme.hairline(this, p.divider))
        sheet.addView(timeoutRow("Auto-dismiss", prefs.popupAutoDismissMs) { prefs.popupAutoDismissMs = it; render() })
        contentColumn.addView(sheet, gap(dp(16f)))

        contentColumn.addView(UiTheme.makeCtaButton(this, "Preview Popup", p, reduceEffects) {
            ActionExecutor.run(this, BackupAction.GLASSY_POPUP, openSettingsIfUnavailable = true, haptic = true)
        }, matchWrap(dp(48f)))
    }

    // -------------------------------------------------------------------------
    // BOTTOM NAVIGATION
    // -------------------------------------------------------------------------
    private fun renderBottomNav() {
        navBar.removeAllViews()
        navBar.setBackgroundColor(p.navBg)
        val items = listOf(
            Triple(Tab.HOME, R.drawable.ic_nav_home, "Home"),
            Triple(Tab.GESTURES, R.drawable.ic_nav_gestures, "Gestures"),
            Triple(Tab.SETTINGS, R.drawable.ic_nav_settings, "Settings")
        )
        items.forEach { (tab, iconRes, label) ->
            val active = currentTab == tab
            navBar.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(0, dp(4f), 0, dp(2f))
                setOnClickListener {
                    if (currentTab != tab) {
                        currentTab = tab
                        render(preserveScroll = false)
                    }
                }
                addView(ImageView(this@MainActivity).apply {
                    setImageResource(iconRes)
                    setColorFilter(if (active) p.ink else p.subtle)
                }, LinearLayout.LayoutParams(dp(21f), dp(21f)).apply { bottomMargin = dp(3f) })
                addView(TextView(this@MainActivity).apply {
                    text = label
                    setTextColor(if (active) p.ink else p.subtle)
                    textSize = 11f
                    typeface = Typeface.create(if (active) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
                })
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    // -------------------------------------------------------------------------
    // SMALL PREVIEWS & ROW HELPERS
    // -------------------------------------------------------------------------
    private fun buildBallPreviewRow(): LinearLayout {
        val style = prefs.ballStyle
        val sizeDp = prefs.ballSize.sizeDp * 0.72f
        val wPx = if (style == BallStyle.PILL) dp((sizeDp * 0.42f).coerceAtLeast(11f)) else dp(sizeDp)
        val hPx = if (style == BallStyle.PILL) dp(sizeDp * 1.4f) else dp(sizeDp)

        val visual: View = when (style) {
            BallStyle.DOT -> View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(p.surface2)
                    setStroke(dp(1.5f), p.ink)
                }
            }
            BallStyle.PILL -> View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dpF(99f)
                    setColor(p.surface2)
                    setStroke(dp(1.5f), p.ink)
                }
            }
            BallStyle.RING -> View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.TRANSPARENT)
                    setStroke(dp(2.5f), p.ink)
                }
            }
            BallStyle.ICON -> FrameLayout(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(p.surface2)
                    setStroke(dp(1.5f), p.ink)
                }
                addView(ImageView(this@MainActivity).apply {
                    setImageResource(R.drawable.ic_volume)
                    setColorFilter(p.ink)
                }, FrameLayout.LayoutParams((wPx * 0.45f).toInt(), (hPx * 0.45f).toInt(), Gravity.CENTER))
            }
        }
        ballPreviewVisual = visual
        visual.alpha = (if (previewBallIdle) prefs.ballIdleAlpha else prefs.ballActiveAlpha) / 100f

        val stage = FrameLayout(this).apply {
            background = UiTheme.pillDrawable(this@MainActivity, p.surface2, Color.TRANSPARENT, 14f)
            clipChildren = true
            addView(visual, FrameLayout.LayoutParams(wPx, hPx, Gravity.END or Gravity.CENTER_VERTICAL).apply {
                marginEnd = dp(4f)
            })
        }

        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2f), dp(12f), dp(2f), dp(12f))
            addView(stage, LinearLayout.LayoutParams(dp(96f), dp(50f)).apply { marginEnd = dp(14f) })
            addView(TextView(this@MainActivity).apply {
                text = if (previewBallIdle) "Idle state" else "Active state"
                setTextColor(p.muted)
                textSize = 13f
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(UiTheme.makeButton(
                this@MainActivity,
                if (previewBallIdle) "Active" else "Idle",
                p.ink, p.surface2, p.divider, reduceEffects, 12f
            ) {
                previewBallIdle = !previewBallIdle
                render()
            })
        }
    }

    private fun buildShakeMeter(): LinearLayout {
        val track = FrameLayout(this).apply {
            background = UiTheme.pillDrawable(this@MainActivity, p.surface2, Color.TRANSPARENT, 99f)
        }
        val fill = View(this).apply {
            background = UiTheme.pillDrawable(this@MainActivity, p.ctaFillStart, Color.TRANSPARENT, 99f)
            pivotX = 0f; scaleX = 0f
        }
        val marker = View(this).apply { setBackgroundColor(UiTheme.AMBER) }
        track.addView(fill, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        track.addView(marker, FrameLayout.LayoutParams(dp(2f), ViewGroup.LayoutParams.MATCH_PARENT))
        val readout = TextView(this).apply {
            text = "Shake to test live force"
            setTextColor(p.muted)
            textSize = 11.5f
            fontFeatureSettings = "tnum"
        }
        meterTrack = track; meterFill = fill; meterMarker = marker; meterReadout = readout
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(2f), dp(12f), dp(2f), dp(8f))
            addView(track, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(6f)).apply { bottomMargin = dp(8f) })
            addView(readout)
        }
    }

    private fun makeSheet(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = UiTheme.sheetDrawable(this@MainActivity, p)
        setPadding(dp(16f), dp(4f), dp(16f), dp(4f))
    }

    private fun toggleRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2f), dp(13f), dp(2f), dp(13f))
            val sw = ToggleSwitchView(this@MainActivity, p, reduceEffects, checked, onChange)
            setOnClickListener { sw.toggle() }
            addView(TextView(this@MainActivity).apply {
                text = title
                setTextColor(p.ink)
                textSize = 14.5f
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(12f) })
            addView(sw)
        }

    private fun navRow(title: String, value: String, valueColor: Int = p.muted, onClick: () -> Unit): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2f), dp(14f), dp(2f), dp(14f))
            setOnClickListener { onClick() }
            addView(TextView(this@MainActivity).apply {
                text = title
                setTextColor(p.ink)
                textSize = 14.5f
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (value.isNotEmpty()) {
                addView(TextView(this@MainActivity).apply {
                    text = value
                    setTextColor(valueColor)
                    textSize = 13f
                    setPadding(0, 0, dp(6f), 0)
                })
            }
            addView(chevronIcon())
        }

    private fun actionRow(title: String, subtitle: String, trailing: String, trailingAccent: Boolean, onClick: () -> Unit): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2f), dp(14f), dp(2f), dp(14f))
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(this@MainActivity).apply {
                    text = title
                    setTextColor(p.ink)
                    textSize = 14.5f
                })
                addView(TextView(this@MainActivity).apply {
                    text = subtitle
                    setTextColor(p.muted)
                    textSize = 12f
                })
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(10f) })
            addView(if (trailingAccent) {
                UiTheme.makeCtaButton(this@MainActivity, trailing, p, reduceEffects, onClick)
            } else {
                UiTheme.makeButton(this@MainActivity, trailing, p.ink, p.surface2, p.divider, reduceEffects, 12f, onClick)
            })
        }

    private fun sliderRow(
        title: String,
        min: Int,
        max: Int,
        value: Int,
        format: (Int) -> String,
        onDrag: ((Int) -> Unit)? = null,
        onCommit: (Int) -> Unit
    ): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(2f), dp(12f), dp(2f), dp(6f))
        val valTv = TextView(this@MainActivity).apply {
            text = format(value)
            setTextColor(p.muted)
            textSize = 12.5f
            fontFeatureSettings = "tnum"
        }
        addView(LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(TextView(this@MainActivity).apply {
                text = title
                setTextColor(p.ink)
                textSize = 14f
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(valTv)
        })
        addView(HairlineSliderView(
            context = this@MainActivity,
            p = p,
            min = min,
            max = max,
            initialValue = value,
            onDrag = { v ->
                valTv.text = format(v)
                onDrag?.invoke(v)
            },
            onCommit = onCommit
        ))
    }

    private fun actionPickerRow(title: String, current: BackupAction, onSelect: (BackupAction) -> Unit) =
        navRow(title, current.label) {
            BottomSheetPicker.show(this, p, title, BackupAction.entries.map { it.label }, BackupAction.entries.indexOf(current)) {
                onSelect(BackupAction.entries[it])
            }
        }

    private fun timeoutRow(title: String, currentMs: Long, onSelect: (Long) -> Unit) =
        navRow(title, formatMs(currentMs)) {
            val opts = listOf(2000L, 3000L, 5000L, 10000L, 30000L, 0L)
            BottomSheetPicker.show(this, p, title, opts.map(::formatMs), opts.indexOf(currentMs)) {
                onSelect(opts[it])
            }
        }

    private fun cooldownRow(title: String, currentMs: Long, onSelect: (Long) -> Unit) =
        navRow(title, formatMs(currentMs)) {
            val opts = listOf(800L, 1200L, 1500L, 2000L, 3000L)
            BottomSheetPicker.show(this, p, title, opts.map(::formatMs), opts.indexOf(currentMs)) {
                onSelect(opts[it])
            }
        }

    private fun pageTitle(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextColor(p.ink)
        textSize = 27f
        letterSpacing = -0.025f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private fun heroTitle(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextColor(p.ink)
        textSize = 31f
        letterSpacing = -0.03f
        setLineSpacing(dp(2f).toFloat(), 1f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private fun subCopy(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextColor(p.muted)
        textSize = 13.5f
    }

    private fun eyebrowText(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextColor(p.subtle)
        textSize = 12f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private fun groupLabel(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextColor(p.subtle)
        textSize = 12f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setPadding(dp(4f), 0, 0, dp(8f))
    }

    private fun chevronIcon(): ImageView = ImageView(this).apply {
        setImageResource(R.drawable.ic_chevron_right)
        setColorFilter(p.subtle)
        layoutParams = LinearLayout.LayoutParams(dp(16f), dp(16f))
    }

    private fun matchWrap(heightPx: Int): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, heightPx)

    private fun gap(bottomPx: Int): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = bottomPx
        }

    private fun pinWidget(providerClass: Class<*>) {
        val mgr = AppWidgetManager.getInstance(this)
        if (mgr.isRequestPinAppWidgetSupported) {
            mgr.requestPinAppWidget(ComponentName(this, providerClass), null, null)
        } else {
            toast("Add BackupKeys widgets from your launcher")
        }
    }

    private fun formatMs(ms: Long): String = when {
        ms <= 0L -> "Never"
        ms % 1000L == 0L -> "${ms / 1000L}s"
        else -> "${ms / 1000.0}s"
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    private fun dp(value: Float): Int = DisplayUtils.dp(this, value)
    private fun dpF(value: Float): Float = DisplayUtils.dpF(this, value)

    companion object {
        private const val REQ_EXPORT = 401
        private const val REQ_IMPORT = 402
    }
}
