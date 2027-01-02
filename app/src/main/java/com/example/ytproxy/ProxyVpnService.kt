package com.example.ytproxy

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat

class ProxyVpnService : VpnService() {
    private var tun: ParcelFileDescriptor? = null
    private val socks = LocalSocks5Server(this)

    override fun onCreate() {
        super.onCreate()
        try {
            createNotificationChannel()
            LogStore.add("Vpn", "service created")
        } catch (e: Throwable) {
            LogStore.add("Vpn", "onCreate crash: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel("ytproxy", "YT Proxy", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(ch)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        LogStore.add("Vpn", "onStartCommand: ${intent?.action}")
        try {
            when (intent?.action) {
                "START" -> startVpnSafe()
                "STOP" -> stopVpn()
            }
        } catch (e: Throwable) {
            LogStore.add("Vpn", "onStartCommand crash: ${e.javaClass.simpleName}: ${e.message}")
        }
        return START_STICKY
    }

    private fun startForegroundSafe() {
        val n = NotificationCompat.Builder(this, "ytproxy")
            .setContentTitle("YT Proxy")
            .setContentText("Connected")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, n)
        }
    }

    private fun startVpnSafe() {
        try { startVpn() } catch (e: Throwable) {
            LogStore.add("Vpn", "startVpn crash: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    private fun startVpn() {
        if (tun != null) return
        LogStore.add("Vpn", "startVpn")
        // Android по умолчанию запрещает сеть на main-потоке (NetworkOnMainThreadException):
        // из-за этого падали LocalSocket.accept (AWG) и ВСЕ DNS-резолверы (VLESS/mieru)
        try {
            android.os.StrictMode.setThreadPolicy(
                android.os.StrictMode.ThreadPolicy.Builder().permitNetwork().build())
        } catch (_: Exception) {}

        val allowedApps = getSharedPreferences("ytproxy", MODE_PRIVATE)
            .getStringSet("allowed_apps", emptySet()) ?: emptySet()
        
        val awgPrefs = getSharedPreferences("ytproxy", MODE_PRIVATE)
        val trEarly = awgPrefs.getString("transport", "tls") ?: "tls"
        val awgConf = awgPrefs.getString("awg_config", "") ?: ""
        val builder = Builder().setSession("YT Proxy")
        if (trEarly == "awg") {
            val addr = AwgBridge.confValue(awgConf, "Address").substringBefore(',').trim()
            val aip = addr.substringBefore('/')
            val pfx = addr.substringAfter('/', "32").toIntOrNull() ?: 32
            builder.addAddress(if (aip.isNotEmpty()) aip else "10.0.0.2", pfx)
            val dns = AwgBridge.confValue(awgConf, "DNS").substringBefore(',').trim()
            builder.addDnsServer(if (dns.isNotEmpty()) dns else "8.8.8.8")
            builder.setMtu(AwgBridge.confValue(awgConf, "MTU").toIntOrNull() ?: 1280)
        } else {
            builder.addAddress("10.0.0.2", 32).addDnsServer("8.8.8.8").setMtu(1500)
        }

        // Маршрут всегда: пустой список = проксировать ВСЁ
        builder.addRoute("0.0.0.0", 0)
        if (allowedApps.isNotEmpty()) {
            allowedApps.forEach { pkg ->
                try { builder.addAllowedApplication(pkg) } catch (_: Exception) {}
            }
        } else {
            // Весь трафик, кроме самого приложения (иначе петля upstream-сокета)
            try { builder.addDisallowedApplication(packageName) } catch (_: Exception) {}
        }
        LogStore.add("Vpn", if (allowedApps.isEmpty()) "mode=ALL" else "mode=per-app(${allowedApps.size})")

        tun = builder.establish()
        if (tun == null) {
            LogStore.add("Vpn", "TUN establish failed")
            stopSelf()
            return
        }
        LogStore.add("Vpn", "TUN established fd=${tun!!.fd}")

        startForegroundSafe()
        val trPrefs = getSharedPreferences("ytproxy", MODE_PRIVATE)
        val transport = trPrefs.getString("transport", "tls") ?: "tls"
        if (transport == "mieru") {
            try { socks.stop() } catch (_: Exception) {}
            NaiveBridge.stop(this)
            VlessBridge.stop(this)
            MieruBridge.stop(this)
            AwgBridge.stop(this)
            ByeDpiBridge.stop(this)
            HysBridge.stop(this)
            MieruBridge.start(this, trPrefs.getString("mieru_config", "") ?: "")
        } else if (transport == "naive") {
            try { socks.stop() } catch (_: Exception) {}
            MieruBridge.stop(this)
            AwgBridge.stop(this)
            ByeDpiBridge.stop(this)
            HysBridge.stop(this)
            VlessBridge.stop(this)
            NaiveBridge.stop(this)
            NaiveBridge.start(this, trPrefs.getString("naive_config", "") ?: "")
        } else if (transport == "vless") {
            try { socks.stop() } catch (_: Exception) {}
            MieruBridge.stop(this)
            AwgBridge.stop(this)
            ByeDpiBridge.stop(this)
            HysBridge.stop(this)
            NaiveBridge.stop(this)
            VlessBridge.stop(this)
            val vlessCfg = trPrefs.getString("vless_config", "") ?: ""
            LogStore.add("Vpn", "vless_config len=" + vlessCfg.length + " head=" + vlessCfg.take(50))
            VlessBridge.start(this, vlessCfg)
        } else if (transport == "awg") {
            try { socks.stop() } catch (_: Exception) {}
            MieruBridge.stop(this)
            NaiveBridge.stop(this)
            VlessBridge.stop(this)
            AwgBridge.stop(this)
            ByeDpiBridge.stop(this)
            HysBridge.stop(this)
            try { android.system.Os.fcntlInt(tun!!.fileDescriptor, android.system.OsConstants.F_SETFD, 0) } catch (_: Exception) {}
            AwgBridge.start(this, tun!!, trPrefs.getString("awg_config", "") ?: "")
        } else if (transport == "hys") {
            try { socks.stop() } catch (_: Exception) {}
            MieruBridge.stop(this)
            NaiveBridge.stop(this)
            VlessBridge.stop(this)
            AwgBridge.stop(this)
            ByeDpiBridge.stop(this)
            HysBridge.stop(this)
            HysBridge.start(this, trPrefs.getString("hys_config", "") ?: "")
        } else if (transport == "byedpi") {
            try { socks.stop() } catch (_: Exception) {}
            MieruBridge.stop(this)
            AwgBridge.stop(this)
            NaiveBridge.stop(this)
            VlessBridge.stop(this)
            ByeDpiBridge.stop(this)
            HysBridge.stop(this)
            ByeDpiBridge.start(this, trPrefs.getString("byedpi_config", "") ?: "")
        } else {
            MieruBridge.stop(this)
            AwgBridge.stop(this)
            ByeDpiBridge.stop(this)
            HysBridge.stop(this)
            NaiveBridge.stop(this)
            VlessBridge.stop(this)
            socks.start()
        }

        if (transport == "awg") {
            LogStore.add("Vpn", "connected")
            return
        }

        val ndir = applicationInfo.nativeLibraryDir
        LogStore.add("Vpn", "nativeLibraryDir=$ndir")

        HevBridge.setNativeDirSafe(applicationInfo.nativeLibraryDir)
        val ok = HevBridge.startSafe(this, "127.0.0.1", 1080, tun!!.fd)
        if (!ok) {
            LogStore.add("Vpn", "hev start failed")
            stopVpn()
        } else {
            LogStore.add("Vpn", "connected")
        }
    }

    private fun stopVpn() {
        LogStore.add("Vpn", "stopVpn")
        try { HevBridge.stopSafe() } catch (_: Throwable) {}
        AwgBridge.stop(this)
        ByeDpiBridge.stop(this)
        HysBridge.stop(this)
        try { socks.stop() } catch (_: Throwable) {}
        try { tun?.close() } catch (_: Throwable) {}
        tun = null
        stopForeground(true)
        stopSelf()
    }

    override fun onDestroy() {
        stopVpn()
        super.onDestroy()
    }
}
