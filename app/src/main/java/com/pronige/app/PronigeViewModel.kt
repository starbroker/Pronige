package com.pronige.app

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pronige.app.access.PronigeAccessibilityService
import com.pronige.app.data.AppInfo
import com.pronige.app.data.AppScanner
import com.pronige.app.data.GuardedAppStore
import com.pronige.app.data.SystemSafety
import com.pronige.app.data.UsageTracker
import com.pronige.app.service.PermissionActor
import com.pronige.app.service.SentinelService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PronigeViewModel(app: Application) : AndroidViewModel(app) {

    data class SetupState(
        val usageAccess: Boolean = false,
        val accessibility: Boolean = false,
        val root: Boolean = false
    )

    private val store = GuardedAppStore(app)
    private val actor = PermissionActor(app)

    private val _apps = MutableStateFlow<List<AppInfo>>(emptyList())
    val apps = _apps.asStateFlow()

    private val _guarded = MutableStateFlow<Set<String>>(emptySet())
    val guarded = _guarded.asStateFlow()

    private val _excluded = MutableStateFlow<Set<String>>(emptySet())
    val excluded = _excluded.asStateFlow()

    private val _events = MutableStateFlow<List<GuardedAppStore.Event>>(emptyList())
    val events = _events.asStateFlow()

    private val _armed = MutableStateFlow(false)
    val armed = _armed.asStateFlow()

    private val _setup = MutableStateFlow(SetupState())
    val setup = _setup.asStateFlow()

    private val _foreground = MutableStateFlow<String?>(null)
    val foreground = _foreground.asStateFlow()

    private val _recent = MutableStateFlow<Set<String>>(emptySet())
    val recent = _recent.asStateFlow()

    private val _gatedCount = MutableStateFlow(0)
    val gatedCount = _gatedCount.asStateFlow()

    private val _useRoot = MutableStateFlow(false)
    val useRoot = _useRoot.asStateFlow()

    private val _interval = MutableStateFlow(15)
    val interval = _interval.asStateFlow()

    private val _window = MutableStateFlow(15)
    val window = _window.asStateFlow()

    /** Epoch-ms until which gating is paused (0 = not paused). */
    private val _pausedUntil = MutableStateFlow(0L)
    val pausedUntil = _pausedUntil.asStateFlow()

    init {
        _armed.value = store.armed
        // Android does not restart services after a full reboot, and pronige
        // deliberately has no BOOT_COMPLETED receiver (nothing auto-starts
        // at boot). Instead, when the user opens the app we honor the
        // persisted armed flag: the UI never shows "armed" while the
        // Sentinel is actually dead. We are in the foreground here, so the
        // foreground-service start is always legal.
        if (store.armed) {
            SentinelService.start(app)
        }
        viewModelScope.launch(Dispatchers.IO) {
            val root = actor.hasRoot()
            _setup.value = _setup.value.copy(root = root)
        }
        viewModelScope.launch(Dispatchers.IO) { _apps.value = AppScanner.listApps(app) }
        viewModelScope.launch {
            while (true) {
                // One flaky binder call on an exotic ROM must never kill the
                // UI loop (an unhandled exception here would crash the app).
                runCatching { tick() }
                delay(2000)
            }
        }
    }

    private suspend fun tick() {
        // All of this touches SharedPreferences and UsageStats binder calls;
        // keep it off the main thread so low-end devices never jank or ANR.
        withContext(Dispatchers.Default) {
            val ctx = getApplication<Application>()
            _armed.value = store.armed
            _guarded.value = store.guardedApps()
            _excluded.value = store.excludedApps()
            _events.value = store.events()
            _useRoot.value = store.useRoot
            _interval.value = store.intervalSeconds
            _window.value = store.recentWindowMinutes
            _pausedUntil.value = store.pausedUntil
            // Only actively guarded (non-excluded) apps count as gated.
            _gatedCount.value = store.guardedApps()
                .filterNot { store.isExcluded(it) }
                .sumOf { store.snapshot(it).size }

            val usage = UsageTracker.hasUsageAccess(ctx)
            _setup.value = SetupState(
                usageAccess = usage,
                accessibility = PronigeAccessibilityService.isRunning(),
                root = _setup.value.root
            )

            if (usage) {
                _foreground.value = UsageTracker.foregroundApp(ctx)
                // On a failed query keep the last known state instead of
                // pretending nothing is recent.
                UsageTracker.recentForeground(
                    ctx,
                    store.recentWindowMinutes * 60_000L
                )?.let { _recent.value = it.keys }
            }
        }
    }

    fun refreshApps() {
        val ctx = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            _apps.value = AppScanner.listApps(ctx)
        }
    }

    fun snapshot(pkg: String): List<String> = store.snapshot(pkg)

    fun isExcluded(pkg: String): Boolean = store.isExcluded(pkg)

    fun toggleGuard(pkg: String) {
        val turningOn = !store.isGuarded(pkg)
        if (turningOn) {
            // OS-safety: the default home/dialer/SMS app, the active
            // keyboard and core system components are never gateable —
            // gating them could brick the phone's basic functions.
            val why = SystemSafety.reasonFor(getApplication(), pkg)
            if (why != null) {
                store.logEvent("Refused to guard $pkg — it is $why")
                return
            }
        }
        store.setGuarded(pkg, turningOn)
        _guarded.value = store.guardedApps()
        if (!turningOn) {
            // Unguarding no longer wipes the snapshot in the store, so give
            // back what was gated right here (and let the Sentinel's heal
            // sweep confirm it settled). A manual force-gate ends too.
            store.setForced(pkg, false)
            val snap = store.snapshot(pkg)
            if (snap.isNotEmpty()) {
                viewModelScope.launch {
                    actor.grant(pkg, snap)
                }
            }
            store.logEvent("$pkg unguarded — restoring ${snap.size} permission(s)")
        }
        SentinelService.wake()
    }

    fun toggleExclude(pkg: String) {
        val turningOn = !store.isExcluded(pkg)
        store.setExcluded(pkg, turningOn)
        _excluded.value = store.excludedApps()
        if (turningOn) store.setForced(pkg, false) // exclusion always wins
        store.logEvent(
            if (turningOn) "$pkg excluded — permissions stay live in the background"
            else "$pkg re-included in gating"
        )
        // Heal / re-gate takes effect on the next wake, not "some day".
        SentinelService.wake()
    }

    fun setArmed(on: Boolean) {
        val ctx = getApplication<Application>()
        store.armed = on
        _armed.value = on
        if (on) {
            SentinelService.start(ctx)
        } else {
            SentinelService.stop(ctx)
        }
        store.logEvent(if (on) "Sentinel armed" else "Sentinel disarmed")
    }

    /** Re-check guarded apps right now (e.g. right after granting access). */
    fun kick() {
        SentinelService.wake()
    }

    /** Suspend gating for 30 minutes — restores and heals keep working. */
    fun pause30() {
        val ctx = getApplication<Application>()
        if (!store.armed) return
        store.pausedUntil = System.currentTimeMillis() + 30 * 60_000L
        _pausedUntil.value = store.pausedUntil
        store.logEvent("Sentinel paused for 30 minutes — gating suspended, restores still work")
        // Ask the running service to redraw its notification right away.
        runCatching {
            ctx.startService(
                Intent(ctx, SentinelService::class.java).setAction(SentinelService.ACTION_SYNC)
            )
        }
    }

    /** End an active pause early. */
    fun resume() {
        val ctx = getApplication<Application>()
        store.pausedUntil = 0L
        _pausedUntil.value = 0L
        store.logEvent("Sentinel resumed — gating active again")
        runCatching {
            ctx.startService(
                Intent(ctx, SentinelService::class.java).setAction(SentinelService.ACTION_SYNC)
            )
        }
        SentinelService.wake()
    }

    /**
     * Force-gate one app right now: skip the recents grace window and the
     * two-sighting confirmation. The override lifts itself the moment the
     * app is actually opened (or unguarded / excluded), so it can never
     * strand the app without its permissions.
     */
    fun gateNow(pkg: String) {
        viewModelScope.launch(Dispatchers.Default) {
            val ctx = getApplication<Application>()
            val why = SystemSafety.reasonFor(ctx, pkg)
            if (why != null) {
                store.logEvent("Refused to gate $pkg — it is $why")
                return@launch
            }
            if (store.isExcluded(pkg)) {
                store.logEvent("Skip manual gate — $pkg is excluded")
                return@launch
            }
            val granted = AppScanner.grantedPermissions(ctx, pkg)
            if (granted.isEmpty()) {
                store.logEvent("$pkg — nothing granted, nothing to gate")
                return@launch
            }
            store.setForced(pkg, true)
            store.saveSnapshot(pkg, (store.snapshot(pkg) + granted).distinct())
            actor.revoke(pkg, granted)
            store.logEvent("Manual gate — ${granted.size} permission(s) of $pkg revoked now")
        }
    }

    fun setInterval(seconds: Int) {
        store.intervalSeconds = seconds
        _interval.value = seconds
    }

    fun setWindow(minutes: Int) {
        store.recentWindowMinutes = minutes
        _window.value = minutes
    }

    fun setUseRoot(on: Boolean) {
        store.useRoot = on
        _useRoot.value = on
        store.logEvent(if (on) "Root mode enabled" else "Root mode disabled")
        if (on) {
            // The first probe may have run before the user answered Magisk's
            // grant dialog; re-probe off the main thread when they opt in.
            actor.invalidateRootCache()
            viewModelScope.launch(Dispatchers.IO) {
                val root = actor.hasRoot()
                _setup.value = _setup.value.copy(root = root)
            }
        }
    }

    fun clearEvents() {
        store.clearEvents()
        _events.value = emptyList()
    }

    fun activeMode(): String = actor.activeMode()

    @Suppress("unused")
    private suspend fun ioBlock(block: suspend () -> Unit) {
        withContext(Dispatchers.IO) { block() }
    }
}
