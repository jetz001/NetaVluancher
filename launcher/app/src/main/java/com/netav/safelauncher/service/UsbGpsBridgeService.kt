package com.netav.safelauncher.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import com.netav.safelauncher.R
import com.netav.safelauncher.util.UsbGpsClient
import com.netav.safelauncher.util.UsbGpsUpdate

/**
 * Foreground Service keeping VK-162 USB GPS -> Android Mock Location Bridge alive
 * even when Organic Maps / Waze / YouTube is in the foreground on Android 9.
 * Strictly read-only GPS input — never touches vehicle CAN/ECU.
 */
class UsbGpsBridgeService : Service() {

    private lateinit var usbGpsClient: UsbGpsClient

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundNotification()
        usbGpsClient = UsbGpsClient(this)
        usbGpsClient.start { update ->
            lastUpdate = update
            uiListener?.invoke(update)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Re-deliver latest state immediately when MainActivity attaches
        lastUpdate?.let { uiListener?.invoke(it) }
        return START_STICKY
    }

    override fun onDestroy() {
        usbGpsClient.stop()
        super.onDestroy()
    }

    private fun startForegroundNotification() {
        val channelId = "netav_usb_gps_bridge"
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                channelId,
                "NetaV VK-162 GPS Bridge",
                NotificationManager.IMPORTANCE_LOW
            )
            nm.createNotificationChannel(ch)
        }
        val notif = Notification.Builder(this, channelId)
            .setContentTitle("NetaV VK-162 GPS Bridge")
            .setContentText("ส่งพิกัด GPS ต่อเนื่องให้ Organic Maps / Waze")
            .setSmallIcon(R.drawable.ic_gauge_lucide)
            .setOngoing(true)
            .build()
        startForeground(NOTIF_ID, notif)
    }

    companion object {
        private const val NOTIF_ID = 4103

        @Volatile
        var lastUpdate: UsbGpsUpdate? = null

        @Volatile
        var uiListener: ((UsbGpsUpdate) -> Unit)? = null

        fun start(context: Context) {
            val intent = Intent(context, UsbGpsBridgeService::class.java)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (_: Exception) {
            }
        }
    }
}
