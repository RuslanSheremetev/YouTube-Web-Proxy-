package com.example.ytproxy

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.net.InetAddress
import java.net.URI
import java.util.concurrent.TimeUnit

object NaiveBridge {
    private var proc: Process? = null

    private fun lib(ctx: Context) =
        File(ctx.applicationInfo.nativeLibraryDir, "libnaive.so").absolutePath

    private fun home(ctx: Context) = File(ctx.filesDir, "naive-home").apply { mkdirs() }

    private fun resolveHost(host: String): String {
        if (host.matches(Regex("[0-9]{1,3}(\\.[0-9]{1,3}){3}"))) return host
        for (doh in listOf(
            "https://1.1.1.1/dns-query",
            "https://8.8.8.8/dns-query",
            "https://dns.google/resolve"
        )) {
            try {
                val c = java.net.URL(doh + "?name=" + host + "&type=A")
                    .openConnection() as javax.net.ssl.HttpsURLConnection
                c.setRequestProperty("Accept", "application/dns-json")
                c.connectTimeout = 3000
                c.readTimeout = 3000
                val ans = JSONObject(c.inputStream.bufferedReader().readText()).optJSONArray("Answer")
                if (ans != null) for (i in 0 until ans.length()) {
                    val e = ans.getJSONObject(i)
                    if (e.optInt("type") == 1) {
                        val ip = e.getString("data")
                        LogStore.add("Naive", "dns: " + host + " -> " + ip)
                        return ip
                    }
                }
            } catch (_: Exception) { }
        }
        try { return InetAddress.getByName(host).hostAddress ?: host } catch (_: Exception) { }
        return host
    }

    // https://user:pass@host:port#name  |  naive+https://...  |  готовый JSON
    fun buildConfig(input: String): String {
        val t = input.trim()
        if (t.startsWith("{")) {
            val o = JSONObject(t)
            o.put("listen", "socks://127.0.0.1:1080")
            return o.toString()
        }
        var link = t
        if (link.startsWith("naive+")) link = link.substring(6)
        val u = URI(link)
        val host = u.host ?: throw IllegalArgumentException("no host in link")
        val port = if (u.port > 0) u.port else 443
        val ip = resolveHost(host)
        val o = JSONObject()
        o.put("listen", "socks://127.0.0.1:1080")
        o.put("proxy", "https://" + (u.userInfo ?: "") + "@" + host + ":" + port)
        if (ip != host) o.put("host-resolver-rules", "MAP $host $ip")
        o.put("log", "")
        return o.toString()
    }

    fun start(ctx: Context, input: String): Boolean = try {
        val f = File(ctx.filesDir, "naive-config.json")
        f.writeText(buildConfig(input))
        val log = File(home(ctx), "client.log")
        if (log.exists()) log.delete()
        val pb = ProcessBuilder(lib(ctx), f.absolutePath)
        pb.environment()["HOME"] = home(ctx).absolutePath
        pb.redirectErrorStream(true)
        pb.redirectOutput(log)
        proc = pb.start()
        Thread.sleep(1500)
        val tail = if (log.exists()) log.readText().takeLast(200).replace('\n', ' ') else ""
        LogStore.add("Naive", "start: alive=" + (proc?.isAlive == true) + " log=" + tail)
        true
    } catch (e: Exception) {
        LogStore.add("Naive", "ERROR " + e.message); false
    }

    fun stop(ctx: Context) {
        try {
            proc?.let { if (it.isAlive) it.destroyForcibly() }
            proc = null
            try { ProcessBuilder("pkill", "-f", "libnaive.so").start().waitFor(3, TimeUnit.SECONDS) } catch (_: Exception) { }
            LogStore.add("Naive", "stopped")
        } catch (_: Exception) { }
    }
}
