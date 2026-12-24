package com.backupkeys.app

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * Pause / Resume tile for the floating Assistive Ball and Edge Strips.
 * Zero background battery cost.
 */
class OverlayToggleTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        if (!Settings.canDrawOverlays(this)) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pi = PendingIntent.getActivity(
                    this,
                    901,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                startActivityAndCollapse(pi)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
            return
        }

        val prefs = Prefs(this)
        if (BackupKeysService.isRunning) {
            prefs.serviceEnabled = false
            BackupKeysService.stop(this)
        } else {
            prefs.serviceEnabled = true
            BackupKeysService.start(this)
        }
        refreshTile(forceRunning = !BackupKeysService.isRunning)
    }

    private fun refreshTile(forceRunning: Boolean? = null) {
        val active = forceRunning ?: BackupKeysService.isRunning
        qsTile?.apply {
            state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            subtitle = if (active) "Active" else "Paused"
            updateTile()
        }
    }
}

abstract class BaseActionTileService : TileService() {
    abstract val targetAction: BackupAction

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        if (targetAction == BackupAction.VOLUME_BAR || targetAction == BackupAction.GLASSY_POPUP) {
            val intent = Intent(this, ActionActivity::class.java).apply {
                action = ActionActivity.INTENT_ACTION
                putExtra(ActionActivity.EXTRA_ACTION, targetAction.name)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pi = PendingIntent.getActivity(
                    this,
                    targetAction.ordinal,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                startActivityAndCollapse(pi)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
        } else {
            ActionExecutor.run(this, targetAction, openSettingsIfUnavailable = true, haptic = true)
        }
    }
}

class VolumeTileService : BaseActionTileService() {
    override val targetAction = BackupAction.VOLUME_BAR
}

class LockTileService : BaseActionTileService() {
    override val targetAction = BackupAction.LOCK_SCREEN
}
