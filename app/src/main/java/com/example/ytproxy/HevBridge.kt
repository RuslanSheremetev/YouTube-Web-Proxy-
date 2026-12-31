package com.example.ytproxy

object HevBridge {
    private var loaded = false

    init {
        try {
            System.loadLibrary("hev-socks5-tunnel")
            LogStore.add("Hev", "hev-socks5-tunnel loaded")
        } catch (e: Throwable) {
            LogStore.add("Hev", "hev-socks5-tunnel load failed: ${e.javaClass.simpleName}: ${e.message}")
        }
        try {
            System.loadLibrary("hev_jni")
            loaded = true
            LogStore.add("Hev", "hev_jni loaded")
        } catch (e: Throwable) {
            LogStore.add("Hev", "hev_jni load failed: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    external fun start(socks5Addr: String, socks5Port: Int, tunFd: Int): Int
    external fun stop()

    fun startSafe(addr: String, port: Int, fd: Int): Boolean {
        if (!loaded) {
            LogStore.add("Hev", "not loaded, skip start")
            return false
        }
        return try {
            val r = start(addr, port, fd)
            LogStore.add("Hev", "start($addr:$port, fd=$fd) -> $r")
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
