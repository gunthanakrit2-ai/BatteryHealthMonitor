package com.thanakrit.battery

import android.app.Application
import android.os.Handler
import android.os.Looper
import android.widget.Toast

class CrashApp : Application() {

    private var previousHandler: Thread.UncaughtExceptionHandler? = null

    override fun onCreate() {
        super.onCreate()
        previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val errorName = throwable.javaClass.simpleName
                val errorMsg = throwable.message?.take(120) ?: "no message"
                val displayText = "Crash: $errorName - $errorMsg"

                Handler(Looper.getMainLooper()).post {
                    try {
                        Toast.makeText(applicationContext, displayText, Toast.LENGTH_LONG).show()
                    } catch (_: Throwable) {
                    }
                }
                Thread.sleep(1600)
            } catch (_: Throwable) {
            } finally {
                previousHandler?.uncaughtException(thread, throwable)
            }
        }
    }
}
