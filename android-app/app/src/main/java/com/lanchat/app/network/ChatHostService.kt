package com.lanchat.app.network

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
import androidx.core.app.NotificationCompat
import com.lanchat.app.HomeActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

class ChatHostService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var wifiLock: WifiManager.WifiLock? = null

    companion object {
        const val ACTION_START = "com.lanchat.app.START_HOST"
        const val ACTION_STOP = "com.lanchat.app.STOP_HOST"
        const val EXTRA_ROOM_NAME = "room_name"
        const val EXTRA_PORT = "port"
        private const val CHANNEL_ID = "chatlan_host_service"
        private const val NOTIF_ID = 2026
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        val roomName = intent?.getStringExtra(EXTRA_ROOM_NAME) ?: "ALL USER ROOM"
        val port = intent?.getIntExtra(EXTRA_PORT, 8080) ?: 8080

        createChannel()
        val pi = PendingIntent.getActivity(
            this,
            0,
            Intent(this, HomeActivity::class.java).apply { addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP) },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("Chat LAN Host Aktif")
            .setContentText("Server WiFi berjalan di latar belakang • ${UdpDiscovery.getLocalWifiIpAddress()}:$port")
            .setOngoing(true)
            .setContentIntent(pi)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, notification)
        }

        acquireWifiLock()

        if (ServerHolder.localServer == null) {
            val server = LocalChatServer(applicationContext, port)
            server.start(serviceScope, roomName)
            ServerHolder.localServer = server
        }

        return START_STICKY
    }

    private fun acquireWifiLock() {
        runCatching {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            if (wifiLock == null) {
                @Suppress("DEPRECATION")
                wifiLock = wm?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "chatlan_host_lock")?.apply {
                    setReferenceCounted(false)
                }
            }
            if (wifiLock?.isHeld == false) wifiLock?.acquire()
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHANNEL_ID, "Chat LAN Host Service", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        runCatching { if (wifiLock?.isHeld == true) wifiLock?.release() }
        ServerHolder.stopServer()
        serviceScope.cancel()
    }
}
