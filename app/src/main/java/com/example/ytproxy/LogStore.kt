package com.example.ytproxy

import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

object LogStore {
    private const val MAX = 200
    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)
    private val lines = CopyOnWriteArrayList<String>()

    fun add(tag: String, msg: String) {
        val line = "${fmt.format(Date())} [$tag] $msg"
        lines.add(line)
        if (lines.size > MAX) {
            while (lines.size > MAX) lines.removeAt(0)
        }
        Log.d(tag, msg)
    }

    fun snapshot(): List<String> = lines.toList()

    fun clear() = lines.clear()
}
