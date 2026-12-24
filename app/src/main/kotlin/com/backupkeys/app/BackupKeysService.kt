package com.backupkeys.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.os.Build
import android.os.IBinder
import android.provider.Settings

class BackupKeysService : Service() {

    private lateinit var prefs: Prefs
    private lateinit var ballController: AssistiveBallController
    private lateinit var edgeController: EdgeStripController
    private lateinit var popupController: GlassyPopupController
    private lateinit var sensorController: SensorGestureController

    private var screenReceiverRegistered = false
    private var lastOrientation = Configuration.ORIENTATION_UNDEFINED

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == Prefs.K_BALL_SIDE_RIGHT || key == Prefs.K_BALL_Y_FRAC || key == Prefs.K_SERVICE_ENABLED) {
            return@OnSharedPreferenceChangeListener
        }
        applyConfig()
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    popupController.dismiss()
                    sensorController.setScreenInteractive(false)
                }
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                    sensorController.setScreenInteractive(true)
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = Prefs(this)
        ballController = AssistiveBallController(this, prefs)
        edgeController = EdgeStripController(this, prefs)
        popupController = GlassyPopupController(this, prefs)
        sensorController = SensorGestureController(this, prefs)

        lastOrientation = resources.configuration.orientation
        startForegroundCompat()
        prefs.sp.registerOnSharedPreferenceChangeListener(prefListener)
        applyConfig()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            prefs.serviceEnabled = false
            stopSelf()
            return START_NOT_STICKY
        }
        applyConfig()
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (newConfig.orientation != lastOrientation) {
            lastOrientation = newConfig.orientation
            if (::ballController.isInitialized) {
                popupController.dismiss()
                ballController.rebuild()
                edgeController.rebuild()
            }
        }
    }

    override fun onDestroy() {
        teardown()
        super.onDestroy()
    }

    fun toggleGlassyPopup() {
        if (::popupController.isInitialized && Settings.canDrawOverlays(this)) {
            popupController.toggle()
        }
    }

    fun dismissPopup() {
        if (::popupController.isInitialized) {
            popupController.dismiss()
        }
    }

    fun flashEdgePreview() {
        if (::edgeController.isInitialized) {
            edgeController.flashPreview()
        }
    }

    fun applyConfig() {
        if (!::prefs.isInitialized) return
        val canDraw = Settings.canDrawOverlays(this)
        if (canDraw) {
            ballController.rebuild()
            edgeController.rebuild()
        } else {
            popupController.dismiss()
            ballController.remove()
            edgeController.remove()
        }
        sensorController.applyConfig()
        updateScreenReceiver()
    }

    private fun startForegroundCompat() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_MIN
        ).apply {
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
            setSound(null, null)
        }
        nm.createNotificationChannel(channel)

        val openPi = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopPi = PendingIntent.getService(
            this,
            2,
            Intent(this, BackupKeysService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_volume)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(getString(R.string.notif_text))
            .setContentIntent(openPi)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, getString(R.string.notif_stop), stopPi).build())
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun updateScreenReceiver() {
        val needed = prefs.anySensorEnabled() || prefs.ballEnabled || prefs.edgeEnabled
        if (needed && !screenReceiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            registerReceiver(screenReceiver, filter)
            screenReceiverRegistered = true
        } else if (!needed && screenReceiverRegistered) {
            try {
                unregisterReceiver(screenReceiver)
            } catch (_: Throwable) {
            }
            screenReceiverRegistered = false
        }
    }

    private fun teardown() {
        if (::prefs.isInitialized) {
            prefs.sp.unregisterOnSharedPreferenceChangeListener(prefListener)
        }
        if (screenReceiverRegistered) {
            try {
                unregisterReceiver(screenReceiver)
            } catch (_: Throwable) {
            }
            screenReceiverRegistered = false
        }
        if (::popupController.isInitialized) popupController.dismiss()
        if (::ballController.isInitialized) ballController.remove()
        if (::edgeController.isInitialized) edgeController.remove()
        if (::sensorController.isInitialized) sensorController.release()
        if (instance === this) {
            instance = null
        }
    }

    companion object {
        private const val CHANNEL_ID = "backupkeys_overlay"
        private const val NOTIF_ID = 1001
        const val ACTION_STOP = "com.backupkeys.app.ACTION_STOP"

        @Volatile
        var instance: BackupKeysService? = null
            private set

        val isRunning: Boolean
            get() = instance != null

        fun start(context: Context) {
            val app = context.applicationContext
            val intent = Intent(app, BackupKeysService::class.java)
            app.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val app = context.applicationContext
            app.stopService(Intent(app, BackupKeysService::class.java))
        }
    }
}
