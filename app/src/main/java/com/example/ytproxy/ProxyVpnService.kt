package com.example.ytproxy

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor

class ProxyVpnService : VpnService() {
    private var tun: ParcelFileDescriptor? = null
    private val socks = LocalSocks5Server()

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel("ytproxy", "YT Proxy", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(ch)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            "START" -> startVpn()
            "STOP" -> stopVpn()
        }
        return START_STICKY
    }

    private fun startForegroundSafe() {
        val n = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, "ytproxy")
                .setContentTitle("YT Proxy")
                .setContentText("Connected")
                .setSmallIcon(android.R.drawable.stat_sys_tunnel)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setContentTitle("YT Proxy")
                .setContentText("Connected")
                .setSmallIcon(android.R.drawable.stat_sys_tunnel)
                .build()
        }
        startForeground(1, n)
    }

    private fun startVpn() {
        if (tun != null) return
        LogStore.add("Vpn", "startVpn")

        val builder = Builder()
            .setSession("YT Proxy")
            .addAddress("10.0.0.2", 32)
            .addRoute("0.0.0.0", 0)
            .addDnsServer("8.8.8.8")
            .setMtu(1500)

        tun = builder.establish()
        if (tun == null) {
            LogStore.add("Vpn", "TUN establish failed")
            stopSelf()
            return
        }

        startForegroundSafe()
        socks.start()
        val ok = HevBridge.startSafe("127.0.0.1", 1080, tun!!.fd)
        if (!ok) {
            LogStore.add("Vpn", "hev start failed")
            stopVpn()
        } else {
            LogStore.add("Vpn", "connected")
        }
    }

    private fun stopVpn() {
        LogStore.add("Vpn", "stopVpn")
        HevBridge.stopSafe()
        socks.stop()
        tun?.close()
        tun = null
        stopForeground(true)
        stopSelf()
    }

    override fun onDestroy() {
        stopVpn()
        super.onDestroy()
    }
}
