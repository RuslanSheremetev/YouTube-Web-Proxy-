package com.example.ytproxy

import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import java.security.cert.X509Certificate

class LocalSocks5Server(
    private val context: android.content.Context,
    private val listenPort: Int = 1080,
    private val tlsHost: String = "non.sheremetev.fun",
    private val tlsIp: String = "48.102.177.8",
    private val tlsPort: Int = 443
) {
    private var server: ServerSocket? = null
    private var running = false
    private val pool = Executors.newCachedThreadPool()

    fun start() {
        running = true
        server = ServerSocket(listenPort, 50, InetAddress.getByName("127.0.0.1"))
        LogStore.add("Socks5", "listening on 127.0.0.1:$listenPort")
        Thread {
            while (running) {
                val client = try { server?.accept() } catch (e: Exception) { null }
                client?.let { pool.execute { handle(it) } }
            }
        }.start()
    }

    fun stop() {
        running = false
        try { server?.close() } catch (_: Exception) {}
        pool.shutdownNow()
        LogStore.add("Socks5", "stopped")
    }

    private fun trustAllContext(): SSLContext {
        val tm = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
        }
        val ctx = SSLContext.getInstance("TLS")
        ctx.init(null, arrayOf<TrustManager>(tm), null)
        return ctx
    }

    private fun handle(client: Socket) {
        client.use { c ->
            try { c.tcpNoDelay = true } catch (_: Exception) {}
            val ins = c.getInputStream()
            val outs = c.getOutputStream()

            val ver = ins.read()
            val nmethods = ins.read()
            val methods = ByteArray(nmethods); ins.read(methods)
            if (ver != 5) return
            outs.write(byteArrayOf(5, 0))
            outs.flush()

            val header = ByteArray(4); ins.read(header)
            if (header[0] != 5.toByte()) return
            if (header[1] != 1.toByte()) {
                LogStore.add("Socks5", "cmd=${header[1].toInt()} (3=UDP) -> reject")
                try { outs.write(byteArrayOf(5, 7, 0, 1, 0,0,0,0, 0,0)); outs.flush() } catch (_: Exception) {}
                return
            }
            val atyp = header[3].toInt() and 0xFF
            val host: String
            when (atyp) {
                1 -> {
                    val b = ByteArray(4); ins.read(b)
                    host = InetAddress.getByAddress(b).hostAddress!!
                }
                3 -> {
                    val len = ins.read()
                    val b = ByteArray(len); ins.read(b)
                    host = String(b)
                }
                4 -> {
                    val b = ByteArray(16); ins.read(b)
                    host = InetAddress.getByAddress(b).hostAddress!!
                }
                else -> return
            }
            val port = ((ins.read() shl 8) or ins.read())
            LogStore.add("Socks5", "CONNECT $host:$port")

            // TLS к нашему прокси по IP, с SNI tlsHost, без проверки сертификата (для теста)
            val raw = Socket(tlsIp, tlsPort)
            raw.soTimeout = 300_000
            try { raw.tcpNoDelay = true } catch (_: Exception) {}
            val ctx = trustAllContext()
            val factory = ctx.socketFactory
            val ssl = factory.createSocket(raw, tlsHost, tlsPort, true) as SSLSocket
            ssl.sslParameters = ssl.sslParameters.apply {
                serverNames = listOf(SNIHostName(tlsHost))
                endpointIdentificationAlgorithm = null
            }
            ssl.startHandshake()

            val tlsOut = ssl.outputStream
            val token = context.getSharedPreferences("ytproxy", android.content.Context.MODE_PRIVATE)
                .getString("proxy_token", "") ?: ""
            val authLine = if (token.isNotEmpty()) "Proxy-Authorization: Bearer $token\r\n" else ""
            tlsOut.write("CONNECT $host:$port HTTP/1.1\r\nHost: $host:$port\r\n$authLine\r\n".toByteArray())
            tlsOut.flush()

            val tlsIn = ssl.inputStream
            val status = readLine(tlsIn)
            if (!status.contains("200")) {
                LogStore.add("Socks5", "proxy rejected $host:$port -> $status")
                outs.write(byteArrayOf(5, 1, 0, 1, 0,0,0,0, 0,0)); outs.flush()
                return
            }
            // дочитываем оставшиеся HTTP-заголовки до пустой строки
            while (true) {
                val line = readLine(tlsIn)
                if (line.trim().isEmpty()) break
            }
            outs.write(byteArrayOf(5, 0, 0, 1, 0,0,0,0, 0,0)); outs.flush()

            val t1 = Thread {
                copy(c.getInputStream(), tlsOut) {
                    // EOF from client -> half-close toward proxy, keep reverse direction
                    try { ssl.shutdownOutput() } catch (_: Exception) {
                        try { raw.shutdownOutput() } catch (_: Exception) {}
                    }
                }
            }
            val t2 = Thread {
                copy(tlsIn, c.getOutputStream()) {
                    // EOF from proxy -> FIN to client, client input stays open
                    try { c.shutdownOutput() } catch (_: Exception) {}
                }
            }
            t1.start(); t2.start()
            t1.join(); t2.join()
            try { ssl.close() } catch (_: Exception) {}
        }
    }

    private fun readLine(ins: InputStream): String {
        val sb = StringBuilder()
        while (true) {
            val b = ins.read()
            if (b == -1) break
            sb.append(b.toChar())
            if (sb.endsWith("\r\n")) break
        }
        return sb.toString()
    }

    private fun copy(inp: InputStream, out: OutputStream, onEof: (() -> Unit)? = null) {
        val buf = ByteArray(16384)
        try {
            while (true) {
                val n = inp.read(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
                out.flush()
            }
        } catch (_: Exception) {
        } finally {
            try { out.flush() } catch (_: Exception) {}
            try { onEof?.invoke() } catch (_: Exception) {}
        }
    }
}
