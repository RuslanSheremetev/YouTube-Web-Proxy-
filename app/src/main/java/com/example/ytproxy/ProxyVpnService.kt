package com.example.ytproxy

import android.content.Intent
import android.net.VpnService
import android.os.ParcelFileDescriptor

class ProxyVpnService : VpnService() {
    private var tun: ParcelFileDescriptor? = null
    private val socks = LocalSocks5Server()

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

        socks.start()
        val fd = tun!!.fd
        HevBridge.start("127.0.0.1", 1080, fd)
    }

    private fun stopVpn() {
        HevBridge.stop()
        socks.stop()
        tun?.close()
        tun = null
        stopSelf()
    }

    override fun onDestroy() {
        stopVpn()
        super.onDestroy()
    }
}
