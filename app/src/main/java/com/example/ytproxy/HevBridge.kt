package com.example.ytproxy

import android.content.Context
import java.io.File

object HevBridge {
    private var loaded = false
    private var tried = false
    private var nativeDir: String = ""

    private fun ensureLoaded() {
        if (tried) return
        tried = true
        try {
            System.loadLibrary("hev_jni")
            loaded = true
            LogStore.add("Hev", "hev_jni loaded")
        } catch (e: Throwable) {
            LogStore.add("Hev", "hev_jni load failed: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    external fun setNativeDir(dir: String)
    external fun lastError(): String
    external fun start(configPath: String, tunFd: Int): Int
    external fun stop()

    fun setNativeDirSafe(dir: String) {
        nativeDir = dir
        ensureLoaded()
        if (!loaded) return
        try { setNativeDir(dir) } catch (e: Throwable) {
            LogStore.add("Hev", "setNativeDir failed: ${e.message}")
        }
    }

    private fun writeConfig(ctx: Context, socks5Addr: String, socks5Port: Int): String {
        val f = File(ctx.filesDir, "hev-socks5-tunnel.conf")
        f.writeText(
            """
            tunnel:
              name: tun0
              mtu: 8500
              multi-queue: false
              ipv4: 172.19.0.1
              ipv6: 'fc00::1'
              icmp: 'off'
            socks5:
              port: $socks5Port
              address: $socks5Addr
              domain-address-type: unspec
              udp: 'udp'
            mapdns:
              address: 8.8.8.8
              port: 53
              network: 198.18.0.0
              netmask: 255.255.0.0
              cache-size: 10000
            """.trimIndent() + "\n"
        )
        LogStore.add("Hev", "wrote config ${f.absolutePath}")
        return f.absolutePath
    }

    fun startSafe(ctx: Context, addr: String, port: Int, fd: Int): Boolean {
        ensureLoaded()
        if (!loaded) {
            LogStore.add("Hev", "not loaded, skip start")
            return false
        }
        return try {
            val cfg = writeConfig(ctx, addr, port)
            val r = start(cfg, fd)
            LogStore.add("Hev", "start($cfg, fd=$fd) -> $r")
            if (r != 0) {
                val err = lastError()
                LogStore.add("Hev", "lastError=$err")
            }
            r == 0
        } catch (e: Throwable) {
            LogStore.add("Hev", "start failed: ${e.javaClass.simpleName}: ${e.message}")
            false
        }
    }

    fun stopSafe() {
        if (!loaded) return
        try {
            stop()
            LogStore.add("Hev", "stop")
        } catch (e: Throwable) {
            LogStore.add("Hev", "stop failed: ${e.javaClass.simpleName}: ${e.message}")
        }
    }
}
