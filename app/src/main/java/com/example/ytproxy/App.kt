package com.example.ytproxy

import android.app.Application

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        LogStore.init(this)
        LogStore.add("App", "onCreate")

        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            LogStore.add("Crash", "${throwable.javaClass.simpleName}: ${throwable.message}")
            // Не вызываем prev, чтобы не убивать процесс сразу (для отладки)
            // В релизе можно вернуть prev?.uncaughtException(thread, throwable)
        }
    }
}
