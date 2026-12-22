package com.backupkeys.app

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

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
