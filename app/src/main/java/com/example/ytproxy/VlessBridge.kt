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

    private fun udpDns(host: String, server: String): String? = try {
        val id = java.util.Random().nextInt(0xFFFF)
        val bos = java.io.ByteArrayOutputStream()
        bos.write(byteArrayOf((id shr 8).toByte(), id.toByte(), 1, 0, 0, 1, 0, 0, 0, 0, 0, 0))
        for (part in host.split('.')) { bos.write(part.length); bos.write(part.toByteArray()) }
        bos.write(0); bos.write(byteArrayOf(0, 1, 0, 1))
        val q = bos.toByteArray()
        val ds = java.net.DatagramSocket()
        ds.soTimeout = 2500
        ds.send(java.net.DatagramPacket(q, q.size, InetAddress.getByName(server), 53))
        val buf = ByteArray(1500)
        ds.receive(java.net.DatagramPacket(buf, buf.size))
        ds.close()
        var i = 12
        while (buf[i].toInt() != 0) i += buf[i].toInt() + 1
        i += 5
        val ancount = ((buf[6].toInt() and 0xFF) shl 8) or (buf[7].toInt() and 0xFF)
        var res: String? = null
        var n = 0
        while (n < ancount && res == null) {
            if (buf[i].toInt() and 0xC0 == 0xC0) i += 2
            else { while (buf[i].toInt() != 0) i += buf[i].toInt() + 1; i++ }
            val type = ((buf[i].toInt() and 0xFF) shl 8) or (buf[i + 1].toInt() and 0xFF)
            i += 8
            val rdlen = ((buf[i].toInt() and 0xFF) shl 8) or (buf[i + 1].toInt() and 0xFF)
            i += 2
            if (type == 1 && rdlen == 4)
                res = "${buf[i].toInt() and 0xFF}.${buf[i+1].toInt() and 0xFF}.${buf[i+2].toInt() and 0xFF}.${buf[i+3].toInt() and 0xFF}"
            i += rdlen; n++
        }
        res
    } catch (_: Exception) { null }

    private fun resolveHost(host: String): String {
        if (host.matches(Regex("[0-9]{1,3}(\\.[0-9]{1,3}){3}"))) return host
        for (doh in listOf("https://1.1.1.1/dns-query", "https://8.8.8.8/dns-query", "https://dns.google/resolve")) {
            try {
                val c = java.net.URL(doh + "?name=" + host + "&type=A")
                    .openConnection() as javax.net.ssl.HttpsURLConnection
                c.setRequestProperty("Accept", "application/dns-json")
                c.connectTimeout = 2500; c.readTimeout = 2500
                val ans = JSONObject(c.inputStream.bufferedReader().readText()).optJSONArray("Answer")
                if (ans != null) for (i in 0 until ans.length()) {
                    val e = ans.getJSONObject(i)
                    if (e.optInt("type") == 1) {
                        val ip = e.getString("data")
                        LogStore.add("Vless", "dns: $host -> $ip (doh)")
                        return ip
                    }
                }
            } catch (_: Exception) { }
        }
        for (s in listOf("8.8.8.8", "1.1.1.1", "77.88.8.8")) {
            udpDns(host, s)?.let { LogStore.add("Vless", "dns: $host -> $it (udp $s)"); return it }
        }
        try {
            val ip = InetAddress.getByName(host).hostAddress
            if (ip != null) { LogStore.add("Vless", "dns: $host -> $ip (system)"); return ip }
        } catch (_: Exception) { }
        LogStore.add("Vless", "dns: all failed for $host")
        return host
    }

    fun buildConfig(input: String): String {
        val t = input.trim().filter { !it.isWhitespace() }
        LogStore.add("Vless", "input=" + t.take(120))
        if (t.startsWith("{")) {
            val o = JSONObject(t)
            o.put("inbounds", JSONArray().put(JSONObject()
                .put("port", 1080).put("listen", "127.0.0.1")
                .put("protocol", "socks")
                .put("settings", JSONObject().put("udp", false))))
            return o.toString()
        }
        var link = t
        if (link.startsWith("vless://")) link = link.substring(8)
        val frag = link.substringAfter('#', "")
        link = link.substringBefore('#')
        val at = link.indexOf('@')
        if (at < 0) throw IllegalArgumentException("no @ in link")
        var uuid = link.substring(0, at).trim()
        if (uuid.isEmpty()) uuid = URLDecoder.decode(frag, "UTF-8").trim()
        if (!uuid.matches(Regex("[0-9a-fA-F-]{36}"))) {
            LogStore.add("Vless", "BAD UUID=[" + uuid + "]")
            throw IllegalArgumentException("invalid UUID")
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
        val type = q["type"] ?: "xhttp"
        val security = q["security"] ?: "tls"
        val sni = q["sni"] ?: host
        val fp = q["fp"] ?: "chrome"
        val path = q["path"] ?: "/"
        val hhost = q["host"] ?: sni
        val mode = q["mode"] ?: "auto"
        val ip = resolveHost(host)
        LogStore.add("Vless", "parsed uuid=[$uuid] host=$host ip=$ip port=$port")

        val settings = JSONObject()
            .put("address", ip).put("port", port)
            .put("id", uuid).put("encryption", "none")
        val stream = JSONObject().put("network", type).put("security", security)
        if (security == "reality") {
            val r = JSONObject().put("serverName", sni).put("fingerprint", fp)
                .put("publicKey", q["pbk"] ?: "").put("shortId", q["sid"] ?: "")
            if ((q["spx"] ?: "").isNotEmpty()) r.put("spiderX", q["spx"])
            stream.put("realitySettings", r)
        } else if (security == "tls") {
            val alpnArr = JSONArray()
            (q["alpn"] ?: "h2").split(",").forEach { alpnArr.put(it.trim()) }
            stream.put("tlsSettings", JSONObject()
                .put("serverName", sni).put("fingerprint", fp).put("alpn", alpnArr))
        }
        if (type == "xhttp") {
            stream.put("xhttpSettings", JSONObject().put("path", path).put("host", hhost).put("mode", mode))
        } else if (type == "ws") {
            stream.put("wsSettings", JSONObject().put("path", path)
                .put("headers", JSONObject().put("Host", hhost)))
        }
        val cfg = JSONObject()
            .put("log", JSONObject().put("loglevel", "info"))
            .put("dns", JSONObject()
                .put("servers", JSONArray()
                    .put("https+local://1.1.1.1/dns-query")
                    .put("8.8.8.8").put("77.88.8.8"))
                .put("queryStrategy", "UseIPv4"))
            .put("inbounds", JSONArray().put(JSONObject()
                .put("port", 1080).put("listen", "127.0.0.1")
                .put("protocol", "socks")
                .put("settings", JSONObject().put("udp", false))))
            .put("outbounds", JSONArray().put(JSONObject()
                .put("protocol", "vless")
                .put("settings", settings)
                .put("streamSettings", stream)))
        LogStore.add("Vless", "config=" + cfg.toString().take(800))
        return cfg.toString()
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
        Thread.sleep(2500)
        val tail = if (log.exists()) log.readText().takeLast(500).replace('\n', ' ') else ""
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
            val log = File(home(ctx), "client.log")
            if (log.exists()) LogStore.add("Vless", "tail: " + log.readText().takeLast(700).replace('\n', ' '))
            LogStore.add("Vless", "stopped")
        } catch (_: Exception) { }
    }
}
