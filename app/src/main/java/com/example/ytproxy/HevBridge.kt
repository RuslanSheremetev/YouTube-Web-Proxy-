package com.example.ytproxy

object HevBridge {
    private var loaded = false
    private var tried = false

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

    external fun setDirs(filesDir: String, nativeDir: String)
    external fun start(socks5Addr: String, socks5Port: Int, tunFd: Int): Int
    external fun stop()

    fun setDirsSafe(filesDir: String, nativeDir: String) {
        ensureLoaded()
        if (!loaded) return
        try { setDirs(filesDir, nativeDir) } catch (e: Throwable) {
            LogStore.add("Hev", "setDirs failed: ${e.message}")
        }
    }

    fun startSafe(addr: String, port: Int, fd: Int): Boolean {
        ensureLoaded()
        if (!loaded) {
            LogStore.add("Hev", "not loaded, skip start")
            return false
        }
        return try {
            val r = start(addr, port, fd)
            LogStore.add("Hev", "start($addr:$port, fd=$fd) -> $r")
            if (r != 0) LogStore.add("Hev", "error code: $r")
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
