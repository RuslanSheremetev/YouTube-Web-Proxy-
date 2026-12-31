package com.example.ytproxy

import android.app.Application

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            LogStore.add("Crash", "${throwable.javaClass.simpleName}: ${throwable.message}")
            prev?.uncaughtException(thread, throwable)
        }
    }
}
