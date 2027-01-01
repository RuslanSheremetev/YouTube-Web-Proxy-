package com.example.ytproxy

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.InetAddress
import java.net.URI
import java.util.concurrent.TimeUnit

object MieruBridge {
    private var proc: Process? = null

    private fun lib(ctx: Context) =
        File(ctx.applicationInfo.nativeLibraryDir, "libmieru.so").absolutePath

    private fun home(ctx: Context) = File(ctx.filesDir, "mieru-home").apply { mkdirs() }

    // IP-литерал -> без DNS; иначе DoH 1.1.1.1; иначе системный DNS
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
                        LogStore.add("Mieru", "dns: " + host + " -> " + ip)
                        return ip
                    }
                }
            } catch (_: Exception) { }
        }
        try { return InetAddress.getByName(host).hostAddress ?: host } catch (_: Exception) { }
        LogStore.add("Mieru", "dns: all failed for " + host)
        return host
    }

    // mierus://user:pass@host:port?transport=..&multiplexing=.. ИЛИ готовый client JSON
    fun buildConfig(input: String): String {
        val t = input.trim()
        if (t.startsWith("{")) {
            val o = JSONObject(t)
            o.put("socks5Port", 1080); o.put("rpcPort", 8964); o.put("socks5ListenLAN", false)
            return o.toString()
        }
        val u = URI(t)
        val up = (u.userInfo ?: "").split(":", limit = 2)
        val host = u.host ?: throw IllegalArgumentException("no host in link")
        val port = if (u.port > 0) u.port else 443
        val q = (u.query ?: "").split("&").mapNotNull {
            val kv = it.split("=", limit = 2); if (kv.size == 2) kv[0] to kv[1] else null
        }.toMap()
        val proto = (q["transport"] ?: q["protocol"] ?: "TCP").uppercase()
        var mux = (q["multiplexing"] ?: q["mux"] ?: "MULTIPLEXING_LOW").uppercase()
        if (!mux.startsWith("MULTIPLEXING_")) mux = "MULTIPLEXING_$mux"
        val ip = resolveHost(host)
        val server = JSONObject()
            .put("ipAddress", ip).put("domainName", "")
            .put("portBindings", JSONArray().put(JSONObject().put("port", port).put("protocol", proto)))
        val profile = JSONObject()
            .put("profileName", "default")
            .put("user", JSONObject().put("name", up.getOrElse(0) { "" }).put("password", up.getOrElse(1) { "" }))
            .put("servers", JSONArray().put(server))
            .put("mtu", 1400)
            .put("multiplexing", JSONObject().put("level", mux))
        return JSONObject()
            .put("profiles", JSONArray().put(profile))
            .put("activeProfile", "default")
            .put("rpcPort", 8964).put("socks5Port", 1080)
            .put("socks5ListenLAN", false).put("loggingLevel", "INFO")
            .toString()
    }

    // Короткие CLI-команды: stdout в файл, wait с таймаутом (без pipe-блока)
    private fun exec(ctx: Context, vararg args: String): String {
        val out = File(home(ctx), "cli.log")
        if (out.exists()) out.delete()
        val pb = ProcessBuilder(listOf(lib(ctx)) + args)
        pb.environment()["HOME"] = home(ctx).absolutePath
        pb.redirectErrorStream(true)
        pb.redirectOutput(out)
        val p = pb.start()
        if (!p.waitFor(15, TimeUnit.SECONDS)) { p.destroyForcibly(); p.waitFor() }
        return if (out.exists()) out.readText().trim() else ""
    }

    // start НЕ блокируем: демон может держать stdout -> вывод в client.log
    fun start(ctx: Context, input: String): Boolean = try {
        val f = File(ctx.filesDir, "mieru-client.json")
        f.writeText(buildConfig(input))
        LogStore.add("Mieru", "apply: " + exec(ctx, "apply", "config", f.absolutePath))
        val log = File(home(ctx), "client.log")
        val pb = ProcessBuilder(lib(ctx), "start")
        pb.environment()["HOME"] = home(ctx).absolutePath
        pb.redirectErrorStream(true)
        pb.redirectOutput(log)
        proc = pb.start()
        Thread.sleep(1200)
        val tail = if (log.exists()) log.readText().takeLast(200).replace('\n', ' ') else ""
        LogStore.add("Mieru", "start: alive=" + (proc?.isAlive == true) + " log=" + tail)
        true
    } catch (e: Exception) {
        LogStore.add("Mieru", "ERROR " + e.message); false
    }

    fun stop(ctx: Context) {
        try {
            LogStore.add("Mieru", "stop: " + exec(ctx, "stop"))
            proc?.let { if (it.isAlive) it.destroyForcibly() }
            proc = null
        } catch (_: Exception) { }
    }
}
