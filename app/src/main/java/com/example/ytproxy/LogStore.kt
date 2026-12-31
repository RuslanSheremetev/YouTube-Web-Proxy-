package com.example.ytproxy

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

object LogStore {
    private const val MAX = 300
    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)
    private val lines = CopyOnWriteArrayList<String>()
    private var logFile: File? = null

    fun init(ctx: Context) {
        try {
            logFile = File(ctx.filesDir, "last.log")
        } catch (_: Throwable) {}
    }

    fun add(tag: String, msg: String) {
        val line = "${fmt.format(Date())} [$tag] $msg"
        lines.add(line)
        if (lines.size > MAX) {
            while (lines.size > MAX) lines.removeAt(0)
        }
        Log.d(tag, msg)
        try {
            logFile?.appendText(line + "\n")
        } catch (_: Throwable) {}
    }

    fun snapshot(): List<String> = lines.toList()

    fun clear() {
        lines.clear()
        try { logFile?.writeText("") } catch (_: Throwable) {}
    }
}
