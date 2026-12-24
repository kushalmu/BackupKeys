package com.backupkeys.app

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import org.json.JSONObject

enum class BackupAction(val label: String) {
    NONE("None"),
    VOLUME_BAR("Show Volume Bar"),
    GLASSY_POPUP("Open Glassy Popup"),
    VOLUME_UP("Volume Up"),
    VOLUME_DOWN("Volume Down"),
    TOGGLE_MUTE("Mute / Unmute"),
    LOCK_SCREEN("Lock Screen");

    companion object {
        fun fromName(value: String?, fallback: BackupAction): BackupAction =
            entries.firstOrNull { it.name == value } ?: fallback
    }
}

enum class BallStyle(val label: String) {
    DOT("Minimal Dot"),
    PILL("Edge Pill"),
    RING("Hollow Ring"),
    ICON("Power / Vol Icon");

    companion object {
        fun fromName(value: String?): BallStyle =
            entries.firstOrNull { it.name == value } ?: DOT
    }
}

enum class BallSize(val label: String, val sizeDp: Float) {
    SMALL("Small", 36f),
    MEDIUM("Medium", 48f),
    LARGE("Large", 60f);

    companion object {
        fun fromName(value: String?): BallSize =
            entries.firstOrNull { it.name == value } ?: MEDIUM
    }
}

enum class TuckMode(val label: String) {
    NONE("Stay visible"),
    PEEK("Peek into edge"),
    FULL("Hide fully into edge");

    companion object {
        fun fromName(value: String?): TuckMode =
            entries.firstOrNull { it.name == value } ?: PEEK
    }
}

enum class EdgeSide(val label: String) {
    LEFT("Left"),
    RIGHT("Right"),
    BOTH("Both");

    companion object {
        fun fromName(value: String?): EdgeSide =
            entries.firstOrNull { it.name == value } ?: BOTH
    }
}

enum class ShakeMode(val label: String) {
    STRICT("Strict (back-and-forth)"),
    QUICK("Quick (single flick)");

    companion object {
        fun fromName(value: String?): ShakeMode =
            entries.firstOrNull { it.name == value } ?: STRICT
    }
}

enum class BackTapCount(val label: String, val requiredTaps: Int) {
    DOUBLE("Double-tap", 2),
    TRIPLE("Triple-tap", 3);

    companion object {
        fun fromName(value: String?): BackTapCount =
            entries.firstOrNull { it.name == value } ?: DOUBLE
    }
}

enum class BackTapStrictness(
    val label: String,
    val zDominanceRatio: Float,
    val maxGyroRadPerSec: Float,
    val quietWindowMs: Long,
    val quietLimitRatio: Float
) {
    RELAXED("Relaxed", 1.05f, 3.2f, 60L, 0.72f),
    BALANCED("Balanced", 1.25f, 2.1f, 100L, 0.55f),
    STRICT("Strict", 1.45f, 1.4f, 140L, 0.45f);

    companion object {
        fun fromName(value: String?): BackTapStrictness =
            entries.firstOrNull { it.name == value } ?: BALANCED
    }
}

enum class AccentTheme(val label: String, val accentColor: Int, val onAccentColor: Int) {
    MONO("Mono", Color.WHITE, Color.BLACK),
    ICE("Ice", Color.parseColor("#5EB1FF"), Color.parseColor("#041221")),
    MINT("Mint", Color.parseColor("#2EE59D"), Color.parseColor("#041C13")),
    CORAL("Coral", Color.parseColor("#FF6B6F"), Color.parseColor("#1E0607"));

    companion object {
        fun fromName(value: String?): AccentTheme =
            entries.firstOrNull { it.name == value } ?: MONO
    }
}

enum class UiStyle(val label: String, val subtitle: String) {
    QUIET_LUXURY("Quiet Luxury", "Pure OLED black, calm monochrome sheets"),
    GLOSSY_DREAMY("Glossy Dreamy", "Twilight aurora, frosted glass, pearl accents");

    companion object {
        fun fromName(value: String?): UiStyle =
            entries.firstOrNull { it.name == value } ?: QUIET_LUXURY
    }
}

enum class StarterPreset(val title: String, val summary: String) {
    MINIMAL("Minimal", "Right edge swipe only · invisible tint · slide volume"),
    ONE_HANDED("One-Handed", "Floating ball + Glassy Popup · double-tap locks"),
    BROKEN_BUTTONS("Broken Buttons", "Ball + both edges + Shake enabled for full control")
}

class Prefs(context: Context) {
    val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // General
    var onboardingDone: Boolean
        get() = sp.getBoolean(K_ONBOARDING_DONE, false)
        set(v) = sp.edit().putBoolean(K_ONBOARDING_DONE, v).apply()

    var accentTheme: AccentTheme
        get() = AccentTheme.fromName(sp.getString(K_ACCENT_THEME, AccentTheme.MONO.name))
        set(v) = sp.edit().putString(K_ACCENT_THEME, v.name).apply()

    var uiStyle: UiStyle
        get() = UiStyle.fromName(sp.getString(K_UI_STYLE, UiStyle.QUIET_LUXURY.name))
        set(v) = sp.edit().putString(K_UI_STYLE, v.name).apply()

    var serviceEnabled: Boolean
        get() = sp.getBoolean(K_SERVICE_ENABLED, true)
        set(v) = sp.edit().putBoolean(K_SERVICE_ENABLED, v).apply()

    var lowEndMode: Boolean
        get() = sp.getBoolean(K_LOW_END_MODE, false)
        set(v) = sp.edit().putBoolean(K_LOW_END_MODE, v).apply()

    var startOnBoot: Boolean
        get() = sp.getBoolean(K_START_ON_BOOT, false)
        set(v) = sp.edit().putBoolean(K_START_ON_BOOT, v).apply()

    var hapticsEnabled: Boolean
        get() = sp.getBoolean(K_HAPTICS, true)
        set(v) = sp.edit().putBoolean(K_HAPTICS, v).apply()

    // Assistive Ball
    var ballEnabled: Boolean
        get() = sp.getBoolean(K_BALL_ENABLED, true)
        set(v) = sp.edit().putBoolean(K_BALL_ENABLED, v).apply()

    var ballStyle: BallStyle
        get() = BallStyle.fromName(sp.getString(K_BALL_STYLE, BallStyle.DOT.name))
        set(v) = sp.edit().putString(K_BALL_STYLE, v.name).apply()

    var ballSize: BallSize
        get() = BallSize.fromName(sp.getString(K_BALL_SIZE, BallSize.MEDIUM.name))
        set(v) = sp.edit().putString(K_BALL_SIZE, v.name).apply()

    var ballActiveAlpha: Int
        get() = sp.getInt(K_BALL_ACTIVE_ALPHA, 85).coerceIn(10, 100)
        set(v) = sp.edit().putInt(K_BALL_ACTIVE_ALPHA, v.coerceIn(10, 100)).apply()

    var ballIdleAlpha: Int
        get() = sp.getInt(K_BALL_IDLE_ALPHA, 25).coerceIn(0, 100)
        set(v) = sp.edit().putInt(K_BALL_IDLE_ALPHA, v.coerceIn(0, 100)).apply()

    var ballIdleTimeoutMs: Long
        get() = sp.getLong(K_BALL_IDLE_TIMEOUT, 3000L)
        set(v) = sp.edit().putLong(K_BALL_IDLE_TIMEOUT, v).apply()

    var ballTuckMode: TuckMode
        get() = TuckMode.fromName(sp.getString(K_BALL_TUCK, TuckMode.PEEK.name))
        set(v) = sp.edit().putString(K_BALL_TUCK, v.name).apply()

    var ballLocked: Boolean
        get() = sp.getBoolean(K_BALL_LOCKED, false)
        set(v) = sp.edit().putBoolean(K_BALL_LOCKED, v).apply()

    var hideInLandscape: Boolean
        get() = sp.getBoolean(K_HIDE_LANDSCAPE, true)
        set(v) = sp.edit().putBoolean(K_HIDE_LANDSCAPE, v).apply()

    var ballSideRight: Boolean
        get() = sp.getBoolean(K_BALL_SIDE_RIGHT, true)
        set(v) = sp.edit().putBoolean(K_BALL_SIDE_RIGHT, v).apply()

    var ballYFraction: Float
        get() = sp.getFloat(K_BALL_Y_FRAC, 0.55f).coerceIn(0.08f, 0.90f)
        set(v) = sp.edit().putFloat(K_BALL_Y_FRAC, v.coerceIn(0.08f, 0.90f)).apply()

    var ballTapAction: BackupAction
        get() = BackupAction.fromName(sp.getString(K_BALL_TAP, null), BackupAction.GLASSY_POPUP)
        set(v) = sp.edit().putString(K_BALL_TAP, v.name).apply()

    var ballDoubleTapAction: BackupAction
        get() = BackupAction.fromName(sp.getString(K_BALL_DOUBLE_TAP, null), BackupAction.LOCK_SCREEN)
        set(v) = sp.edit().putString(K_BALL_DOUBLE_TAP, v.name).apply()

    var ballLongPressAction: BackupAction
        get() = BackupAction.fromName(sp.getString(K_BALL_LONG_PRESS, null), BackupAction.TOGGLE_MUTE)
        set(v) = sp.edit().putString(K_BALL_LONG_PRESS, v.name).apply()

    var ballSwipeUpAction: BackupAction
        get() = BackupAction.fromName(sp.getString(K_BALL_SWIPE_UP, null), BackupAction.VOLUME_UP)
        set(v) = sp.edit().putString(K_BALL_SWIPE_UP, v.name).apply()

    var ballSwipeDownAction: BackupAction
        get() = BackupAction.fromName(sp.getString(K_BALL_SWIPE_DOWN, null), BackupAction.VOLUME_DOWN)
        set(v) = sp.edit().putString(K_BALL_SWIPE_DOWN, v.name).apply()

    var ballSwipeInAction: BackupAction
        get() = BackupAction.fromName(sp.getString(K_BALL_SWIPE_IN, null), BackupAction.VOLUME_BAR)
        set(v) = sp.edit().putString(K_BALL_SWIPE_IN, v.name).apply()

    // Edge Swipe Strips
    var edgeEnabled: Boolean
        get() = sp.getBoolean(K_EDGE_ENABLED, true)
        set(v) = sp.edit().putBoolean(K_EDGE_ENABLED, v).apply()

    var edgeSide: EdgeSide
        get() = EdgeSide.fromName(sp.getString(K_EDGE_SIDE, EdgeSide.BOTH.name))
        set(v) = sp.edit().putString(K_EDGE_SIDE, v.name).apply()

    var edgeTopPercent: Int
        get() = sp.getInt(K_EDGE_TOP, 22).coerceIn(5, 75)
        set(v) = sp.edit().putInt(K_EDGE_TOP, v.coerceIn(5, 75)).apply()

    var edgeHeightPercent: Int
        get() = sp.getInt(K_EDGE_HEIGHT, 32).coerceIn(10, 75)
        set(v) = sp.edit().putInt(K_EDGE_HEIGHT, v.coerceIn(10, 75)).apply()

    var edgeWidthDp: Int
        get() = sp.getInt(K_EDGE_WIDTH, 18).coerceIn(10, 38)
        set(v) = sp.edit().putInt(K_EDGE_WIDTH, v.coerceIn(10, 38)).apply()

    var edgeTintAlpha: Int
        get() = sp.getInt(K_EDGE_TINT, 14).coerceIn(0, 60)
        set(v) = sp.edit().putInt(K_EDGE_TINT, v.coerceIn(0, 60)).apply()

    var edgeSlideVolume: Boolean
        get() = sp.getBoolean(K_EDGE_SLIDE_VOL, true)
        set(v) = sp.edit().putBoolean(K_EDGE_SLIDE_VOL, v).apply()

    var edgeExcludeBackGesture: Boolean
        get() = sp.getBoolean(K_EDGE_EXCLUDE_BACK, true)
        set(v) = sp.edit().putBoolean(K_EDGE_EXCLUDE_BACK, v).apply()

    var edgeSwipeInAction: BackupAction
        get() = BackupAction.fromName(sp.getString(K_EDGE_SWIPE_IN, null), BackupAction.VOLUME_BAR)
        set(v) = sp.edit().putString(K_EDGE_SWIPE_IN, v.name).apply()

    var edgeDoubleTapAction: BackupAction
        get() = BackupAction.fromName(sp.getString(K_EDGE_DOUBLE_TAP, null), BackupAction.NONE)
        set(v) = sp.edit().putString(K_EDGE_DOUBLE_TAP, v.name).apply()

    var edgeLongPressAction: BackupAction
        get() = BackupAction.fromName(sp.getString(K_EDGE_LONG_PRESS, null), BackupAction.LOCK_SCREEN)
        set(v) = sp.edit().putString(K_EDGE_LONG_PRESS, v.name).apply()

    // Glassy Popup
    var popupBlurEnabled: Boolean
        get() = sp.getBoolean(K_POPUP_BLUR, true)
        set(v) = sp.edit().putBoolean(K_POPUP_BLUR, v).apply()

    var popupAutoDismissMs: Long
        get() = sp.getLong(K_POPUP_DISMISS, 5000L)
        set(v) = sp.edit().putLong(K_POPUP_DISMISS, v).apply()

    // Sensor: Shake
    var shakeEnabled: Boolean
        get() = sp.getBoolean(K_SHAKE_ENABLED, false)
        set(v) = sp.edit().putBoolean(K_SHAKE_ENABLED, v).apply()

    var shakeMode: ShakeMode
        get() = ShakeMode.fromName(sp.getString(K_SHAKE_MODE, ShakeMode.STRICT.name))
        set(v) = sp.edit().putString(K_SHAKE_MODE, v.name).apply()

    var shakeSensitivity: Int
        get() = sp.getInt(K_SHAKE_SENS, 5).coerceIn(1, 10)
        set(v) = sp.edit().putInt(K_SHAKE_SENS, v.coerceIn(1, 10)).apply()

    var shakeCooldownMs: Long
        get() = sp.getLong(K_SHAKE_COOLDOWN, 1500L)
        set(v) = sp.edit().putLong(K_SHAKE_COOLDOWN, v).apply()

    var shakeAction: BackupAction
        get() = BackupAction.fromName(sp.getString(K_SHAKE_ACTION, null), BackupAction.VOLUME_BAR)
        set(v) = sp.edit().putString(K_SHAKE_ACTION, v.name).apply()

    // Sensor: Proximity wave
    var proxEnabled: Boolean
        get() = sp.getBoolean(K_PROX_ENABLED, false)
        set(v) = sp.edit().putBoolean(K_PROX_ENABLED, v).apply()

    var proxCooldownMs: Long
        get() = sp.getLong(K_PROX_COOLDOWN, 1500L)
        set(v) = sp.edit().putLong(K_PROX_COOLDOWN, v).apply()

    var proxAction: BackupAction
        get() = BackupAction.fromName(sp.getString(K_PROX_ACTION, null), BackupAction.LOCK_SCREEN)
        set(v) = sp.edit().putString(K_PROX_ACTION, v.name).apply()

    // Sensor: Flip face-down
    var flipEnabled: Boolean
        get() = sp.getBoolean(K_FLIP_ENABLED, false)
        set(v) = sp.edit().putBoolean(K_FLIP_ENABLED, v).apply()

    var flipCooldownMs: Long
        get() = sp.getLong(K_FLIP_COOLDOWN, 2000L)
        set(v) = sp.edit().putLong(K_FLIP_COOLDOWN, v).apply()

    var flipAction: BackupAction
        get() = BackupAction.fromName(sp.getString(K_FLIP_ACTION, null), BackupAction.LOCK_SCREEN)
        set(v) = sp.edit().putString(K_FLIP_ACTION, v.name).apply()

    // Sensor: Back double/triple-tap
    var backTapEnabled: Boolean
        get() = sp.getBoolean(K_BACK_TAP_ENABLED, false)
        set(v) = sp.edit().putBoolean(K_BACK_TAP_ENABLED, v).apply()

    var backTapCount: BackTapCount
        get() = BackTapCount.fromName(sp.getString(K_BACK_TAP_COUNT, BackTapCount.DOUBLE.name))
        set(v) = sp.edit().putString(K_BACK_TAP_COUNT, v.name).apply()

    var backTapStrictness: BackTapStrictness
        get() = BackTapStrictness.fromName(sp.getString(K_BACK_TAP_STRICTNESS, BackTapStrictness.BALANCED.name))
        set(v) = sp.edit().putString(K_BACK_TAP_STRICTNESS, v.name).apply()

    var backTapSensitivity: Int
        get() = sp.getInt(K_BACK_TAP_SENS, 5).coerceIn(1, 10)
        set(v) = sp.edit().putInt(K_BACK_TAP_SENS, v.coerceIn(1, 10)).apply()

    /** Optional exact threshold (m/s^2) produced by the interactive Back Tap calibrator; 0 = use slider. */
    var backTapCustomThreshold: Float
        get() = sp.getFloat(K_BACK_TAP_CUSTOM_THR, 0f)
        set(v) = sp.edit().putFloat(K_BACK_TAP_CUSTOM_THR, v.coerceIn(0f, 24f)).apply()

    var backTapCooldownMs: Long
        get() = sp.getLong(K_BACK_TAP_COOLDOWN, 1500L)
        set(v) = sp.edit().putLong(K_BACK_TAP_COOLDOWN, v).apply()

    var backTapAction: BackupAction
        get() = BackupAction.fromName(sp.getString(K_BACK_TAP_ACTION, null), BackupAction.VOLUME_BAR)
        set(v) = sp.edit().putString(K_BACK_TAP_ACTION, v.name).apply()

    fun anySensorEnabled(): Boolean =
        shakeEnabled || proxEnabled || flipEnabled || backTapEnabled

    fun applyPreset(preset: StarterPreset) {
        when (preset) {
            StarterPreset.MINIMAL -> {
                ballEnabled = false
                edgeEnabled = true
                edgeSide = EdgeSide.RIGHT
                edgeTopPercent = 28
                edgeHeightPercent = 34
                edgeWidthDp = 20
                edgeTintAlpha = 0
                edgeSlideVolume = true
                edgeExcludeBackGesture = true
                edgeSwipeInAction = BackupAction.VOLUME_BAR
                edgeDoubleTapAction = BackupAction.NONE
                edgeLongPressAction = BackupAction.LOCK_SCREEN
                shakeEnabled = false
                proxEnabled = false
                flipEnabled = false
                backTapEnabled = false
            }
            StarterPreset.ONE_HANDED -> {
                ballEnabled = true
                ballStyle = BallStyle.DOT
                ballSize = BallSize.MEDIUM
                ballActiveAlpha = 90
                ballIdleAlpha = 28
                ballIdleTimeoutMs = 3000L
                ballTuckMode = TuckMode.PEEK
                ballLocked = false
                ballTapAction = BackupAction.GLASSY_POPUP
                ballDoubleTapAction = BackupAction.LOCK_SCREEN
                ballLongPressAction = BackupAction.TOGGLE_MUTE
                ballSwipeInAction = BackupAction.VOLUME_BAR
                edgeEnabled = false
                shakeEnabled = false
                proxEnabled = false
                flipEnabled = false
                backTapEnabled = false
            }
            StarterPreset.BROKEN_BUTTONS -> {
                ballEnabled = true
                ballStyle = BallStyle.PILL
                ballSize = BallSize.MEDIUM
                ballActiveAlpha = 95
                ballIdleAlpha = 35
                ballIdleTimeoutMs = 5000L
                ballTuckMode = TuckMode.PEEK
                ballLocked = false
                ballTapAction = BackupAction.GLASSY_POPUP
                ballDoubleTapAction = BackupAction.LOCK_SCREEN
                ballLongPressAction = BackupAction.TOGGLE_MUTE
                ballSwipeInAction = BackupAction.VOLUME_BAR
                edgeEnabled = true
                edgeSide = EdgeSide.BOTH
                edgeTopPercent = 22
                edgeHeightPercent = 34
                edgeWidthDp = 20
                edgeTintAlpha = 10
                edgeSlideVolume = true
                edgeExcludeBackGesture = true
                edgeSwipeInAction = BackupAction.VOLUME_BAR
                edgeLongPressAction = BackupAction.LOCK_SCREEN
                shakeEnabled = true
                shakeMode = ShakeMode.STRICT
                shakeSensitivity = 5
                shakeCooldownMs = 1500L
                shakeAction = BackupAction.VOLUME_BAR
            }
        }
    }

    fun exportJson(): String {
        val obj = JSONObject()
        obj.put("schema", 1)
        for ((k, v) in sp.all) {
            if (k == K_ONBOARDING_DONE) continue
            when (v) {
                is Boolean -> obj.put(k, JSONObject().put("t", "b").put("v", v))
                is Int -> obj.put(k, JSONObject().put("t", "i").put("v", v))
                is Long -> obj.put(k, JSONObject().put("t", "l").put("v", v))
                is Float -> obj.put(k, JSONObject().put("t", "f").put("v", v.toDouble()))
                is String -> obj.put(k, JSONObject().put("t", "s").put("v", v))
            }
        }
        return obj.toString(2)
    }

    fun importJson(raw: String): Boolean {
        return try {
            val obj = JSONObject(raw)
            val editor = sp.edit()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                if (key == "schema" || key == K_ONBOARDING_DONE) continue
                val entry = obj.optJSONObject(key) ?: continue
                when (entry.optString("t")) {
                    "b" -> editor.putBoolean(key, entry.getBoolean("v"))
                    "i" -> editor.putInt(key, entry.getInt("v"))
                    "l" -> editor.putLong(key, entry.getLong("v"))
                    "f" -> editor.putFloat(key, entry.getDouble("v").toFloat())
                    "s" -> editor.putString(key, entry.getString("v"))
                }
            }
            editor.putBoolean(K_ONBOARDING_DONE, true)
            editor.apply()
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun resetDefaults() {
        val keepOnboarding = onboardingDone
        sp.edit().clear().putBoolean(K_ONBOARDING_DONE, keepOnboarding).apply()
    }

    companion object {
        private const val PREFS_NAME = "backupkeys_prefs"

        const val K_ONBOARDING_DONE = "onboarding_done"
        const val K_ACCENT_THEME = "accent_theme"
        const val K_UI_STYLE = "ui_style"
        const val K_SERVICE_ENABLED = "service_enabled"
        const val K_LOW_END_MODE = "low_end_mode"
        const val K_START_ON_BOOT = "start_on_boot"
        const val K_HAPTICS = "haptics"
        const val K_BALL_ENABLED = "ball_enabled"
        const val K_BALL_STYLE = "ball_style"
        const val K_BALL_SIZE = "ball_size"
        const val K_BALL_ACTIVE_ALPHA = "ball_active_alpha"
        const val K_BALL_IDLE_ALPHA = "ball_idle_alpha"
        const val K_BALL_IDLE_TIMEOUT = "ball_idle_timeout"
        const val K_BALL_TUCK = "ball_tuck"
        const val K_BALL_LOCKED = "ball_locked"
        const val K_HIDE_LANDSCAPE = "hide_landscape"
        const val K_BALL_SIDE_RIGHT = "ball_side_right"
        const val K_BALL_Y_FRAC = "ball_y_frac"
        const val K_BALL_TAP = "ball_tap"
        const val K_BALL_DOUBLE_TAP = "ball_double_tap"
        const val K_BALL_LONG_PRESS = "ball_long_press"
        const val K_BALL_SWIPE_UP = "ball_swipe_up"
        const val K_BALL_SWIPE_DOWN = "ball_swipe_down"
        const val K_BALL_SWIPE_IN = "ball_swipe_in"

        const val K_EDGE_ENABLED = "edge_enabled"
        const val K_EDGE_SIDE = "edge_side"
        const val K_EDGE_TOP = "edge_top"
        const val K_EDGE_HEIGHT = "edge_height"
        const val K_EDGE_WIDTH = "edge_width"
        const val K_EDGE_TINT = "edge_tint"
        const val K_EDGE_SLIDE_VOL = "edge_slide_vol"
        const val K_EDGE_EXCLUDE_BACK = "edge_exclude_back"
        const val K_EDGE_SWIPE_IN = "edge_swipe_in"
        const val K_EDGE_DOUBLE_TAP = "edge_double_tap"
        const val K_EDGE_LONG_PRESS = "edge_long_press"

        const val K_POPUP_BLUR = "popup_blur"
        const val K_POPUP_DISMISS = "popup_dismiss"

        const val K_SHAKE_ENABLED = "shake_enabled"
        const val K_SHAKE_MODE = "shake_mode"
        const val K_SHAKE_SENS = "shake_sens"
        const val K_SHAKE_COOLDOWN = "shake_cooldown"
        const val K_SHAKE_ACTION = "shake_action"

        const val K_PROX_ENABLED = "prox_enabled"
        const val K_PROX_COOLDOWN = "prox_cooldown"
        const val K_PROX_ACTION = "prox_action"

        const val K_FLIP_ENABLED = "flip_enabled"
        const val K_FLIP_COOLDOWN = "flip_cooldown"
        const val K_FLIP_ACTION = "flip_action"

        const val K_BACK_TAP_ENABLED = "back_tap_enabled"
        const val K_BACK_TAP_COUNT = "back_tap_count"
        const val K_BACK_TAP_STRICTNESS = "back_tap_strictness"
        const val K_BACK_TAP_SENS = "back_tap_sens"
        const val K_BACK_TAP_CUSTOM_THR = "back_tap_custom_thr"
        const val K_BACK_TAP_COOLDOWN = "back_tap_cooldown"
        const val K_BACK_TAP_ACTION = "back_tap_action"
    }
}
