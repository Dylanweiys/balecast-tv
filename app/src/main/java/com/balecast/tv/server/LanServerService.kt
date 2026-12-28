package com.balecast.tv.server

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.balecast.tv.BaleCastApp
import com.balecast.tv.R

class LanServerService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForeground(NOTIF_ID, buildNotification())
        bindAsync()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIF_ID, buildNotification())
        bindAsync()
        return START_STICKY
    }

    private fun bindAsync() {
        Thread({
            try {
                ensureStarted()
            } catch (_: Exception) {
            }
        }, "balecast-lan-bind").apply {
            isDaemon = true
            start()
        }
    }

    override fun onDestroy() {
        stopServer()
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                CHANNEL,
                getString(R.string.server_notification_channel),
                NotificationManager.IMPORTANCE_LOW
            )
            manager.createNotificationChannel(channel)
        }
        return NotificationCompat.Builder(this, CHANNEL)
            .setContentTitle(getString(R.string.server_notification_title))
            .setContentText(getString(R.string.server_notification_text))
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL = "balecast_lan"
        private const val NOTIF_ID = 8080

        @Volatile
        var server: LanHttpServer? = null
            private set

        @Volatile
        var port: Int = 8080
            private set

        @Synchronized
        fun ensureStarted() {
            if (server != null && (server?.boundPort ?: -1) > 0) return
            val coordinator = BaleCastApp.instance.coordinator
            val http = LanHttpServer(HttpRouter(coordinator))
            port = http.start()
            server = http
        }

        @Synchronized
        fun stopServer() {
            server?.stop()
            server = null
        }

        fun start(context: Context) {
            val intent = Intent(context, LanServerService::class.java)
            if (Build.VERSION.SDK_INT >= 26) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
