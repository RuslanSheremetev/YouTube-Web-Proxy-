package com.example.ytproxy

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.InetAddress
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

    // Парсинг БЕЗ java.net.URI (он теряет userInfo на ссылках с %2F в query)
    private fun parseLink(input: String): Map<String, String> {
        var link = input.trim().filter { !it.isWhitespace() }
        if (link.startsWith("vless://")) link = link.substring(8)

        // fragment может содержать UUID (#uuid) или имя (#name)
        val frag = link.substringAfter('#', "")
        link = link.substringBefore('#')

        // uuid@host:port?...
        val at = link.indexOf('@')
        if (at < 0) {
            LogStore.add("Vless", "no @ in link: " + input.take(60))
            throw IllegalArgumentException("no @ in link")
        }
        var uuid = link.substring(0, at).trim()
        if (uuid.isEmpty()) {
            uuid = URLDecoder.decode(frag, "UTF-8").trim()
        }
        if (uuid.isEmpty() || !uuid.matches(Regex("[0-9a-fA-F-]{36}"))) {
            LogStore.add("Vless", "BAD UUID=[" + uuid + "] input=" + input.take(80))
            throw IllegalArgumentException("invalid UUID: [" + uuid + "]")
        }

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

        LogStore.add("Vless", "parsed uuid=[" + uuid + "] host=" + host + " port=" + port)
        return mapOf(
            "uuid" to uuid,
            "host" to host,
            "port" to port.toString(),
            "type" to (q["type"] ?: "xhttp"),
            "security" to (q["security"] ?: "tls"),
            "sni" to (q["sni"] ?: host),
            "fp" to (q["fp"] ?: "chrome"),
            "pbk" to (q["pbk"] ?: ""),
            "sid" to (q["sid"] ?: ""),
            "spx" to (q["spx"] ?: ""),
            "path" to (q["path"] ?: "/"),
            "hostHeader" to (q["host"] ?: (q["sni"] ?: host)),
            "mode" to (q["mode"] ?: "auto"),
            "alpn" to (q["alpn"] ?: "h2")
        )
    }

    fun buildConfig(input: String): String {
        val t = input.trim().filter { !it.isWhitespace() }
        if (t.startsWith("{")) {
            val o = JSONObject(t)
            val inbound = JSONObject()
                .put("port", 1080).put("listen", "127.0.0.1")
                .put("protocol", "socks")
                .put("settings", JSONObject().put("udp", false))
            o.put("inbounds", JSONArray().put(inbound))
            return o.toString()
        }

        val p = parseLink(t)
        val uuid = p["uuid"]!!
        val host = p["host"]!!
        val port = p["port"]!!.toInt()
        val type = p["type"]!!
        val security = p["security"]!!
        val sni = p["sni"]!!
        val fp = p["fp"]!!
        val pbk = p["pbk"]!!
        val sid = p["sid"]!!
        val spx = p["spx"]!!
        val path = p["path"]!!
        val hhost = p["hostHeader"]!!
        val mode = p["mode"]!!
        val alpn = p["alpn"]!!

        val ip = resolveHost(host)

        val settings = JSONObject()
            .put("address", ip)
            .put("port", port)
            .put("id", uuid)
            .put("encryption", "none")
        if (type == "tcp") settings.put("flow", "xtls-rprx-vision")

        val stream = JSONObject()
            .put("network", type)
            .put("security", security)

        if (security == "reality") {
            val reality = JSONObject()
                .put("serverName", sni)
                .put("fingerprint", fp)
                .put("publicKey", pbk)
                .put("shortId", sid)
            if (spx.isNotEmpty()) reality.put("spiderX", spx)
            stream.put("realitySettings", reality)
        } else if (security == "tls") {
            val alpnArr = JSONArray()
            alpn.split(",").forEach { a -> alpnArr.put(a.trim()) }
            stream.put("tlsSettings", JSONObject()
                .put("serverName", sni)
                .put("fingerprint", fp)
                .put("alpn", alpnArr))
        }

        if (type == "xhttp") {
            stream.put("xhttpSettings", JSONObject()
                .put("path", path)
                .put("host", hhost)
                .put("mode", mode))
        } else if (type == "ws") {
            stream.put("wsSettings", JSONObject()
                .put("path", path)
                .put("headers", JSONObject().put("Host", hhost)))
        }

        val outbound = JSONObject()
            .put("protocol", "vless")
            .put("settings", settings)
            .put("streamSettings", stream)

        val inbound = JSONObject()
            .put("port", 1080)
            .put("listen", "127.0.0.1")
            .put("protocol", "socks")
            .put("settings", JSONObject().put("udp", false))

        return JSONObject()
            .put("log", JSONObject().put("loglevel", "debug"))
            .put("inbounds", JSONArray().put(inbound))
            .put("outbounds", JSONArray().put(outbound))
            .toString()
    }

    fun start(ctx: Context, input: String): Boolean {
        return try {
            val f = File(ctx.filesDir, "vless-config.json")
            LogStore.add("Vless", "input=" + input.take(100))
            if (input.isBlank()) {
                LogStore.add("Vless", "ERROR: vless_config is empty")
                return false
            }
            val cfg = buildConfig(input)
            LogStore.add("Vless", "config=" + cfg)
            f.writeText(cfg)
            LogStore.add("Vless", "file_full=" + f.readText())
            val log = File(home(ctx), "client.log")
            if (log.exists()) log.delete()
            val pb = ProcessBuilder(lib(ctx), "run", "-c", f.absolutePath)
            pb.environment()["HOME"] = home(ctx).absolutePath
            pb.redirectErrorStream(true)
            pb.redirectOutput(log)
            proc = pb.start()
            Thread.sleep(2500)
            val tail = if (log.exists()) log.readText().takeLast(3000).replace('\n', ' ') else ""
            LogStore.add("Vless", "start: alive=" + (proc?.isAlive == true) + " log=" + tail)
            true
        } catch (e: Exception) {
            LogStore.add("Vless", "ERROR " + e.message)
            false
        }
    }

    fun stop(ctx: Context) {
        try {
            proc?.let { if (it.isAlive) it.destroyForcibly() }
            proc = null
            try { ProcessBuilder("pkill", "-f", "libxray.so").start().waitFor(3, TimeUnit.SECONDS) } catch (_: Exception) { }
            val lg = File(home(ctx), "client.log")
            if (lg.exists()) LogStore.add("Vless", "tail: " + lg.readText().takeLast(700).replace('\n', ' '))
            LogStore.add("Vless", "stopped")
        } catch (_: Exception) { }
    }
}
