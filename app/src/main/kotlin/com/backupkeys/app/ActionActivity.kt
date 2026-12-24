package com.backupkeys.app

import android.app.Activity
import android.os.Build
import android.os.Bundle

class ActionActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val raw = intent?.getStringExtra(EXTRA_ACTION)
        val action = BackupAction.fromName(raw, BackupAction.VOLUME_BAR)
        ActionExecutor.run(this, action, openSettingsIfUnavailable = true, haptic = true)
        finish()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }

    companion object {
        const val INTENT_ACTION = "com.backupkeys.app.ACTION_RUN"
        const val EXTRA_ACTION = "bk_action"
    }
}
