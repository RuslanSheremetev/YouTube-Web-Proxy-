package com.example.ytproxy

import android.content.Context
import android.net.LocalServerSocket
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.ParcelFileDescriptor
import android.util.Base64
import org.json.JSONObject
import java.io.File
import java.net.InetAddress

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
        for (s in listOf("8.8.8.8", "1.1.1.1", "77.88.8.8")) {
            udpDns(host, s)?.let { LogStore.add("Awg", "dns: $host -> $it (udp $s)"); return it }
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
        for ((ck, uk) in mapOf(
            "ContentPaddingAddition" to "content_padding_addition",
            "RekeyAfterTime" to "rekey_after_time",
            "RekeyTimeout" to "rekey_timeout",
            "RejectAfterTime" to "reject_after_time",
            "KeepaliveTimeout" to "keepalive_timeout",
            "MaxHandshakeAttempts" to "max_handshake_attempts"
        )) {
            val v = confValue(input, ck)
            if (v.isNotEmpty()) sb.append(uk).append('=').append(v).append('\n')
        }
        for ((ck, uk) in mapOf("RandomTrailers" to "random_trailers", "DisableCookies" to "disable_cookies")) {
            val v = confValue(input, ck)
            if (v.isNotEmpty()) {
                val b = v.lowercase() in listOf("on", "true", "yes", "1")
                sb.append(uk).append('=').append(b).append('\n')
            }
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
        val ka = confValue(input, "PersistentKeepalive").toIntOrNull() ?: 25
        sb.append("persistent_keepalive_interval=").append(ka).append("\nreplace_allowed_ips=true\n")
        val allowed = confValue(input, "AllowedIPs")
        val list = if (allowed.isNotEmpty()) allowed.split(",").map { it.trim() } else listOf("0.0.0.0/0")
        list.forEach { sb.append("allowed_ip=").append(it).append('\n') }
        sb.append('\n')
        return sb.toString()
    }

    private fun tail(f: File): String =
        if (f.exists()) f.readText().takeLast(400).replace('\n', ' ') else ""

    fun start(ctx: Context, tun: ParcelFileDescriptor, input: String): Boolean = try {
        dir(ctx).listFiles()?.filter { it.name.endsWith(".sock") }?.forEach { it.delete() }
        val log = File(dir(ctx), "client.log"); if (log.exists()) log.delete()
        val srv = LocalServerSocket("ytproxy-awg-tun")
        val pb = ProcessBuilder(lib(ctx), "awg0")
        pb.environment()["WG_TUN_SOCKET"] = "@ytproxy-awg-tun"
        pb.environment()["WG_PROCESS_FOREGROUND"] = "1"
        pb.environment()["WG_SOCKET_DIR"] = dir(ctx).absolutePath
        pb.environment()["WG_ANDROID"] = "1"
        pb.redirectErrorStream(true); pb.redirectOutput(log)
        proc = pb.start()
        // watchdog: LocalServerSocket не умеет таймаут; закрываем через 6с чтобы accept не висел
        Thread {
            try { Thread.sleep(6000); srv.close() } catch (_: Exception) {}
        }.start()
        val c = srv.accept()
        LogStore.add("Awg", "daemon connected")
        c.setFileDescriptorsForSend(arrayOf(tun.fileDescriptor))
        c.outputStream.write(1)
        c.outputStream.flush()
        c.setSoTimeout(6000)
        try { c.inputStream.read() } catch (_: Exception) {}
        c.close(); srv.close()
        LogStore.add("Awg", "tun fd sent")
        var sockFile: File? = null
        var waited = 0
        while (waited < 6000) {
            sockFile = dir(ctx).listFiles()?.firstOrNull { it.name.endsWith(".sock") }
            if (sockFile != null) break
            Thread.sleep(100); waited += 100
        }
        val uapiSock = sockFile ?: run {
            val listing = dir(ctx).listFiles()?.joinToString { it.name } ?: "empty"
            throw IllegalStateException("no uapi socket in " + dir(ctx).absolutePath + " [" + listing + "]; log=" + tail(log))
        }
        LogStore.add("Awg", "uapi socket: " + uapiSock.name)
        val ls = LocalSocket()
        ls.connect(LocalSocketAddress(uapiSock.absolutePath, LocalSocketAddress.Namespace.FILESYSTEM))
        ls.outputStream.write(buildUapi(input).toByteArray())
        ls.outputStream.flush()
        val resp = ls.inputStream.bufferedReader().readText().trim()
        ls.close()
        LogStore.add("Awg", "uapi: " + resp.replace('\n', ' '))
        LogStore.add("Awg", "start: alive=" + (proc?.isAlive == true) + " log=" + tail(log))
        resp.contains("errno=0")
    } catch (e: Exception) {
        LogStore.add("Awg", "ERROR " + e.javaClass.simpleName + ": " + e.message +
            " @ " + (e.stackTrace.firstOrNull()?.toString() ?: "?")); false
    }

    fun stop(ctx: Context) {
        try {
            proc?.let { if (it.isAlive) it.destroyForcibly() }
            proc = null
            val log = File(dir(ctx), "client.log")
            if (log.exists()) LogStore.add("Awg", "tail: " + tail(log))
            dir(ctx).listFiles()?.filter { it.name.endsWith(".sock") }?.forEach { it.delete() }
            LogStore.add("Awg", "stopped")
        } catch (_: Exception) { }
    }
}
