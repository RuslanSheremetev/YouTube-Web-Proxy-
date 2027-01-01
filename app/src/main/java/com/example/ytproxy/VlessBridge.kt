package com.example.ytproxy

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.InetAddress
import java.net.URI
import java.net.URLDecoder
import java.util.concurrent.TimeUnit

object VlessBridge {
    private var proc: Process? = null

    private fun lib(ctx: Context) =
        File(ctx.applicationInfo.nativeLibraryDir, "libxray.so").absolutePath

    private fun home(ctx: Context) = File(ctx.filesDir, "vless-home").apply { mkdirs() }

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
                        LogStore.add("Vless", "dns: " + host + " -> " + ip)
                        return ip
                    }
                }
            } catch (_: Exception) { }
        }
        try { return InetAddress.getByName(host).hostAddress ?: host } catch (_: Exception) { }
        return host
    }

    // vless://uuid@host:port?type=xhttp&security=reality&sni=..&fp=..&pbk=..&sid=..&path=..&host=..&mode=..#name
    fun buildConfig(input: String): String {
        val t = input.trim()
        if (t.startsWith("{")) {
            val o = JSONObject(t)
            val inbound = JSONObject()
                .put("port", 1080).put("listen", "127.0.0.1")
                .put("protocol", "socks")
                .put("settings", JSONObject().put("udp", false))
            o.put("inbounds", JSONArray().put(inbound))
            return o.toString()
        }
        var link = t
        if (link.startsWith("vless://")) link = link.substring(8)
        link = link.substringBefore('#')
        val u = URI("vless://" + link)
        val uuid = u.userInfo ?: throw IllegalArgumentException("no uuid in link")
        val host = u.host ?: throw IllegalArgumentException("no host in link")
        val port = if (u.port > 0) u.port else 443
        val q = (u.rawQuery ?: "").split("&").mapNotNull {
            val kv = it.split("=", limit = 2)
            if (kv.size == 2) kv[0] to URLDecoder.decode(kv[1], "UTF-8") else null
        }.toMap()
        val type = q["type"] ?: "xhttp"
        val security = q["security"] ?: "reality"
        val sni = q["sni"] ?: host
        val fp = q["fp"] ?: "chrome"
        val pbk = q["pbk"] ?: ""
        val sid = q["sid"] ?: ""
        val spx = q["spx"] ?: ""
        val path = q["path"] ?: "/"
        val hhost = q["host"] ?: sni
        val mode = q["mode"] ?: "stream-auto"
        val ip = resolveHost(host)

        val user = JSONObject().put("id", uuid).put("encryption", "none")
        val vnext = JSONObject().put("address", ip).put("port", port)
            .put("users", JSONArray().put(user))
        val settings = JSONObject().put("vnext", JSONArray().put(vnext))
        val stream = JSONObject().put("network", type).put("security", security)
        if (security == "reality") {
            val reality = JSONObject()
                .put("serverName", sni).put("fingerprint", fp)
                .put("publicKey", pbk).put("shortId", sid)
            if (spx.isNotEmpty()) reality.put("spiderX", spx)
            stream.put("realitySettings", reality)
        }
        if (type == "xhttp") {
            stream.put("xhttpSettings", JSONObject()
                .put("path", path).put("host", hhost).put("mode", mode))
        } else if (type == "ws") {
            stream.put("wsSettings", JSONObject()
                .put("path", path)
                .put("headers", JSONObject().put("Host", hhost)))
        }
        val outbound = JSONObject().put("protocol", "vless")
            .put("settings", settings).put("streamSettings", stream)
        val inbound = JSONObject()
            .put("port", 1080).put("listen", "127.0.0.1")
            .put("protocol", "socks")
            .put("settings", JSONObject().put("udp", false))
        return JSONObject()
            .put("log", JSONObject().put("loglevel", "warning"))
            .put("inbounds", JSONArray().put(inbound))
            .put("outbounds", JSONArray().put(outbound))
            .toString()
    }

    fun start(ctx: Context, input: String): Boolean = try {
        val f = File(ctx.filesDir, "vless-config.json")
        f.writeText(buildConfig(input))
        val log = File(home(ctx), "client.log")
        if (log.exists()) log.delete()
        val pb = ProcessBuilder(lib(ctx), "run", "-c", f.absolutePath)
        pb.environment()["HOME"] = home(ctx).absolutePath
        pb.redirectErrorStream(true)
        pb.redirectOutput(log)
        proc = pb.start()
        Thread.sleep(1500)
        val tail = if (log.exists()) log.readText().takeLast(200).replace('\n', ' ') else ""
        LogStore.add("Vless", "start: alive=" + (proc?.isAlive == true) + " log=" + tail)
        true
    } catch (e: Exception) {
        LogStore.add("Vless", "ERROR " + e.message); false
    }

    fun stop(ctx: Context) {
        try {
            proc?.let { if (it.isAlive) it.destroyForcibly() }
            proc = null
            try { ProcessBuilder("pkill", "-f", "libxray.so").start().waitFor(3, TimeUnit.SECONDS) } catch (_: Exception) { }
            LogStore.add("Vless", "stopped")
        } catch (_: Exception) { }
    }
}
