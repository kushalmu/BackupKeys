package com.backupkeys.app

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.widget.Toast

object ActionExecutor {
    fun run(
        context: Context,
        action: BackupAction,
        openSettingsIfUnavailable: Boolean = false,
        haptic: Boolean = false
    ) {
        if (action == BackupAction.NONE) return
        val prefs = Prefs(context)
        if (haptic && prefs.hapticsEnabled) {
            tick(context)
        }

        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        when (action) {
            BackupAction.NONE -> Unit
            BackupAction.VOLUME_BAR -> {
                audio.adjustVolume(AudioManager.ADJUST_SAME, AudioManager.FLAG_SHOW_UI)
            }
            BackupAction.VOLUME_UP -> {
                audio.adjustVolume(AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
            }
            BackupAction.VOLUME_DOWN -> {
                audio.adjustVolume(AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
            }
            BackupAction.TOGGLE_MUTE -> {
                audio.adjustVolume(AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_SHOW_UI)
            }
            BackupAction.GLASSY_POPUP -> {
                if (!Settings.canDrawOverlays(context)) {
                    Toast.makeText(context, R.string.overlay_required_toast, Toast.LENGTH_SHORT).show()
                    if (openSettingsIfUnavailable) {
                        val intent = Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:${context.packageName}")
                        ).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(intent)
                    }
                    return
                }
                val svc = BackupKeysService.instance
                if (svc != null) {
                    svc.toggleGlassyPopup()
                } else {
                    Toast.makeText(context, R.string.service_required_toast, Toast.LENGTH_SHORT).show()
                    if (openSettingsIfUnavailable) {
                        BackupKeysService.start(context)
                    }
                }
            }
            BackupAction.LOCK_SCREEN -> {
                BackupKeysService.instance?.dismissPopup()
                val locked = LockAdminReceiver.lockNow(context)
                if (!locked) {
                    Toast.makeText(context, R.string.lock_admin_required_toast, Toast.LENGTH_SHORT).show()
                    if (openSettingsIfUnavailable) {
                        val intent = LockAdminReceiver.createEnableIntent(context).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(intent)
                    }
                }
            }
        }
    }

    fun adjustVolumeStep(context: Context, raise: Boolean) {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val direction = if (raise) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
        audio.adjustVolume(direction, AudioManager.FLAG_SHOW_UI)
    }

    /** Adjusts active stream volume without popping Android's system volume bar (for our custom edge pill). */
    fun adjustVolumeStepSilent(context: Context, raise: Boolean): Int {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val direction = if (raise) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, 0)
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val cur = audio.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, max)
        return (cur * 100) / max
    }

    fun currentMediaVolumePct(context: Context): Int {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val cur = audio.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, max)
        return (cur * 100) / max
    }

    fun tick(context: Context) {
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            if (!vibrator.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK))
            } else {
                vibrator.vibrate(VibrationEffect.createOneShot(14L, 110))
            }
        } catch (_: Throwable) {
            // Device may disallow haptics; fail quietly.
        }
    }
}
