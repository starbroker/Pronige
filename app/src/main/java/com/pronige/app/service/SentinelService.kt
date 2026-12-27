package com.pronige.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.pronige.app.R
import com.pronige.app.data.AppScanner
import com.pronige.app.data.GuardedAppStore
import com.pronige.app.data.SystemSafety
import com.pronige.app.data.UsageTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * The Sentinel: a foreground service that repeatedly checks every guarded
 * app. The rule is exactly one:
 *
 *     app running OR app in the recents window  ->  permissions live
 *     app closed                                ->  permissions gated
 *
 * Excluded apps are exempt from the rule: their permissions stay live even
 * in the background, and anything that was gated before they were excluded
 * is healed back automatically.
 *
 * When gating, the currently granted permissions are snapshotted first, so
 * they can be restored 1:1 when you open the app again. The accessibility
 * service calls [wake] the moment a guarded app's window appears, so the
 * "running -> allow" side reacts instantly instead of waiting for the tick.
 */
class SentinelService : Service() {

    private lateinit var store: GuardedAppStore
    private lateinit var actor: PermissionActor
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    private var loopRunning = false

    /** consecutive "closed" observations per package — avoids false gating */
    private val closedStreak = ConcurrentHashMap<String, Int>()

    override fun onCreate() {
        super.onCreate()
        store = GuardedAppStore(this)
        actor = PermissionActor(this)
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Must call startForeground promptly even if we are about to stop.
        // Android 12+ can refuse the start when the app is backgrounded
        // (ForegroundServiceStartNotAllowedException) — never crash on it.
        val fgOk = runCatching { startInForeground() }.isSuccess
        if (intent?.action == ACTION_STOP || !fgOk) {
            if (intent?.action == ACTION_STOP) store.armed = false
            stopSelf()
            return START_NOT_STICKY
        }
        if (!loopRunning) {
            scope.launch {
                loopRunning = true
                try {
                    sentinelLoop()
                } finally {
                    loopRunning = false
                }
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun sentinelLoop() {
        while (scope.isActive) {
            runCatching { cycle() }
                .onFailure { store.logEvent("Sentinel error: ${it.message}") }
            // Sleep until the next scheduled check — or return instantly
            // when the accessibility service sees a guarded app come to front.
            val waitMs = maxOf(5, store.intervalSeconds) * 1000L
            val woke = withTimeoutOrNull(waitMs) { wakeSignal.receive() } != null
            if (woke) {
                // Give the freshly opened app a beat to register with
                // UsageStats before the cycle reads its state.
                delay(500)
            }
        }
    }

    private suspend fun cycle() {
        if (!store.armed) return
        if (!UsageTracker.hasUsageAccess(this)) {
            store.logEvent("Usage access missing — open Setup and grant it")
            return
        }

        val windowMs = store.recentWindowMinutes * 60_000L
        val fg = UsageTracker.foregroundApp(this)
        val recent = UsageTracker.recentForeground(this, windowMs) ?: run {
            // Some ROMs throw on the usage query; a hiccup must be treated
            // as "unknown", never as "everything is closed" — gating on bad
            // data would revoke permissions that should have stayed live.
            store.logEvent("Usage query failed — skipping this check")
            return
        }

        // Visit guarded apps plus anything no longer actively watched but
        // still carrying a snapshot — exclusion and unguarding must heal,
        // not merely stop gating.
        val targets = store.guardedApps() + store.excludedApps() + store.snapshotCarriers()

        // OS-safety: the critical set is re-resolved every cycle (defaults
        // can change mid-run, e.g. the user swaps their keyboard). One
        // guarded ∩ critical app must be auto-released and healed before
        // the normal rule runs anywhere.
        val critical = SystemSafety.criticalNow(this)

        for (pkg in targets) {
            val excluded = store.isExcluded(pkg)
            val guarded = store.isGuarded(pkg)

            if (pkg in critical) {
                // Never leave an OS-critical app guarded or gated: release
                // it, restore whatever the snapshot holds, and say why. The
                // snapshot is only cleared once the restore is confirmed —
                // same heal discipline as the unguard path below.
                closedStreak.remove(pkg)
                if (guarded) {
                    store.setGuarded(pkg, false)
                    val why = SystemSafety.reasonFor(this, pkg) ?: "an OS system component"
                    store.logEvent("Auto-released $pkg — it is $why")
                }
                val snap = store.snapshot(pkg)
                if (snap.isNotEmpty()) {
                    val grantedNow = AppScanner.grantedPermissions(this, pkg)
                    val toRestore = snap.filter { it !in grantedNow }
                    if (toRestore.isNotEmpty()) {
                        actor.grant(pkg, toRestore)
                        store.logEvent("$pkg critical — restoring ${toRestore.size} permission(s)")
                    } else {
                        store.saveSnapshot(pkg, emptyList())
                        store.logEvent("$pkg critical — permissions confirmed live")
                    }
                }
                continue
            }

            if (excluded || !guarded) {
                // Not actively gated anymore — either excluded on purpose or
                // freshly unguarded. Either way a leftover snapshot must be
                // healed, never stranded: exclusion means "keep permissions
                // in the background", and removing the guard must give back
                // exactly what was gated.
                closedStreak.remove(pkg)
                val snap = store.snapshot(pkg)
                if (snap.isNotEmpty()) {
                    val grantedNow = AppScanner.grantedPermissions(this, pkg)
                    val toRestore = snap.filter { it !in grantedNow }
                    val why = if (excluded) "excluded" else "unguarded"
                    if (toRestore.isNotEmpty()) {
                        actor.grant(pkg, toRestore)
                        store.logEvent("$pkg $why — restoring ${toRestore.size} permission(s)")
                    } else {
                        store.saveSnapshot(pkg, emptyList())
                        store.logEvent("$pkg $why — permissions confirmed live")
                    }
                }
                continue
            }

            val running = pkg == fg
            val inRecents = recent.containsKey(pkg)
            val grantedNow = AppScanner.grantedPermissions(this, pkg)

            if (running || inRecents) {
                closedStreak.remove(pkg)
                val snap = store.snapshot(pkg)
                val toRestore = snap.filter { it !in grantedNow }
                if (toRestore.isNotEmpty()) {
                    // Triggered by the app being opened (or sitting in
                    // recents): after flipping the switches, drop the user
                    // back inside the app.
                    actor.grant(pkg, toRestore, fromOpen = true)
                } else if (snap.isNotEmpty()) {
                    // Everything confirmed restored; forget the snapshot so we
                    // never fight the user when they revoke manually later.
                    store.saveSnapshot(pkg, emptyList())
                    store.logEvent("$pkg is back — all permissions restored")
                }
            } else {
                val streak = (closedStreak[pkg] ?: 0) + 1
                closedStreak[pkg] = streak
                // Only gate after two consecutive "closed" observations.
                if (streak >= 2 && grantedNow.isNotEmpty()) {
                    val snap = store.snapshot(pkg)
                    store.saveSnapshot(pkg, (snap + grantedNow).distinct())
                    actor.revoke(pkg, grantedNow)
                    store.logEvent("$pkg closed — gating ${grantedNow.size} permission(s)")
                }
            }
        }

        updateNotification()
    }

    // ------------------------------------------------------------ notification

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.channel_sentinel),
                NotificationManager.IMPORTANCE_LOW
            )
        )
    }

    private fun buildNotification(): Notification {
        val guarded = store.guardedApps()
        val excluded = guarded.count { store.isExcluded(it) }
        val watching = guarded.size - excluded
        val text = if (store.armed) {
            when {
                guarded.isEmpty() -> "Armed — no apps guarded yet"
                excluded > 0 -> "Armed — watching $watching app(s), $excluded excluded"
                else -> "Armed — watching $watching app(s)"
            }
        } else {
            "Idle"
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_shield)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(text)
            .setOngoing(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun startInForeground() {
        val n = buildNotification()
        if (Build.VERSION.SDK_INT >= 29) {
            ServiceCompat.startForeground(
                this, NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    private fun updateNotification() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        runCatching { nm.notify(NOTIF_ID, buildNotification()) }
    }

    companion object {
        private const val CHANNEL_ID = "sentinel"
        private const val NOTIF_ID = 42
        const val ACTION_STOP = "com.pronige.app.action.STOP"

        /**
         * Wake-up pulse for the sentinel loop. Conflated: any number of
         * nudges while a cycle runs collapses into one immediate next check.
         * Both services live in the same process, so this needs no IPC.
         */
        private val wakeSignal = Channel<Unit>(Channel.CONFLATED)

        /** Nudge: a guarded app just surfaced — re-check right now. */
        fun wake() {
            wakeSignal.trySend(Unit)
        }

        fun start(context: Context) {
            // Normally armed from the foreground UI, but guard anyway:
            // Android 12+ throws on background foreground-service starts.
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, SentinelService::class.java)
                )
            }
        }

        fun stop(context: Context) {
            // Deliberately no startService() here: on API 26+ starting a
            // service from the background throws IllegalStateException, which
            // would crash the app. The caller has already flipped `armed`
            // off in the store, so killing the service is all that remains.
            runCatching { context.stopService(Intent(context, SentinelService::class.java)) }
        }
    }
}
