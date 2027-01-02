package com.pronige.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.pronige.app.MainActivity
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
 * Two deliberate exceptions to that rule:
 *  - a manual **Gate now** keeps an app gated even inside the recents
 *    window, until the app is actually opened (or unguarded/excluded);
 *  - while a **pause** is active nothing new is gated — but restores and
 *    heals keep working, so nothing is ever stranded.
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

    /** True while a pause is active — used to log the end of a pause once. */
    @Volatile
    private var wasPaused = false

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
        when (intent?.action) {
            ACTION_PAUSE -> {
                store.pausedUntil = System.currentTimeMillis() + PAUSE_MINUTES * 60_000L
                store.logEvent(
                    "Sentinel paused for $PAUSE_MINUTES minutes — gating suspended, restores still work"
                )
                updateNotification()
            }
            ACTION_RESUME -> {
                store.pausedUntil = 0L
                store.logEvent("Sentinel resumed — gating active again")
                updateNotification()
            }
            ACTION_SYNC -> {
                // State was changed elsewhere (Home tab, tile): just redraw.
                updateNotification()
            }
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

        // A pause suspends gating (never restores/heals). Log the end of a
        // pause exactly once instead of on every cycle.
        val paused = System.currentTimeMillis() < store.pausedUntil
        if (wasPaused && !paused) store.logEvent("Pause over — gating resumes")
        wasPaused = paused

        for (pkg in targets) {
            val excluded = store.isExcluded(pkg)
            val guarded = store.isGuarded(pkg)

            if (pkg in critical) {
                // Never leave an OS-critical app guarded or gated: release
                // it, restore whatever the snapshot holds, and say why. The
                // snapshot is only cleared once the restore is confirmed —
                // same heal discipline as the unguard path below.
                closedStreak.remove(pkg)
                store.setForced(pkg, false)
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
                // in the background", and removing a guard must give back
                // exactly what was gated. A manual force-gate ends here too.
                closedStreak.remove(pkg)
                store.setForced(pkg, false)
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

            // "Live" = running, or within the recents grace window — unless
            // the user force-gated the app by hand: a manual "Gate now" must
            // not be healed by the recents window, only by a real open.
            val live = running || (inRecents && !store.isForced(pkg))

            if (live) {
                if (store.isForced(pkg)) {
                    // The app was opened for real — the manual override ends.
                    store.setForced(pkg, false)
                    store.logEvent("$pkg opened — manual gate lifted")
                }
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
            } else if (paused) {
                // Gating is suspended: keep permissions exactly as they are.
                // Restores already ran in the live branch above; a pause must
                // never cause a mass-gate the moment it starts or ends.
                closedStreak.remove(pkg)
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
        val pausedMs = store.pausedUntil - System.currentTimeMillis()
        val paused = pausedMs > 0
        val text = when {
            !store.armed -> "Idle"
            paused -> "Paused — gating resumes in ${pausedMs / 60_000L + 1} min (restores still work)"
            guarded.isEmpty() -> "Armed — no apps guarded yet"
            excluded > 0 -> "Armed — watching $watching app(s), $excluded excluded"
            else -> "Armed — watching $watching app(s)"
        }
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_shield)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(activityIntent())
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (store.armed) {
            builder.addAction(
                NotificationCompat.Action(
                    0,
                    if (paused) "Resume" else "Pause $PAUSE_MINUTES min",
                    serviceIntent(if (paused) ACTION_RESUME else ACTION_PAUSE)
                )
            )
        }
        return builder.build()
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

    /** Tap on the notification → the app. */
    private fun activityIntent(): PendingIntent = PendingIntent.getActivity(
        this, 0,
        Intent(this, MainActivity::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun serviceIntent(action: String): PendingIntent = PendingIntent.getService(
        this, action.hashCode(),
        Intent(this, SentinelService::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    companion object {
        private const val CHANNEL_ID = "sentinel"
        private const val NOTIF_ID = 42
        private const val PAUSE_MINUTES = 30
        const val ACTION_STOP = "com.pronige.app.action.STOP"
        const val ACTION_PAUSE = "com.pronige.app.action.PAUSE"
        const val ACTION_RESUME = "com.pronige.app.action.RESUME"
        const val ACTION_SYNC = "com.pronige.app.action.SYNC"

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

        /**
         * Start the Sentinel. Returns whether the foreground-service start
         * was accepted (callers such as the Quick Settings tile surface a
         * hint when it is not — Android 12+ restricts background starts).
         */
        fun start(context: Context): Boolean =
            // Normally armed from the foreground UI, but guard anyway:
            // Android 12+ throws on background foreground-service starts.
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, SentinelService::class.java)
                )
            }.isSuccess

        fun stop(context: Context) {
            // Deliberately no startService() here: on API 26+ starting a
            // service from the background throws IllegalStateException, which
            // would crash the app. The caller has already flipped `armed`
            // off in the store, so killing the service is all that remains.
            runCatching { context.stopService(Intent(context, SentinelService::class.java)) }
        }
    }
}
