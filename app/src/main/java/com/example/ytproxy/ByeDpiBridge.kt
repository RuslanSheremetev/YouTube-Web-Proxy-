package com.example.ytproxy

import android.content.Context
import java.io.File
import java.util.concurrent.TimeUnit

object ByeDpiBridge {
    private var proc: Process? = null

    private fun lib(ctx: Context) =
        File(ctx.applicationInfo.nativeLibraryDir, "libbyedpi.so").absolutePath

    private fun home(ctx: Context) = File(ctx.filesDir, "byedpi-home").apply { mkdirs() }

    private fun parseArgs(input: String): List<String> {
        var toks = input.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (toks.isNotEmpty() && (toks[0] == "ciadpi" || toks[0] == "byedpi" || toks[0].endsWith("/ciadpi")))
            toks = toks.drop(1)
        val out = mutableListOf<String>()
        var i = 0
        while (i < toks.size) {
            when (toks[i]) {
                "-i", "--ip", "-p", "--port" -> { i += 2; continue }
                "-D", "--daemon" -> { i++; continue }
                else -> out.add(toks[i])
            }
            i++
        }
        return listOf("-i", "127.0.0.1", "-p", "1080") + out
    }

    fun start(ctx: Context, input: String): Boolean = try {
        if (!File(lib(ctx)).exists()) throw IllegalStateException("libbyedpi.so not in APK (CI build step)")
        if (input.isBlank()) throw IllegalArgumentException("empty strategy")
        val args = parseArgs(input)
        LogStore.add("ByeDpi", "args: " + args.joinToString(" "))
        val log = File(home(ctx), "client.log")
        if (log.exists()) log.delete()
        val pb = ProcessBuilder(listOf(lib(ctx)) + args)
        pb.environment()["HOME"] = home(ctx).absolutePath
        pb.redirectErrorStream(true)
        pb.redirectOutput(log)
        proc = pb.start()
        Thread.sleep(900)
        val tail = if (log.exists()) log.readText().takeLast(300).replace('\n', ' ') else ""
        LogStore.add("ByeDpi", "start: alive=" + (proc?.isAlive == true) + " log=" + tail)
        proc?.isAlive == true
    } catch (e: Exception) {
        LogStore.add("ByeDpi", "ERROR " + e.message); false
    }

    fun stop(ctx: Context) {
        try {
            proc?.let { if (it.isAlive) it.destroyForcibly() }
            proc = null
            try { ProcessBuilder("pkill", "-f", "libbyedpi.so").start().waitFor(3, TimeUnit.SECONDS) } catch (_: Exception) { }
            val log = File(home(ctx), "client.log")
            if (log.exists()) LogStore.add("ByeDpi", "tail: " + log.readText().takeLast(400).replace('\n', ' '))
            LogStore.add("ByeDpi", "stopped")
        } catch (_: Exception) { }
    }
}
