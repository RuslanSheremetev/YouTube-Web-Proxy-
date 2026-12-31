package com.example.ytproxy

object HevBridge {
    init {
        System.loadLibrary("hev-socks5-tunnel")
        System.loadLibrary("hev_jni")
    }

    external fun start(socks5Addr: String, socks5Port: Int, tunFd: Int): Int
    external fun stop()

    fun startSafe(addr: String, port: Int, fd: Int): Boolean {
        return try {
            val r = start(addr, port, fd)
            LogStore.add("Hev", "start($addr:$port, fd=$fd) -> $r")
            r == 0
        } catch (e: Throwable) {
            LogStore.add("Hev", "start failed: ${e.message}")
            false
        }
    }

    fun stopSafe() {
        try {
            stop()
            LogStore.add("Hev", "stop")
        } catch (e: Throwable) {
            LogStore.add("Hev", "stop failed: ${e.message}")
        }
    }
}
