package com.example.ytproxy

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.net.InetAddress
import java.net.URLDecoder
import java.util.concurrent.TimeUnit

object HysBridge {
    private var proc: Process? = null

    private fun lib(ctx: Context) =
        File(ctx.applicationInfo.nativeLibraryDir, "libhys.so").absolutePath

    private fun home(ctx: Context) = File(ctx.filesDir, "hys-home").apply { mkdirs() }

    private fun esc(s: String) = s.replace("\\", "\\\\").replace("\"", "\\\"")

    private fun resolveHost(host: String): String {
        if (host.matches(Regex("[0-9]{1,3}(\\.[0-9]{1,3}){3}"))) return host
        for (doh in listOf("https://1.1.1.1/dns-query", "https://8.8.8.8/dns-query", "https://dns.google/resolve")) {
            try {
                val c = java.net.URL(doh + "?name=" + host + "&type=A")
                    .openConnection() as javax.net.ssl.HttpsURLConnection
                c.setRequestProperty("Accept", "application/dns-json")
                c.connectTimeout = 3000; c.readTimeout = 3000
                val ans = JSONObject(c.inputStream.bufferedReader().readText()).optJSONArray("Answer")
                if (ans != null) for (i in 0 until ans.length()) {
                    val e = ans.getJSONObject(i)
                    if (e.optInt("type") == 1) {
                        val ip = e.getString("data")
                        LogStore.add("Hys", "dns: " + host + " -> " + ip + " (doh)")
                        return ip
                    }
                }
            } catch (_: Exception) { }
        }
        try { return InetAddress.getByName(host).hostAddress ?: host } catch (_: Exception) { }
        return host
    }

    // hysteria2://pass@host:port/?sni=..&insecure=1&obfs=salamander&obfs-password=..&pinSHA256=..#name
    // ИЛИ готовый client YAML (начинается с server:)
    fun buildConfig(input: String): String {
        val raw = input.trim()
        if (raw.startsWith("server:") || raw.contains("\nserver:")) {
            return if (raw.contains("socks5:")) raw else raw + "\nsocks5:\n  listen: 127.0.0.1:1080\n"
        }
        val t = raw.filter { !it.isWhitespace() }
        var link = t
        if (link.startsWith("hysteria2://")) link = link.substring(12)
        else if (link.startsWith("hy2://")) link = link.substring(6)
        link = link.substringBefore('#')
        val at = link.indexOf('@')
        if (at < 0) throw IllegalArgumentException("no @ in link")
        val pass = URLDecoder.decode(link.substring(0, at), "UTF-8")
        val rest = link.substring(at + 1)
        val qm = rest.indexOf('?')
        val hostport = if (qm >= 0) rest.substring(0, qm) else rest
        val queryStr = if (qm >= 0) rest.substring(qm + 1) else ""
        val colon = hostport.lastIndexOf(':')
        val host = if (colon > 0) hostport.substring(0, colon) else hostport
        val port = if (colon > 0) hostport.substring(colon + 1).toIntOrNull() ?: 443 else 443
        val q = queryStr.split("&").mapNotNull {
            val kv = it.split("=", limit = 2)
            if (kv.size == 2) kv[0] to URLDecoder.decode(kv[1], "UTF-8") else null
        }.toMap()
        val sni = q["sni"] ?: host
        val insecure = q["insecure"] in listOf("1", "true")
        val pin = q["pinSHA256"] ?: ""
        val obfs = q["obfs"] ?: ""
        val obfsPass = q["obfs-password"] ?: q["obfsPassword"] ?: ""
        val ip = resolveHost(host)

        val sb = StringBuilder()
        sb.append("server: ").append(ip).append(':').append(port).append('\n')
        sb.append("auth: \"").append(esc(pass)).append("\"\n")
        if (obfs == "salamander") {
            sb.append("obfs:\n  type: salamander\n  salamander:\n    password: \"").append(esc(obfsPass)).append("\"\n")
        }
        sb.append("tls:\n  sni: ").append(sni).append("\n  insecure: ").append(insecure).append('\n')
        if (pin.isNotEmpty()) sb.append("  pinSHA256: ").append(pin).append('\n')
        sb.append("socks5:\n  listen: 127.0.0.1:1080\n")
        return sb.toString()
    }

    fun start(ctx: Context, input: String): Boolean = try {
        if (!File(lib(ctx)).exists()) throw IllegalStateException("libhys.so not in APK")
        val f = File(ctx.filesDir, "hys-config.yaml")
        f.writeText(buildConfig(input))
        val log = File(home(ctx), "client.log")
        if (log.exists()) log.delete()
        val pb = ProcessBuilder(lib(ctx), "client", "-c", f.absolutePath,
            "--disable-update-check", "--log-level", "debug")
        pb.environment()["HOME"] = home(ctx).absolutePath
        pb.redirectErrorStream(true)
        pb.redirectOutput(log)
        proc = pb.start()
        Thread.sleep(2000)
        val tail = if (log.exists()) log.readText().takeLast(500).replace('\n', ' ') else ""
        LogStore.add("Hys", "start: alive=" + (proc?.isAlive == true) + " log=" + tail)
        true
    } catch (e: Exception) {
        LogStore.add("Hys", "ERROR " + e.message); false
    }

    fun stop(ctx: Context) {
        try {
            proc?.let { if (it.isAlive) it.destroyForcibly() }
            proc = null
            try { ProcessBuilder("pkill", "-f", "libhys.so").start().waitFor(3, TimeUnit.SECONDS) } catch (_: Exception) { }
            val log = File(home(ctx), "client.log")
            if (log.exists()) LogStore.add("Hys", "tail: " + log.readText().takeLast(500).replace('\n', ' '))
            LogStore.add("Hys", "stopped")
        } catch (_: Exception) { }
    }
}
