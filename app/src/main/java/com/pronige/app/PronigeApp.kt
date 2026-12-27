package com.pronige.app

import android.app.Application
import android.util.Log

/**
 * Process-wide safety net: any uncaught exception on any thread is logged
 * (never uploaded — the app has no INTERNET permission), and the default
 * crash handler still runs afterwards so the system handles the process
 * normally. This keeps flaky ROM-specific binder calls from crashing
 * pronige silently on exotic devices.
 */
class PronigeApp : Application() {

    override fun onCreate() {
        super.onCreate()
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                Log.e(TAG, "Uncaught on ${t.name}", e)
                getSharedPreferences("pronige_store", MODE_PRIVATE)
                    .edit()
                    .putString("last_crash", "${e.javaClass.simpleName}: ${e.message}")
                    .apply()
            }
            defaultHandler?.uncaughtException(t, e)
        }
    }

    companion object {
        private const val TAG = "pronige"
    }
}
