package dev.bradonja.novacast.server

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dev.bradonja.novacast.MainActivity
import dev.bradonja.novacast.R

/**
 * Keeps the process and the Wi-Fi radio awake while the phone is serving or relaying a stream to
 * the TV. It runs only for that time: the controller stops it together with the server.
 *
 * This is the one place the app holds a wake lock — without it, a locked phone would stop
 * answering the TV mid-episode. Direct casts never start this service.
 */
class LocalServerService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        created = true
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Weiterleitung zum Fernseher", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Aktiv, solange das Handy einen Stream oder eine Datei an den Fernseher liefert."
                setShowBadge(false)
            },
        )
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_cast)
            .setContentTitle("NovaCast liefert an den Fernseher")
            .setContentText("Das Handy leitet den Stream weiter. Lass es eingeschaltet im WLAN.")
            .setContentIntent(open)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)

        wakeLock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "novacast:relay").apply {
            setReferenceCounted(false)
            acquire(MAX_HOLD_MS)
        }
        @Suppress("DEPRECATION")
        wifiLock = (applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
            .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "novacast:relay").apply {
                setReferenceCounted(false)
                acquire()
            }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // stop() may arrive before the system got around to creating the service.
        if (!wanted) stopSelf()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        created = false
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        runCatching { wifiLock?.takeIf { it.isHeld }?.release() }
        super.onDestroy()
    }

    companion object {
        @Volatile private var wanted = false
        @Volatile private var created = false

        fun start(context: Context) {
            wanted = true
            ContextCompat.startForegroundService(context, Intent(context, LocalServerService::class.java))
        }

        /**
         * Stopping a service that was requested but not yet created crashes the app on Android
         * ("did not then call startForeground"), so in that window the service stops itself.
         */
        fun stop(context: Context) {
            wanted = false
            if (created) context.stopService(Intent(context, LocalServerService::class.java))
        }

        private const val CHANNEL = "relay"
        private const val NOTIFICATION_ID = 4201

        /** Upper bound for one uninterrupted relay; the lock is released earlier when the cast ends. */
        private const val MAX_HOLD_MS = 6L * 60 * 60 * 1000
    }
}
