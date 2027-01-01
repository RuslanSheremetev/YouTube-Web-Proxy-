package com.example.ytproxy

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.InetAddress
import java.net.URI

object MieruBridge {
    private fun lib(ctx: Context) =
        File(ctx.applicationInfo.nativeLibraryDir, "libmieru.so").absolutePath

    // Ссылка mierus://user:pass@host:port?transport=TCP&multiplexing=... ИЛИ готовый JSON
    fun buildConfig(input: String): String {
        val t = input.trim()
        if (t.startsWith("{")) {
            val o = JSONObject(t)
            o.put("socks5Port", 1080); o.put("rpcPort", 8964); o.put("socks5ListenLAN", false)
            return o.toString()
        }
        val u = URI(t)
        val up = (u.userInfo ?: "").split(":", limit = 2)
        val host = u.host ?: throw IllegalArgumentException("нет host в ссылке")
        val port = if (u.port > 0) u.port else 443
        val q = (u.query ?: "").split("&").mapNotNull {
            val kv = it.split("=", limit = 2); if (kv.size == 2) kv[0] to kv[1] else null
        }.toMap()
        val proto = (q["transport"] ?: "TCP").uppercase()
        var mux = (q["multiplexing"] ?: q["mux"] ?: "MULTIPLEXING_LOW").uppercase()
        if (!mux.startsWith("MULTIPLEXING_")) mux = "MULTIPLEXING_$mux"
        // домен резолвим на стороне Android (у pure-Go бинарника нет resolv.conf)
        val ip = try { InetAddress.getByName(host).hostAddress ?: host } catch (_: Exception) { host }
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

    private fun exec(ctx: Context, vararg args: String): String {
        val home = File(ctx.filesDir, "mieru-home").apply { mkdirs() }
        val pb = ProcessBuilder(listOf(lib(ctx)) + args)
        pb.environment()["HOME"] = home.absolutePath
        pb.redirectErrorStream(true)
        val p = pb.start()
        val out = p.inputStream.bufferedReader().readText()
        p.waitFor()
        return out.trim()
    }

    fun start(ctx: Context, input: String): Boolean = try {
        val f = File(ctx.filesDir, "mieru-client.json")
        f.writeText(buildConfig(input))
        LogStore.add("Mieru", "apply: " + exec(ctx, "apply", "config", f.absolutePath))
        LogStore.add("Mieru", "start: " + exec(ctx, "start"))
        true
    } catch (e: Exception) {
        LogStore.add("Mieru", "ERROR " + e.message); false
    }

    fun stop(ctx: Context) {
        try { LogStore.add("Mieru", "stop: " + exec(ctx, "stop")) } catch (_: Exception) {}
    }
}
