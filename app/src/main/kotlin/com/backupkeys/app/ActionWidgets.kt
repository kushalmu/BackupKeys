package com.backupkeys.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

abstract class BaseActionWidgetProvider : AppWidgetProvider() {
    abstract val targetAction: BackupAction
    abstract val iconRes: Int
    abstract val labelText: String
    abstract val requestCode: Int

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (appWidgetId in appWidgetIds) {
            val views = RemoteViews(context.packageName, R.layout.widget_action).apply {
                setImageViewResource(R.id.widget_icon, iconRes)
                setTextViewText(R.id.widget_label, labelText)
                val intent = Intent(context, ActionActivity::class.java).apply {
                    action = ActionActivity.INTENT_ACTION
                    putExtra(ActionActivity.EXTRA_ACTION, targetAction.name)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                }
                val pi = PendingIntent.getActivity(
                    context,
                    requestCode,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                setOnClickPendingIntent(R.id.widget_root, pi)
            }
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}

class VolumeWidgetProvider : BaseActionWidgetProvider() {
    override val targetAction = BackupAction.VOLUME_BAR
    override val iconRes = R.drawable.ic_volume
    override val labelText = "Volume"
    override val requestCode = 101
}

class LockWidgetProvider : BaseActionWidgetProvider() {
    override val targetAction = BackupAction.LOCK_SCREEN
    override val iconRes = R.drawable.ic_lock
    override val labelText = "Lock"
    override val requestCode = 102
}
