package com.example.ytproxy

import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

class LocalSocks5Server(
    private val listenPort: Int = 1080,
    private val tlsHost: String = "non.sheremetev.fun",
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

    private fun handle(client: Socket) {
        client.use { c ->
            val ins = c.getInputStream()
            val outs = c.getOutputStream()

            val ver = ins.read()
            val nmethods = ins.read()
            val methods = ByteArray(nmethods); ins.read(methods)
            if (ver != 5) return
            outs.write(byteArrayOf(5, 0))
            outs.flush()

            val header = ByteArray(4); ins.read(header)
            if (header[0] != 5.toByte() || header[1] != 1.toByte()) return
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

            val tls = SSLSocketFactory.getDefault().createSocket(tlsHost, tlsPort) as SSLSocket
            tls.soTimeout = 30_000
            val tlsOut = tls.outputStream
            tlsOut.write("CONNECT $host:$port HTTP/1.1\r\nHost: $host:$port\r\n\r\n".toByteArray())
            tlsOut.flush()

            val tlsIn = tls.inputStream
            val status = readLine(tlsIn)
            if (!status.contains("200")) {
                LogStore.add("Socks5", "proxy rejected $host:$port -> $status")
                outs.write(byteArrayOf(5, 1, 0, 1, 0,0,0,0, 0,0)); outs.flush()
                return
            }
            outs.write(byteArrayOf(5, 0, 0, 1, 0,0,0,0, 0,0)); outs.flush()

            val t1 = Thread { copy(c.getInputStream(), tlsOut) }
            val t2 = Thread { copy(tlsIn, c.getOutputStream()) }
            t1.start(); t2.start()
            t1.join(); t2.join()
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

    private fun copy(inp: InputStream, out: OutputStream) {
        val buf = ByteArray(8192)
        try {
            while (true) {
                val n = inp.read(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
                out.flush()
            }
        } catch (_: Exception) {}
    }
}
