package com.example.ytproxy

import android.content.Context
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.util.Base64
import org.json.JSONObject
import java.io.File
import java.net.InetAddress
import java.util.concurrent.TimeUnit

object AwgBridge {
    private var proc: Process? = null

    private fun lib(ctx: Context) =
        File(ctx.applicationInfo.nativeLibraryDir, "libawg.so").absolutePath

    private fun dir(ctx: Context) = File(ctx.filesDir, "awg").apply { mkdirs() }

    fun confValue(input: String, key: String): String {
        for (line in input.lines()) {
            val t = line.trim()
            if (t.startsWith("#") || !t.contains('=')) continue
            if (t.substringBefore('=').trim().equals(key, ignoreCase = true))
                return t.substringAfter('=').trim()
        }
        return ""
    }

    private fun b64hex(s: String): String =
        Base64.decode(s.trim(), Base64.DEFAULT).joinToString("") { "%02x".format(it) }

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
                    if (e.optInt("type") == 1) return e.getString("data")
                }
            } catch (_: Exception) { }
        }
        try { return InetAddress.getByName(host).hostAddress ?: host } catch (_: Exception) { }
        return host
    }

    private fun buildUapi(input: String): String {
        val sb = StringBuilder()
        sb.append("set=1\nreplace_peers=true\n")
        val pk = confValue(input, "PrivateKey")
        if (pk.isEmpty()) throw IllegalArgumentException("no PrivateKey in conf")
        sb.append("private_key=").append(b64hex(pk)).append('\n')
        for (k in listOf("Jc","Jmin","Jmax","S1","S2","S3","S4","H1","H2","H3","H4","I1","I2","I3","I4","I5")) {
            val v = confValue(input, k)
            if (v.isNotEmpty()) sb.append(k.lowercase()).append('=').append(v).append('\n')
        }
        val hpk = confValue(input, "HeaderProtectionKey")
        if (hpk.isNotEmpty()) sb.append("header_protection_key=").append(b64hex(hpk)).append('\n')
        val pub = confValue(input, "PublicKey")
        if (pub.isEmpty()) throw IllegalArgumentException("no PublicKey in conf")
        sb.append("public_key=").append(b64hex(pub)).append('\n')
        val psk = confValue(input, "PresharedKey")
        if (psk.isNotEmpty()) sb.append("preshared_key=").append(b64hex(psk)).append('\n')
        val ep = confValue(input, "Endpoint")
        if (ep.isEmpty()) throw IllegalArgumentException("no Endpoint in conf")
        val h = ep.substringBeforeLast(':')
        val p = ep.substringAfterLast(':', "51820")
        sb.append("endpoint=").append(resolveHost(h)).append(':').append(p).append('\n')
        sb.append("persistent_keepalive_interval=25\nreplace_allowed_ips=true\n")
        val allowed = confValue(input, "AllowedIPs")
        val list = if (allowed.isNotEmpty()) allowed.split(",").map { it.trim() } else listOf("0.0.0.0/0")
        list.forEach { sb.append("allowed_ip=").append(it).append('\n') }
        sb.append('\n')
        return sb.toString()
    }

    private fun tail(f: File): String =
        if (f.exists()) f.readText().takeLast(400).replace('\n', ' ') else ""

    fun start(ctx: Context, tunFd: Int, input: String): Boolean = try {
        val sock = File(dir(ctx), "awg0.sock"); if (sock.exists()) sock.delete()
        val log = File(dir(ctx), "client.log"); if (log.exists()) log.delete()
        val pb = ProcessBuilder(lib(ctx), "awg0")
        pb.environment()["WG_TUN_FD"] = tunFd.toString()
        pb.environment()["WG_PROCESS_FOREGROUND"] = "1"
        pb.redirectErrorStream(true); pb.redirectOutput(log)
        proc = pb.start()
        var waited = 0
        while (!sock.exists() && waited < 4000) { Thread.sleep(100); waited += 100 }
        if (!sock.exists()) { LogStore.add("Awg", "no socket; log=" + tail(log)); return false }
        val ls = LocalSocket()
        ls.connect(LocalSocketAddress(sock.absolutePath, LocalSocketAddress.Namespace.FILESYSTEM))
        ls.outputStream.write(buildUapi(input).toByteArray())
        ls.outputStream.flush()
        val resp = ls.inputStream.bufferedReader().readText().trim()
        ls.close()
        LogStore.add("Awg", "uapi: " + resp.replace('\n', ' '))
        LogStore.add("Awg", "start: alive=" + (proc?.isAlive == true) + " log=" + tail(log))
        resp.contains("errno=0")
    } catch (e: Exception) {
        LogStore.add("Awg", "ERROR " + e.message); false
    }

    fun stop(ctx: Context) {
        try {
            proc?.let { if (it.isAlive) it.destroyForcibly() }
            proc = null
            val log = File(dir(ctx), "client.log")
            if (log.exists()) LogStore.add("Awg", "tail: " + tail(log))
            File(dir(ctx), "awg0.sock").delete()
            LogStore.add("Awg", "stopped")
        } catch (_: Exception) { }
    }
}
