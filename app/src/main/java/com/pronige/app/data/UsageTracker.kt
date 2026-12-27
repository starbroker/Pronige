package com.pronige.app.data

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import android.provider.Settings

/**
 * Knows which apps are running or were used recently.
 * Needs the special "Usage access" permission.
 *
 * Android never exposes the real recents list to third-party apps, so
 * "in recents" is approximated by "used within the last N minutes"
 * (N = the recents window configured in Setup).
 */
object UsageTracker {

    fun hasUsageAccess(context: Context): Boolean {
        val appOps = context.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = if (Build.VERSION.SDK_INT >= 29) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun openUsageAccessSettings(context: Context) {
        try {
            context.startActivity(
                Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: Exception) {
        }
    }

    /**
     * Packages that were in the foreground at least once within [windowMs],
     * mapped to the last time that happened.
     *
     * Returns null when the usage service misbehaves (some ROMs throw on
     * queryEvents, access can be revoked mid-call). "Unknown" must never
     * be mistaken for "nothing is recent" — the Sentinel skips gating on it.
     */
    fun recentForeground(context: Context, windowMs: Long): Map<String, Long>? {
        try {
            val usm = context.getSystemService(UsageStatsManager::class.java) ?: return null
            val now = System.currentTimeMillis()
            val events = usm.queryEvents(now - windowMs, now) ?: return null
            val out = HashMap<String, Long>()
            val event = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                @Suppress("DEPRECATION")
                if (event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                    val prev = out[event.packageName]
                    if (prev == null || event.timeStamp > prev) {
                        out[event.packageName] = event.timeStamp
                    }
                }
            }
            return out
        } catch (e: Exception) {
            return null
        }
    }

    /**
     * Package currently in the foreground, or null ("unknown / none").
     * Best-effort approximation; null simply means restores wait a tick.
     */
    fun foregroundApp(context: Context): String? {
        try {
            val usm = context.getSystemService(UsageStatsManager::class.java) ?: return null
            val now = System.currentTimeMillis()
            val events = usm.queryEvents(now - 10 * 60_000L, now) ?: return null
            var fg: String? = null
            val event = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                @Suppress("DEPRECATION")
                when (event.eventType) {
                    UsageEvents.Event.MOVE_TO_FOREGROUND -> fg = event.packageName
                    UsageEvents.Event.MOVE_TO_BACKGROUND,
                    UsageEvents.Event.ACTIVITY_STOPPED -> if (event.packageName == fg) fg = null
                }
            }
            return fg
        } catch (e: Exception) {
            return null
        }
    }
}
