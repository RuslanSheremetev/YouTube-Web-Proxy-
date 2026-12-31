package com.example.ytproxy

import android.app.Service
import android.content.Intent
import android.net.VpnService
import android.os.ParcelFileDescriptor
import java.net.InetSocketAddress

class ProxyVpnService : VpnService() {
    private var tun: ParcelFileDescriptor? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            "START" -> startVpn()
            "STOP" -> stopVpn()
        }
        return START_STICKY
    }

    private fun startVpn() {
        if (tun != null) return
        val builder = Builder()
            .setSession("YT Proxy")
            .addAddress("10.0.0.2", 32)
            .addRoute("0.0.0.0", 0)
            .addDnsServer("8.8.8.8")
            .setMtu(1500)

        tun = builder.establish()

        // TODO: здесь запускаем hev-socks5-tunnel и локальный SOCKS5-прокси
        // Пока просто заглушка: TUN создан, трафик не проксируется.
    }

    private fun stopVpn() {
        tun?.close()
        tun = null
        stopSelf()
    }

    override fun onDestroy() {
        stopVpn()
        super.onDestroy()
    }
}
