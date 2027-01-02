package com.pronige.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Single tiny store of pronige state: guarded and excluded packages,
 * per-app permission snapshots, settings, and the activity feed.
 * SharedPreferences + JSON.
 */
class GuardedAppStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("pronige_store", Context.MODE_PRIVATE)

    // ---------------------------------------------------------------- guarded

    fun guardedApps(): Set<String> =
        prefs.getStringSet(KEY_GUARDED, emptySet()) ?: emptySet()

    fun isGuarded(pkg: String): Boolean = guardedApps().contains(pkg)

    fun setGuarded(pkg: String, guarded: Boolean) {
        val set = guardedApps().toMutableSet()
        if (guarded) {
            set.add(pkg)
        } else {
            // Keep the snapshot on unguard: the ViewModel hands it back via
            // the actor, and if that restore is still settling the retained
            // snapshot lets a later re-guard heal the app cleanly.
            set.remove(pkg)
        }
        prefs.edit().putStringSet(KEY_GUARDED, set).apply()
    }

    // -------------------------------------------------------------- excluded

    /**
     * Apps that must keep their permissions even in the background: the
     * Sentinel never gates them, and anything gated before they were
     * excluded is healed back on the next check.
     */
    fun excludedApps(): Set<String> =
        prefs.getStringSet(KEY_EXCLUDED, emptySet()) ?: emptySet()

    fun isExcluded(pkg: String): Boolean = excludedApps().contains(pkg)

    fun setExcluded(pkg: String, excluded: Boolean) {
        val set = excludedApps().toMutableSet()
        if (excluded) set.add(pkg) else set.remove(pkg)
        prefs.edit().putStringSet(KEY_EXCLUDED, set).apply()
    }

    /**
     * Any app still holding a non-empty snapshot (guarded, excluded or
     * already unguarded). The Sentinel heals these: an app that stops
     * being watched — guard removed or exclusion flipped on — must get
     * its snapshotted permissions back, never stranded.
     */
    fun snapshotCarriers(): Set<String> =
        prefs.all.keys
            .filter { it.startsWith("snap_") }
            .map { it.removePrefix("snap_") }
            .filter { snapshot(it).isNotEmpty() }
            .toSet()

    // -------------------------------------------------------------- snapshots

    /** Permissions to restore when the app is allowed to use them again. */
    fun saveSnapshot(pkg: String, perms: List<String>) {
        prefs.edit().putString("snap_$pkg", JSONArray(perms).toString()).apply()
    }

    fun snapshot(pkg: String): List<String> {
        val raw = prefs.getString("snap_$pkg", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            List(arr.length()) { arr.getString(it) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    // --------------------------------------------------------------- settings

    var armed: Boolean
        get() = prefs.getBoolean(KEY_ARMED, false)
        set(value) { prefs.edit().putBoolean(KEY_ARMED, value).apply() }

    var intervalSeconds: Int
        get() = prefs.getInt(KEY_INTERVAL, 15)
        set(value) { prefs.edit().putInt(KEY_INTERVAL, value).apply() }

    var recentWindowMinutes: Int
        get() = prefs.getInt(KEY_WINDOW, 15)
        set(value) { prefs.edit().putInt(KEY_WINDOW, value).apply() }

    var useRoot: Boolean
        get() = prefs.getBoolean(KEY_ROOT, false)
        set(value) { prefs.edit().putBoolean(KEY_ROOT, value).apply() }

    /** Epoch-ms timestamp until which gating is paused (0 = not paused). */
    var pausedUntil: Long
        get() = prefs.getLong(KEY_PAUSED_UNTIL, 0L)
        set(value) { prefs.edit().putLong(KEY_PAUSED_UNTIL, value).apply() }

    // ------------------------------------------------------------- force gate

    /**
     * Apps the user force-gated by hand ("Gate now"). The Sentinel never
     * heals these via the recents window — only actually opening the app
     * (or unguarding / excluding it) lifts the override.
     */
    fun forcedApps(): Set<String> =
        prefs.getStringSet(KEY_FORCED, emptySet()) ?: emptySet()

    fun isForced(pkg: String): Boolean = forcedApps().contains(pkg)

    fun setForced(pkg: String, forced: Boolean) {
        val set = forcedApps().toMutableSet()
        if (forced) set.add(pkg) else set.remove(pkg)
        prefs.edit().putStringSet(KEY_FORCED, set).apply()
    }

    // ------------------------------------------------------------------ feed

    data class Event(val time: String, val message: String)

    fun logEvent(text: String) {
        val fmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
        val entry = JSONObject().apply {
            put("t", fmt.format(Date()))
            put("m", text)
        }
        val arr = prefs.getString(KEY_EVENTS, null)?.let { runCatching { JSONArray(it) }.getOrNull() }
            ?: JSONArray()
        arr.put(entry)
        while (arr.length() > 60) arr.remove(0)
        prefs.edit().putString(KEY_EVENTS, arr.toString()).apply()
    }

    fun events(): List<Event> {
        val raw = prefs.getString(KEY_EVENTS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val out = mutableListOf<Event>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(Event(o.getString("t"), o.getString("m")))
            }
            out.reversed()
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun clearEvents() {
        prefs.edit().putString(KEY_EVENTS, null).apply()
    }

    companion object {
        private const val KEY_GUARDED = "guarded_set"
        private const val KEY_EXCLUDED = "excluded_set"
        private const val KEY_ARMED = "armed"
        private const val KEY_INTERVAL = "interval_seconds"
        private const val KEY_WINDOW = "recent_window_minutes"
        private const val KEY_ROOT = "use_root"
        private const val KEY_EVENTS = "events"
        private const val KEY_PAUSED_UNTIL = "paused_until"
        private const val KEY_FORCED = "forced_set"
    }
}
